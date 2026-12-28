package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cài {@link StaffNotices}. Mỗi lần ghi chạy trong một savepoint JDBC của transaction đang chạy (JpaTransactionManager của app không hỗ
 * trợ {@code NESTED}): một câu SQL lỗi trong Postgres làm hỏng cả transaction, nên bắt lỗi thôi chưa đủ.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class StaffNoticesService implements StaffNotices {

    private static final Logger log = LoggerFactory.getLogger(StaffNoticesService.class);

    private static final String MEMBERS = """
            SELECT m.staff_user_id FROM center_members m JOIN staff_users u ON u.id = m.staff_user_id
             WHERE m.center_id = :center AND m.status = 'ACTIVE' AND u.disabled_at IS NULL""";

    private final JdbcClient jdbc;
    private final StaffInbox inbox;
    private final DataSource dataSource;

    StaffNoticesService(JdbcClient jdbc, StaffInbox inbox, DataSource dataSource) {
        this.jdbc = jdbc;
        this.inbox = inbox;
        this.dataSource = dataSource;
    }

    @Override
    public void toOwner(UUID centerId, StaffInbox.Kind kind, Map<String, Object> params, String dedupeKey) {
        safely(kind, () -> inbox.push(owners(centerId), centerId, kind, params, dedupeKey, true));
    }

    @Override
    public void toOwnerGrouped(UUID centerId, StaffInbox.Kind kind, int add) {
        if (add > 0) {
            safely(kind, () -> inbox.pushGrouped(owners(centerId), centerId, kind, add, true));
        }
    }

    @Override
    public void toTeamGrouped(UUID centerId, StaffInbox.Kind kind, int add) {
        if (add > 0) {
            safely(kind, () -> inbox.pushGrouped(jdbc.sql(MEMBERS + " AND m.role IN ('OWNER', 'TEACHER')")
                    .param("center", centerId).query(UUID.class).list(), centerId, kind, add, false));
        }
    }

    @Override
    public void toPerson(UUID centerId, UUID staffId, StaffInbox.Kind kind, Map<String, Object> params, String dedupeKey) {
        safely(kind, () -> inbox.push(jdbc.sql(MEMBERS + " AND m.staff_user_id = :staff")
                .param("center", centerId).param("staff", staffId).query(UUID.class).list(), centerId, kind, params, dedupeKey, false));
    }

    /** Người nhận thông báo tự soạn: đang là thành viên, tài khoản chưa khoá, ở một trong các trung tâm; không xét trạng thái trung tâm. */
    private static final String ANNOUNCEMENT_MEMBERS = """
             FROM center_members m JOIN staff_users u ON u.id = m.staff_user_id
            WHERE m.status = 'ACTIVE' AND u.disabled_at IS NULL AND (NOT :ownersOnly OR m.role = 'OWNER')
              AND m.center_id IN (SELECT CAST(c.id AS uuid) FROM jsonb_array_elements_text(CAST(:centers AS jsonb)) AS c(id))""";

    @Override
    public Audience announcementAudience(Collection<UUID> centerIds, boolean ownersOnly) {
        return jdbc.sql("SELECT count(*) AS people, count(DISTINCT m.center_id) AS centers " + ANNOUNCEMENT_MEMBERS)
                .param("ownersOnly", ownersOnly).param("centers", array(centerIds))
                .query((rs, i) -> new Audience(rs.getLong("people"), rs.getLong("centers"))).single();
    }

    @Override
    public Batch announce(Collection<UUID> centerIds, boolean ownersOnly, Member after, int limit, Map<String, Object> params, String dedupeKey) {
        List<StaffInbox.Recipient> batch = jdbc.sql("SELECT m.staff_user_id, m.center_id " + ANNOUNCEMENT_MEMBERS
                        + " AND (CAST(:afterCenter AS uuid) IS NULL OR (m.center_id, m.staff_user_id) > (CAST(:afterCenter AS uuid), CAST(:afterStaff AS uuid)))"
                        + " ORDER BY m.center_id, m.staff_user_id LIMIT :limit")
                .param("ownersOnly", ownersOnly).param("centers", array(centerIds))
                .param("afterCenter", after == null ? null : after.centerId()).param("afterStaff", after == null ? null : after.staffId())
                .param("limit", limit)
                .query((rs, i) -> new StaffInbox.Recipient(rs.getObject("staff_user_id", UUID.class), rs.getObject("center_id", UUID.class)))
                .list();
        int inserted = inbox.pushAll(batch, StaffInbox.Kind.ANNOUNCEMENT, params, dedupeKey, ownersOnly);
        Member last = batch.isEmpty() ? null : new Member(batch.get(batch.size() - 1).centerId(), batch.get(batch.size() - 1).staffId());
        return new Batch(inserted, last, batch.size() < limit);
    }

    @Override
    public void toMoovAdmins(StaffInbox.Kind kind, Map<String, Object> params, String dedupeKey) {
        safely(kind, () -> inbox.push(jdbc.sql("SELECT id FROM staff_users WHERE platform_role = 'MOOV_ADMIN' AND disabled_at IS NULL")
                .query(UUID.class).list(), null, kind, params, dedupeKey, false));
    }

    @Override
    public void quietly(Runnable work) {
        safely("(chuẩn bị)", work);
    }

    private static String array(Collection<UUID> ids) {
        return ids.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(",", "[", "]"));
    }

    private List<UUID> owners(UUID centerId) {
        return jdbc.sql(MEMBERS + " AND m.role = 'OWNER'").param("center", centerId).query(UUID.class).list();
    }

    private void safely(Object kind, Runnable work) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            Savepoint savepoint = connection.setSavepoint();
            try {
                work.run();
            } catch (RuntimeException e) {
                connection.rollback(savepoint);
                log.error("Không ghi được thông báo nhân sự {}", kind, e);
            }
            connection.releaseSavepoint(savepoint);
        } catch (SQLException e) {
            // Đặt hay lùi savepoint mà lỗi thì kết nối đã hỏng: việc chính cũng không commit được nữa.
            throw new IllegalStateException("Savepoint lỗi", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
