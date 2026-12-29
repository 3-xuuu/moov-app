package com.moovpark.moovapp.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hộp thư của nhân sự (V184, plan Nhóm 17 lát N1): ghi, đọc trang, đếm chưa đọc, đánh dấu đã đọc. Mỗi dòng thuộc MỘT người ở MỘT khu:
 * khu trung tâm ({@code centerId}) hay khu Moov admin ({@code centerId} null). Không lưu chữ hiển thị: {@code kind} và {@code params}.
 *
 * <p>Module này chỉ phụ thuộc {@code shared}: người gọi truyền sẵn id người nhận. Module nguồn KHÔNG gọi thẳng lớp này mà gọi
 * {@code staff.StaffNotices} (tìm người nhận và giữ cho việc ghi thông báo không làm hỏng việc chính).</p>
 */
@Service
public class StaffInbox {

    /**
     * Loại thông báo; trùng với {@code ck_staff_notifications_kind}. Thêm loại thì thêm migration sửa ràng buộc và thêm i18n của web
     * (xem AGENTS.md, mục "Hộp thư nhân sự"). {@code params} của từng loại ghi ở V184: chỉ id, số lượng, số tiền, tên khoá hay sản phẩm.
     */
    public enum Kind {
        ORDER_PAID, INQUIRY_NEW, CAPSTONE_WAITING, CERTIFICATE_WAITING, WRITING_WAITING, AI_JOB_DONE, AI_JOB_FAILED, TOPUP_PAID, CREDIT_LOW,
        MIN_TOPUP_DUE, STORAGE_EXPIRING, CENTER_REGISTERED, TOPUP_LARGE, PAYMENT_MISMATCH, AI_FAILURES,
        /**
         * Thông báo của Moov gửi trung tâm, do người viết (V187): params {@code announcementId}, {@code title}, {@code body} (tiếng Việt),
         * {@code titleEn}, {@code bodyEn}. Người dùng giao diện tiếng Việt thấy bản vi, còn lại thấy bản en. Web render dạng chữ.
         */
        ANNOUNCEMENT
    }

    /** Một người ở một trung tâm: một dòng hộp thư. */
    public record Recipient(UUID staffId, UUID centerId) {
    }

    /** @param count số sự kiện gộp vào dòng này (loại lẻ luôn là 1) */
    public record Item(long id, String kind, JsonNode params, int count, Instant createdAt, Instant updatedAt, boolean read) {
    }

    /** {@code unread}: số DÒNG chưa đọc của cả hộp thư (không chỉ trang này, không cộng {@code count}). */
    public record Page(List<Item> items, int page, int size, long total, long unread) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    StaffInbox(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Mỗi người một dòng cho MỘT sự kiện; trùng (người, trung tâm, {@code dedupeKey}) thì bỏ qua. Chèn theo thứ tự id người nhận để hai
     * giao dịch không khoá chéo nhau. Không đánh dấu rollback khi lỗi ({@code noRollbackFor}): người gọi ({@code StaffNotices}) tự lùi về
     * savepoint.
     *
     * @param centerId null là khu Moov admin
     * @return số dòng mới
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = RuntimeException.class)
    public int push(Collection<UUID> staffIds, UUID centerId, Kind kind, Map<String, Object> params, String dedupeKey, boolean ownerOnly) {
        if (staffIds.isEmpty()) {
            return 0;
        }
        return jdbc.sql(insert(centerId) + " ON CONFLICT (staff_user_id, center_id, dedupe_key) DO NOTHING")
                .param("staff", text(staffIds)).param("center", centerId == null ? null : centerId.toString()).param("kind", kind.name())
                .param("params", text(params)).param("key", dedupeKey).param("count", 1).param("ownerOnly", ownerOnly).update();
    }

    /**
     * Như {@link #push} nhưng người nhận ở nhiều trung tâm, một câu INSERT cho cả mẻ (thông báo tự soạn của Moov). Trùng (người, trung tâm,
     * {@code dedupeKey}) thì bỏ qua.
     *
     * @return số dòng mới
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int pushAll(Collection<Recipient> recipients, Kind kind, Map<String, Object> params, String dedupeKey, boolean ownerOnly) {
        if (recipients.isEmpty()) {
            return 0;
        }
        List<Map<String, String>> rows = recipients.stream()
                .map(r -> Map.of("staff_id", r.staffId().toString(), "center_id", r.centerId().toString())).toList();
        return jdbc.sql("""
                        INSERT INTO staff_notifications (staff_user_id, area, center_id, kind, params, dedupe_key, owner_only)
                        SELECT t.staff_id, 'CENTER', t.center_id, :kind, CAST(:params AS jsonb), :key, :ownerOnly
                          FROM jsonb_to_recordset(CAST(:rows AS jsonb)) AS t(staff_id uuid, center_id uuid)
                         ORDER BY t.staff_id, t.center_id
                        ON CONFLICT (staff_user_id, center_id, dedupe_key) DO NOTHING""")
                .param("kind", kind.name()).param("params", text(params)).param("key", dedupeKey).param("ownerOnly", ownerOnly)
                .param("rows", text(rows)).update();
    }

    /** Thu hồi một thông báo tự soạn khỏi mọi hộp thư nhân sự. @return số dòng đã xoá */
    @Transactional(propagation = Propagation.MANDATORY)
    public int withdrawAnnouncement(String dedupeKey) {
        // kind viết thẳng trong câu lệnh để dùng được chỉ mục từng phần ix_staff_notifications_announcement.
        return jdbc.sql("DELETE FROM staff_notifications WHERE kind = 'ANNOUNCEMENT' AND dedupe_key = :key").param("key", dedupeKey).update();
    }

    /**
     * Loại gộp: mỗi người MỘT dòng cho mỗi loại. Chưa đọc thì cộng thêm {@code add} vào {@code count}; đã đọc thì đếm lại từ {@code add}
     * và thành chưa đọc.
     *
     * @return số dòng mới hoặc được cộng thêm
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = RuntimeException.class)
    public int pushGrouped(Collection<UUID> staffIds, UUID centerId, Kind kind, int add, boolean ownerOnly) {
        if (staffIds.isEmpty() || add <= 0) {
            return 0;
        }
        return jdbc.sql(insert(centerId) + """
                         ON CONFLICT (staff_user_id, center_id, dedupe_key) DO UPDATE
                           SET count = CASE WHEN n.read_at IS NULL THEN n.count + EXCLUDED.count ELSE EXCLUDED.count END,
                               owner_only = EXCLUDED.owner_only, read_at = NULL, updated_at = now()""")
                .param("staff", text(staffIds)).param("center", centerId == null ? null : centerId.toString()).param("kind", kind.name())
                .param("params", "{}").param("key", "group:" + kind.name()).param("count", add).param("ownerOnly", ownerOnly).update();
    }

    private static String insert(UUID centerId) {
        return """
                INSERT INTO staff_notifications AS n (staff_user_id, area, center_id, kind, params, dedupe_key, count, owner_only)
                SELECT CAST(t.id AS uuid), '%s', CAST(:center AS uuid), :kind, CAST(:params AS jsonb), :key, :count, :ownerOnly
                  FROM jsonb_array_elements_text(CAST(:staff AS jsonb)) AS t(id)
                 ORDER BY CAST(t.id AS uuid)""".formatted(centerId == null ? "MOOV" : "CENTER");
    }

    /**
     * Trang hộp thư, mới nhất (vừa được cập nhật) trước.
     *
     * @param ownerRows người đọc còn được xem dòng {@code owner_only} không (đang là OWNER; khu Moov luôn true)
     */
    @Transactional(readOnly = true)
    public Page page(UUID staffId, UUID centerId, boolean ownerRows, boolean unreadOnly, Paging paging) {
        record Row(Item item, long total) {
        }
        String where = mine(centerId) + (unreadOnly ? " AND read_at IS NULL" : "");
        List<Row> rows = jdbc.sql("SELECT id, kind, params, count, created_at, updated_at, read_at IS NOT NULL AS read, count(*) OVER () AS total"
                        + " FROM staff_notifications " + where + " ORDER BY updated_at DESC, id DESC LIMIT :limit OFFSET :offset")
                .param("staff", staffId).param("center", centerId).param("ownerRows", ownerRows)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new Row(new Item(rs.getLong("id"), rs.getString("kind"), tree(rs.getString("params")), rs.getInt("count"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                        rs.getBoolean("read")), rs.getLong("total")))
                .list();
        long total = rows.isEmpty() ? 0 : rows.get(0).total();
        if (rows.isEmpty() && paging.page() > 0) {
            // Trang quá cuối: không có dòng nào mang cửa sổ đếm, hỏi lại tổng.
            total = jdbc.sql("SELECT count(*) FROM staff_notifications " + where)
                    .param("staff", staffId).param("center", centerId).param("ownerRows", ownerRows).query(Long.class).single();
        }
        return new Page(rows.stream().map(Row::item).toList(), paging.page(), paging.size(), total, unread(staffId, centerId, ownerRows));
    }

    /** Một câu đếm trên chỉ mục chưa đọc: web hỏi mỗi phút. */
    @Transactional(readOnly = true)
    public long unread(UUID staffId, UUID centerId, boolean ownerRows) {
        return jdbc.sql("SELECT count(*) FROM staff_notifications " + mine(centerId) + " AND read_at IS NULL")
                .param("staff", staffId).param("center", centerId).param("ownerRows", ownerRows).query(Long.class).single();
    }

    /**
     * Đánh dấu đã đọc các dòng có id trong danh sách (dòng không phải của mình bị bỏ qua, không lỗi); {@code ids} null là đọc hết hộp thư,
     * danh sách RỖNG là không đọc gì. Dòng đang được một sự kiện mới cập nhật ({@code SKIP LOCKED}) thì để nguyên chưa đọc: không chờ,
     * không khoá chéo với bên ghi.
     *
     * @return số dòng vừa chuyển sang đã đọc
     */
    @Transactional
    public int markRead(UUID staffId, UUID centerId, boolean ownerRows, Collection<Long> ids) {
        if (ids != null && ids.isEmpty()) {
            return 0;
        }
        boolean all = ids == null;
        return jdbc.sql("UPDATE staff_notifications SET read_at = now() WHERE id IN (SELECT id FROM staff_notifications "
                        + mine(centerId) + " AND read_at IS NULL AND (:all OR id IN (:ids)) FOR UPDATE SKIP LOCKED)")
                .param("staff", staffId).param("center", centerId).param("ownerRows", ownerRows).param("all", all)
                .param("ids", all ? List.of(0L) : ids).update();
    }

    /** Điều kiện "dòng của người này ở khu này". Hai dạng viết sẵn để khu Moov ({@code IS NULL}) vẫn dùng được chỉ mục. */
    private static String mine(UUID centerId) {
        return "WHERE staff_user_id = :staff AND " + (centerId == null ? "center_id IS NULL" : "center_id = :center")
                + " AND (:ownerRows OR NOT owner_only)";
    }

    private String text(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được JSON thông báo", e);
        }
    }

    private JsonNode tree(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("params của thông báo không phải JSON", e);
        }
    }
}
