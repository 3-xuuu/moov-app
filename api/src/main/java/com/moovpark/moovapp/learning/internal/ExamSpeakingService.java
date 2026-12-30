package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.CourseResultChanged;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Bài nói (đọc to, {@code SPEAKING}) của đề đã nộp: máy chấm ngay lúc thi, giáo viên duyệt hoặc sửa điểm. Giọng nói KHÔNG lưu (dữ liệu của trẻ em), nên giáo viên thấy câu và
 * điểm máy cho từng câu, không nghe lại được.
 *
 * <p>Điểm giáo viên ghi thẳng vào kết quả đã lưu của lần thi (bài nói đã nằm trong điểm đề từ lúc nộp) và các số tổng được tính lại cùng transaction; điểm máy giữ ở
 * {@code aiFraction}. XP và tiến độ học không đổi. Ai chấm chỉ nằm ở {@code audit_log}: kết quả này học sinh đọc được.</p>
 */
@Service
class ExamSpeakingService {

    /** @param aiScore điểm máy (0 đến 100); @param score điểm giáo viên, null nếu chưa duyệt; @param prompt đề bài (đã bỏ đáp án); @param feedback kết quả máy chấm từng câu */
    record SpeakingItem(UUID attemptId, UUID activityId, String lessonTitle, String courseTitle, String section, String student, Instant submittedAt, JsonNode prompt, JsonNode feedback,
                        int aiScore, Integer score, String comment) {
    }

    record SpeakingPage(List<SpeakingItem> items, int page, int size, long total) {
    }

    private record Row(UUID attemptId, UUID studentId, UUID courseId, UUID lessonId, UUID versionId, Instant submittedAt, UUID activityId, String node) {
    }

    private static final String SELECT = """
            SELECT a.id AS attempt_id, a.student_id, a.course_id, a.lesson_id, a.version_id, a.submitted_at, CAST(e ->> 'id' AS uuid) AS activity_id, e::text AS node
            """;

    private static final String FROM = """
            FROM exam_attempts a
            CROSS JOIN LATERAL jsonb_array_elements(a.result -> 'activities') WITH ORDINALITY AS t(e, pos)
            WHERE a.center_id = :center AND a.status = 'SUBMITTED' AND e ->> 'type' = 'SPEAKING' AND (e ->> 'answered')::boolean AND (e ->> 'graded')::boolean
            """;

    private static final String BY_STATUS = " AND (CASE WHEN :status = 'GRADED' THEN e -> 'teacher' IS NOT NULL ELSE e -> 'teacher' IS NULL END)";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PublishedCourses published;
    private final CourseCatalog catalog;
    private final StudentCards cards;
    private final ApplicationEventPublisher events;
    private final AuditLog audit;

    ExamSpeakingService(JdbcClient jdbc, ObjectMapper json, PublishedCourses published, CourseCatalog catalog, StudentCards cards, ApplicationEventPublisher events, AuditLog audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.published = published;
        this.catalog = catalog;
        this.cards = cards;
        this.events = events;
        this.audit = audit;
    }

    /** Chờ duyệt: cũ nhất trước; đã duyệt: mới nhất trước. */
    @Transactional(readOnly = true)
    SpeakingPage list(UUID centerId, String status, int page, int size) {
        Map<String, Object> filter = Map.of("center", centerId, "status", status);
        long total = jdbc.sql("SELECT count(*) " + FROM + BY_STATUS).params(filter).query(Long.class).single();
        Map<String, Object> paged = new HashMap<>(filter);
        paged.put("size", size);
        paged.put("offset", (long) page * size);
        List<Row> rows = jdbc.sql(SELECT + FROM + BY_STATUS + " ORDER BY a.submitted_at " + ("GRADED".equals(status) ? "DESC" : "ASC") + ", a.id, t.pos LIMIT :size OFFSET :offset")
                .params(paged).query(this::row).list();
        return new SpeakingPage(items(centerId, rows), page, size, total);
    }

    /**
     * @throws ApiException 404 {@code SPEAKING_NOT_FOUND}: lần thi của trung tâm khác, chưa nộp, hay bài không phải bài nói đã trả lời
     */
    @Transactional
    SpeakingItem grade(UUID centerId, UUID staffId, UUID attemptId, UUID activityId, int score, String comment) {
        // Khoá lần thi trước khi đọc kết quả: hai giáo viên duyệt hai bài cùng lúc không được ghi đè tổng điểm của nhau.
        jdbc.sql("SELECT id FROM exam_attempts WHERE id = :attempt AND center_id = :center FOR NO KEY UPDATE")
                .param("attempt", attemptId).param("center", centerId).query(UUID.class).optional();
        Row row = one(centerId, attemptId, activityId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SPEAKING_NOT_FOUND", "Không tìm thấy bài nói cần chấm."));
        String note = comment == null || comment.isBlank() ? null : comment.strip();
        ObjectNode result = (ObjectNode) read(jdbc.sql("SELECT result::text FROM exam_attempts WHERE id = :id").param("id", attemptId).query(String.class).single());
        ExamSpeakingTotals.apply(result, activityId, score, note, Instant.now());
        jdbc.sql("UPDATE exam_attempts SET result = CAST(:result AS jsonb), points_earned = :earned WHERE id = :id")
                .param("result", result.toString()).param("earned", result.path("pointsEarned").asInt()).param("id", attemptId).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "exam.speaking_grade", "exam_attempt", attemptId.toString(), Map.of("activityId", activityId.toString(), "score", score));
        // Điểm đề đổi có thể làm em đạt hay không đạt đề chứng chỉ.
        events.publishEvent(new CourseResultChanged(row.studentId(), centerId, row.courseId()));
        return items(centerId, List.of(one(centerId, attemptId, activityId).orElseThrow())).get(0);
    }

    private Optional<Row> one(UUID centerId, UUID attemptId, UUID activityId) {
        return jdbc.sql(SELECT + FROM + " AND a.id = :attempt AND CAST(e ->> 'id' AS uuid) = :activity")
                .param("center", centerId).param("attempt", attemptId).param("activity", activityId).query(this::row).optional();
    }

    /** Mỗi đề chỉ đọc một lần dù nhiều em cùng thi. */
    private List<SpeakingItem> items(UUID centerId, List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> students = new HashSet<>();
        Set<UUID> courses = new HashSet<>();
        rows.forEach(row -> {
            students.add(row.studentId());
            courses.add(row.courseId());
        });
        Map<UUID, StudentCards.Card> nicknames = cards.cards(centerId, students);
        Map<UUID, String> courseTitles = catalog.titles(courses);
        Map<List<UUID>, Optional<PublishedCourses.DeliveredExam>> exams = new HashMap<>();
        List<SpeakingItem> items = new ArrayList<>();
        for (Row row : rows) {
            PublishedCourses.DeliveredExam exam = exams.computeIfAbsent(List.of(row.versionId(), row.lessonId()), k -> published.deliverExam(row.versionId(), row.courseId(), row.lessonId())).orElse(null);
            JsonNode prompt = exam == null ? null : exam.activities().stream().filter(a -> a.id().equals(row.activityId())).findFirst().map(PublishedCourses.ExamActivity::content).orElse(null);
            JsonNode node = read(row.node());
            JsonNode teacher = node.path("teacher");
            StudentCards.Card card = nicknames.get(row.studentId());
            items.add(new SpeakingItem(row.attemptId(), row.activityId(), exam == null ? null : exam.title(), courseTitles.get(row.courseId()), node.path("section").asText(null),
                    card == null ? null : card.nickname(), row.submittedAt(), prompt, node.get("feedback"),
                    (int) Math.round(node.path(node.has("aiFraction") ? "aiFraction" : "fraction").asDouble() * 100),
                    teacher.has("score") ? teacher.get("score").asInt() : null, teacher.path("comment").asText(null)));
        }
        return items;
    }

    private Row row(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
        return new Row(rs.getObject("attempt_id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class),
                rs.getObject("version_id", UUID.class), rs.getObject("submitted_at", OffsetDateTime.class).toInstant(), rs.getObject("activity_id", UUID.class), rs.getString("node"));
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }
}
