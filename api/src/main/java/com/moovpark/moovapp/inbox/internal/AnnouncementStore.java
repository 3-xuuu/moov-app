package com.moovpark.moovapp.inbox.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Bảng {@code announcements} (V187). {@code centerId} null nghĩa là bản của Moov. Mọi truy vấn của một người gửi lọc theo
 * {@code centerId}, nên trung tâm này không đọc được bản của trung tâm khác.
 */
@Component
class AnnouncementStore {

    static final String PENDING = "PENDING";
    static final String WITHDRAWN = "WITHDRAWN";

    record Row(UUID id, String sender, UUID centerId, String audience, List<UUID> targets, boolean ownersOnly, String title, String body,
               String titleEn, String bodyEn, String status, UUID cursorCenterId, UUID cursorId, int recipients, UUID createdBy,
               Instant createdAt, Instant sentAt, Instant withdrawnAt) {
    }

    record Draft(UUID centerId, String audience, List<UUID> targets, boolean ownersOnly, String title, String body, String titleEn,
                 String bodyEn, UUID requestId, UUID createdBy) {
    }

    private static final String COLUMNS = "id, sender, center_id, audience, target_ids, owners_only, title, body, title_en, body_en, status,"
            + " cursor_center_id, cursor_id, recipients, created_by, created_at, sent_at, withdrawn_at";

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    AnnouncementStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Khoá tư vấn tới hết transaction: các lượt gửi của Moov đếm hạn mức lần lượt (bản của trung tâm khoá dòng {@code centers}). */
    @Transactional(propagation = Propagation.MANDATORY)
    void lockMoovSender() {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "announcement:moov").query().singleRow();
    }

    UUID insert(Draft draft) {
        return jdbc.sql("""
                        INSERT INTO announcements (sender, center_id, audience, target_ids, owners_only, title, body, title_en, body_en,
                                                   request_id, created_by)
                        VALUES (:sender, :center, :audience, CAST(:targets AS jsonb), :ownersOnly, :title, :body, :titleEn, :bodyEn,
                                :request, :createdBy)
                        RETURNING id""")
                .param("sender", draft.centerId() == null ? "MOOV" : "CENTER").param("center", draft.centerId())
                .param("audience", draft.audience()).param("targets", write(draft.targets())).param("ownersOnly", draft.ownersOnly())
                .param("title", draft.title()).param("body", draft.body()).param("titleEn", draft.titleEn()).param("bodyEn", draft.bodyEn())
                .param("request", draft.requestId()).param("createdBy", draft.createdBy())
                .query(UUID.class).single();
    }

    Optional<Row> findByRequest(UUID centerId, UUID requestId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM announcements WHERE " + sender(centerId) + " AND request_id = :request")
                .param("center", centerId).param("request", requestId).query((rs, i) -> row(rs)).optional();
    }

    Optional<Row> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM announcements WHERE id = :id").param("id", id).query((rs, i) -> row(rs)).optional();
    }

    /** Khoá dòng của chính người gửi này: chờ mẻ đang gửi xong, và mẻ sau không chạy chen được. */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<Row> lock(UUID id, UUID centerId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM announcements WHERE id = :id AND " + sender(centerId) + " FOR UPDATE")
                .param("id", id).param("center", centerId).query((rs, i) -> row(rs)).optional();
    }

    long countSince(UUID centerId, Instant since) {
        return jdbc.sql("SELECT count(*) FROM announcements WHERE " + sender(centerId) + " AND created_at >= :since")
                .param("center", centerId).param("since", OffsetDateTime.ofInstant(since, java.time.ZoneOffset.UTC))
                .query(Long.class).single();
    }

    long count(UUID centerId) {
        return jdbc.sql("SELECT count(*) FROM announcements WHERE " + sender(centerId)).param("center", centerId).query(Long.class).single();
    }

    List<Row> page(UUID centerId, Paging paging) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM announcements WHERE " + sender(centerId)
                        + " ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset")
                .param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> row(rs)).list();
    }

    void withdraw(UUID id) {
        jdbc.sql("UPDATE announcements SET status = 'WITHDRAWN', withdrawn_at = now() WHERE id = :id").param("id", id).update();
    }

    /**
     * Nhận một bản tới lượt gửi và khoá nó tới hết transaction; bản đang được instance khác gửi hay đang bị thu hồi thì bỏ qua. Chỉ trả id:
     * người gọi biết bản nào đang làm trước khi đọc nội dung, để một dòng đọc lỗi không kẹt cả hàng đợi.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<UUID> claimDue() {
        return jdbc.sql("""
                        SELECT id FROM announcements WHERE status IN ('PENDING', 'SENDING') AND next_attempt_at <= now()
                         ORDER BY next_attempt_at, created_at LIMIT 1 FOR UPDATE SKIP LOCKED""")
                .query(UUID.class).optional();
    }

    /** Ghi kết quả một mẻ, CÙNG transaction với các dòng hộp thư. Đẩy {@code next_attempt_at} để nhiều bản đang chờ được xoay vòng. */
    void advance(UUID id, boolean done, UUID cursorCenterId, UUID cursorId, int inserted) {
        jdbc.sql("""
                        UPDATE announcements
                           SET status = CASE WHEN :done THEN 'SENT' ELSE 'SENDING' END, sent_at = CASE WHEN :done THEN now() END,
                               cursor_center_id = CAST(:cursorCenter AS uuid), cursor_id = CAST(:cursor AS uuid),
                               recipients = recipients + :inserted, attempts = 0, next_attempt_at = now()
                         WHERE id = :id""")
                .param("done", done).param("cursorCenter", cursorCenterId).param("cursor", cursorId).param("inserted", inserted).param("id", id)
                .update();
    }

    /** Bỏ hẳn (trung tâm gửi không còn hoạt động). */
    void giveUp(UUID id) {
        jdbc.sql("UPDATE announcements SET status = 'FAILED' WHERE id = :id").param("id", id).update();
    }

    /**
     * Một mẻ lỗi (đã rollback): chờ 1, 2, 4, 8 phút rồi thử lại, tới lần thứ {@code maxAttempts} thì FAILED. Bản vừa bị thu hồi thì không
     * đụng tới.
     *
     * @return trạng thái sau khi ghi; rỗng nếu bản không còn chờ gửi
     */
    Optional<String> recordFailure(UUID id, int maxAttempts) {
        return jdbc.sql("""
                        UPDATE announcements
                           SET attempts = attempts + 1, status = CASE WHEN attempts + 1 >= :max THEN 'FAILED' ELSE status END,
                               next_attempt_at = now() + make_interval(mins => CAST(power(2, LEAST(attempts, 10)) AS integer))
                         WHERE id = :id AND status IN ('PENDING', 'SENDING')
                        RETURNING status""")
                .param("max", maxAttempts).param("id", id).query(String.class).optional();
    }

    private static String sender(UUID centerId) {
        return centerId == null ? "center_id IS NULL" : "center_id = :center";
    }

    private Row row(ResultSet rs) throws SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getString("sender"), rs.getObject("center_id", UUID.class), rs.getString("audience"),
                read(rs.getString("target_ids")), rs.getBoolean("owners_only"), rs.getString("title"), rs.getString("body"),
                rs.getString("title_en"), rs.getString("body_en"), rs.getString("status"), rs.getObject("cursor_center_id", UUID.class),
                rs.getObject("cursor_id", UUID.class), rs.getInt("recipients"), rs.getObject("created_by", UUID.class),
                instant(rs, "created_at"), instant(rs, "sent_at"), instant(rs, "withdrawn_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private String write(List<UUID> ids) {
        try {
            return json.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được JSON người nhận", e);
        }
    }

    private List<UUID> read(String value) {
        try {
            return json.readValue(value, new TypeReference<List<UUID>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("target_ids không phải JSON", e);
        }
    }
}
