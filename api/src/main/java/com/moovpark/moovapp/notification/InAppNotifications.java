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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Thông báo trong app của học sinh (V44, plan GĐ2 B15, Figma V2-06): đẩy có khoá chống trùng, đọc trang, đếm chưa đọc, đánh dấu đã đọc.
 * Mỗi thông báo thuộc MỘT học sinh ở MỘT trung tâm. Không lưu chữ hiển thị: {@code kind} và {@code params}, web dịch theo ngôn ngữ của
 * em; {@code params} không được chứa tên giáo viên (plan GĐ2 mục 8, điểm 11).
 *
 * <p>Module này chỉ phụ thuộc {@code shared}: người gọi (module có nguồn thông báo) truyền id học sinh và trung tâm vào, endpoint đọc
 * đặt ở {@code learning} (học sinh lấy từ token ở đó).</p>
 */
@Service
public class InAppNotifications {

    /** Loại thông báo; trùng với {@code ck_student_notifications_kind}. Thêm loại thì thêm vào migration và vào i18n của web. */
    public enum Kind {
        CONTENT_NEW, RANK_UP, COURSE_EXPIRING, STREAK_REMINDER,
        /** Dự án tốt nghiệp và chứng chỉ (V156): params {@code courseId}, {@code courseTitle}. */
        CAPSTONE_SUBMITTED, CAPSTONE_APPROVED, CAPSTONE_RETURNED, CERTIFICATE_ELIGIBLE, CERTIFICATE_ISSUED, CERTIFICATE_RETURNED, CERTIFICATE_REVOKED,
        /** Mọi bài viết của một lần thi đã được chấm (V171): params {@code courseId}, {@code lessonId}, {@code attemptId}, {@code lessonTitle}. */
        WRITING_GRADED,
        /**
         * Thông báo của trung tâm do người viết (V187): params {@code announcementId}, {@code title}, {@code body} (xuống dòng là \n). Ngoại lệ duy
         * nhất của luật "không lưu chữ hiển thị"; web render dạng chữ, không bao giờ là HTML.
         */
        ANNOUNCEMENT
    }

    /** Người nhận một thông báo (một em ở một trung tâm). */
    public record Target(UUID studentId, UUID centerId) {
    }

    /** {@code read}: đã đọc; {@code params} là JSON theo loại (xem V44). */
    public record NotificationItem(long id, String kind, JsonNode params, Instant createdAt, boolean read) {
    }

    /** {@code unread}: số chưa đọc của cả hộp thư (không chỉ trang này). */
    public record NotificationPage(List<NotificationItem> items, int page, int size, long total, long unread) {
    }

    /** Số dòng đẩy mỗi câu INSERT khi gửi cho nhiều người: chặn câu quá lớn khi một khoá có cả nghìn học sinh. */
    private static final int CHUNK = 1_000;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final WebPush push;

    InAppNotifications(JdbcClient jdbc, ObjectMapper json, WebPush push) {
        this.jdbc = jdbc;
        this.json = json;
        this.push = push;
    }

    /**
     * Đẩy một thông báo. Cùng {@code dedupeKey} cho cùng (học sinh, trung tâm) thì không tạo thêm.
     *
     * @return true nếu là thông báo mới
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean push(UUID studentId, UUID centerId, Kind kind, Map<String, Object> params, String dedupeKey) {
        return pushAll(List.of(new Target(studentId, centerId)), kind, params, dedupeKey) > 0;
    }

    /**
     * Đẩy CÙNG một thông báo cho nhiều người, mỗi {@code CHUNK} người một câu INSERT. Người đã có thông báo với khoá này thì bỏ qua.
     *
     * @return số thông báo mới
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int pushAll(Collection<Target> targets, Kind kind, Map<String, Object> params, String dedupeKey) {
        String payload = text(params);
        List<Target> inserted = new ArrayList<>();
        List<Target> all = new ArrayList<>(targets);
        for (int from = 0; from < all.size(); from += CHUNK) {
            List<Map<String, String>> rows = new ArrayList<>();
            for (Target target : all.subList(from, Math.min(from + CHUNK, all.size()))) {
                rows.add(Map.of("student_id", target.studentId().toString(), "center_id", target.centerId().toString()));
            }
            inserted.addAll(jdbc.sql("""
                            INSERT INTO student_notifications (student_id, center_id, kind, params, dedupe_key)
                            SELECT t.student_id, t.center_id, :kind, CAST(:params AS jsonb), :key
                              FROM jsonb_to_recordset(CAST(:targets AS jsonb)) AS t(student_id uuid, center_id uuid)
                            ON CONFLICT (student_id, center_id, dedupe_key) DO NOTHING
                            RETURNING student_id, center_id""")
                    .param("kind", kind.name()).param("params", payload).param("key", dedupeKey).param("targets", text(rows))
                    .query((rs, i) -> new Target(rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class))).list());
        }
        // Thông báo đẩy chỉ cho người vừa nhận thông báo MỚI (trùng khoá thì đã đẩy rồi), cùng transaction.
        push.enqueue(inserted, kind, payload);
        return inserted.size();
    }

    /**
     * Thu hồi một thông báo tự soạn: xoá dòng ở mọi hộp thư học sinh và thông báo đẩy chưa gửi. Thông báo đẩy đã tới máy (hay đang được worker
     * gửi dở) thì không lấy lại được. Người gọi đang giữ khoá dòng của bản thông báo nên không có mẻ nào ghi thêm sau đó.
     *
     * @return số dòng hộp thư đã xoá
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int withdrawAnnouncement(UUID announcementId, String dedupeKey) {
        // kind viết thẳng trong câu lệnh (không bind) để dùng được chỉ mục từng phần ix_student_notifications_announcement.
        int removed = jdbc.sql("DELETE FROM student_notifications WHERE kind = 'ANNOUNCEMENT' AND dedupe_key = :key").param("key", dedupeKey).update();
        push.discardAnnouncement(announcementId);
        return removed;
    }

    /**
     * Hộp thư của một em ở một trung tâm, mới nhất trước. Hai câu SELECT cố định: một trang (kèm tổng) và số chưa đọc.
     */
    @Transactional(readOnly = true)
    public NotificationPage page(UUID studentId, UUID centerId, Paging paging) {
        record Row(NotificationItem item, long total) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT id, kind, params, created_at, read_at IS NOT NULL AS read, count(*) OVER () AS total
                          FROM student_notifications WHERE student_id = :student AND center_id = :center
                         ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset""")
                .param("student", studentId).param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new Row(new NotificationItem(rs.getLong("id"), rs.getString("kind"), tree(rs.getString("params")),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getBoolean("read")), rs.getLong("total")))
                .list();
        long total = rows.isEmpty() ? 0 : rows.get(0).total();
        if (rows.isEmpty() && paging.page() > 0) {
            // Trang quá cuối: không có dòng nào mang cửa sổ đếm, hỏi lại tổng.
            total = jdbc.sql("SELECT count(*) FROM student_notifications WHERE student_id = :student AND center_id = :center")
                    .param("student", studentId).param("center", centerId).query(Long.class).single();
        }
        return new NotificationPage(rows.stream().map(Row::item).toList(), paging.page(), paging.size(), total, unread(studentId, centerId));
    }

    @Transactional(readOnly = true)
    public long unread(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT count(*) FROM student_notifications WHERE student_id = :student AND center_id = :center AND read_at IS NULL")
                .param("student", studentId).param("center", centerId).query(Long.class).single();
    }

    /**
     * Đánh dấu đã đọc các thông báo có id trong danh sách (id của người khác hay trung tâm khác bị bỏ qua, không lỗi); {@code ids} null là
     * đọc hết hộp thư, danh sách RỖNG là không đọc gì (client dựng danh sách từ mục đang chọn mà chọn trống thì không được đọc nhầm cả hộp
     * thư). Đã đọc rồi thì giữ lần đọc đầu. Một câu UPDATE.
     *
     * @return số thông báo vừa chuyển sang đã đọc
     */
    @Transactional
    public int markRead(UUID studentId, UUID centerId, Collection<Long> ids) {
        if (ids != null && ids.isEmpty()) {
            return 0;
        }
        boolean all = ids == null;
        return jdbc.sql("""
                        UPDATE student_notifications SET read_at = now()
                         WHERE student_id = :student AND center_id = :center AND read_at IS NULL AND (:all OR id IN (:ids))""")
                .param("student", studentId).param("center", centerId).param("all", all).param("ids", all ? List.of(0L) : ids).update();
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
