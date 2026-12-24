package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.learning.ExamWritings;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Giáo viên chấm bài viết (WRITING) của đề thi (B25). Chỉ bài viết ĐÃ TRẢ LỜI trong lần thi đã nộp của trung tâm này; điểm theo thang của đề (IELTS band 0 đến 9 bước 0,5; TOEIC Writing 0 đến 200
 * bội của 10; đề không có thang: 0 đến 100). Học sinh được xem trong danh sách bằng biệt danh (không tên thật, SĐT hay email). Chấm lại thì ghi đè; mọi lần chấm ghi nhật ký.
 * Điểm tổng của đề tính lúc đọc ({@link ExamScoring}), nên chấm xong là kết quả của học sinh đổi theo.
 */
@Service
class ExamGradingService implements ExamWritings {

    /** @param status {@code PENDING} chưa chấm, {@code GRADED} đã chấm; @param prompt đề bài (đã bỏ đáp án, URL media ký); @param student biệt danh, null nếu em chưa đặt */
    record WritingItem(UUID attemptId, UUID activityId, UUID lessonId, String lessonTitle, String section, String student, Instant submittedAt, String scoreScale, JsonNode prompt,
                       String text, String status, Double score, String comment, Instant gradedAt) {
    }

    private static final int MAX_COMMENT = 2000;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PublishedCourses published;
    private final StudentCards cards;
    private final AuditLog audit;

    ExamGradingService(JdbcClient jdbc, ObjectMapper json, PublishedCourses published, StudentCards cards, AuditLog audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.published = published;
        this.cards = cards;
        this.audit = audit;
    }

    private record Row(UUID attemptId, UUID studentId, UUID courseId, UUID lessonId, UUID versionId, Instant submittedAt, UUID activityId, String section, String answer,
                       Double score, String comment, Instant gradedAt) {
    }

    private static final String SELECT = """
            SELECT a.id AS attempt_id, a.student_id, a.course_id, a.lesson_id, a.version_id, a.submitted_at, CAST(e ->> 'id' AS uuid) AS activity_id,
                   e ->> 'section' AS section, (a.answers -> (e ->> 'id'))::text AS answer, g.score, g.comment, g.graded_at
            """;

    private static final String FROM = """
            FROM exam_attempts a
            CROSS JOIN LATERAL jsonb_array_elements(a.result -> 'activities') WITH ORDINALITY AS t(e, pos)
            LEFT JOIN exam_writing_grades g ON g.attempt_id = a.id AND g.activity_id = CAST(e ->> 'id' AS uuid)
            WHERE a.center_id = :center AND a.status = 'SUBMITTED' AND e ->> 'type' = 'WRITING' AND (e ->> 'answered')::boolean
              AND (:status = 'ALL' OR (:status = 'PENDING' AND g.attempt_id IS NULL) OR (:status = 'GRADED' AND g.attempt_id IS NOT NULL))""";

    /** Bài viết của các lần thi đã nộp, mới nhất trước, trong một lần thi theo thứ tự giáo viên soạn (IELTS: Task 1 rồi Task 2). Hai câu SELECT cố định (đếm và một trang) và một câu thẻ học sinh, không theo số dòng. */
    @Transactional(readOnly = true)
    PageResponse<WritingItem> list(UUID centerId, String status, int page, int size) {
        long total = jdbc.sql("SELECT count(*) " + FROM).param("center", centerId).param("status", status).query(Long.class).single();
        List<Row> rows = jdbc.sql(SELECT + FROM + " ORDER BY a.submitted_at DESC, a.id, t.pos LIMIT :size OFFSET :offset")
                .param("center", centerId).param("status", status).param("size", size).param("offset", (long) page * size).query(this::row).list();
        List<WritingItem> items = items(centerId, rows);
        return new PageResponse<>(items, page, size, total);
    }

    /** Gắn thẻ học sinh và nội dung đề vào các dòng bài viết: một câu thẻ, một lần đọc đề cho mỗi lần thi. */
    private List<WritingItem> items(UUID centerId, List<Row> rows) {
        Set<UUID> students = new HashSet<>();
        rows.forEach(row -> students.add(row.studentId()));
        Map<UUID, StudentCards.Card> nicknames = cards.cards(centerId, students);
        Map<UUID, PublishedCourses.DeliveredExam> exams = new HashMap<>();
        List<WritingItem> items = new ArrayList<>();
        for (Row row : rows) {
            PublishedCourses.DeliveredExam exam = exams.computeIfAbsent(row.attemptId(), k -> published.deliverExam(row.versionId(), row.courseId(), row.lessonId()).orElse(null));
            PublishedCourses.ExamActivity activity = exam == null ? null : exam.activities().stream().filter(a -> a.id().equals(row.activityId())).findFirst().orElse(null);
            StudentCards.Card card = nicknames.get(row.studentId());
            items.add(new WritingItem(row.attemptId(), row.activityId(), row.lessonId(), exam == null ? null : exam.title(), row.section(), card == null ? null : card.nickname(), row.submittedAt(),
                    exam == null ? "NONE" : exam.config().scoreScale(), activity == null ? null : activity.content(), textOf(row.answer()), row.score() == null ? "PENDING" : "GRADED", row.score(),
                    row.comment(), row.gradedAt()));
        }
        return items;
    }

    /**
     * Chấm (hoặc chấm lại) một bài viết.
     *
     * @throws ApiException 404 {@code WRITING_NOT_FOUND} (lần thi của trung tâm khác, chưa nộp, hay bài không phải bài viết đã trả lời), 400 {@code GRADE_INVALID}
     */
    @Transactional
    WritingItem grade(UUID centerId, UUID staffId, UUID attemptId, UUID activityId, double score, String comment) {
        Row row = jdbc.sql(SELECT + FROM + " AND a.id = :attempt AND CAST(e ->> 'id' AS uuid) = :activity")
                .param("center", centerId).param("status", "ALL").param("attempt", attemptId).param("activity", activityId).query(this::row).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WRITING_NOT_FOUND", "Không tìm thấy bài viết cần chấm."));
        String scale = published.examConfig(row.versionId(), row.courseId(), row.lessonId()).scoreScale();
        if (!validScore(scale, score)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "GRADE_INVALID", "Điểm không hợp lệ cho thang của đề.");
        }
        String note = comment == null || comment.isBlank() ? null : comment.strip();
        if (note != null && note.length() > MAX_COMMENT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "GRADE_INVALID", "Nhận xét tối đa " + MAX_COMMENT + " ký tự.");
        }
        jdbc.sql("""
                        INSERT INTO exam_writing_grades (attempt_id, activity_id, score, comment, graded_by) VALUES (:attempt, :activity, :score, :comment, :staff)
                        ON CONFLICT (attempt_id, activity_id) DO UPDATE SET score = EXCLUDED.score, comment = EXCLUDED.comment, graded_by = EXCLUDED.graded_by, graded_at = now()""")
                .param("attempt", attemptId).param("activity", activityId).param("score", score).param("comment", note).param("staff", staffId).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "exam.writing_grade", "exam_attempt", attemptId.toString(), Map.of("activityId", activityId.toString(), "score", score));
        Row graded = jdbc.sql(SELECT + FROM + " AND a.id = :attempt AND CAST(e ->> 'id' AS uuid) = :activity")
                .param("center", centerId).param("status", "ALL").param("attempt", attemptId).param("activity", activityId).query(this::row).single();
        return items(centerId, List.of(graded)).get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Writing> find(UUID centerId, UUID attemptId, UUID activityId) {
        List<Row> rows = jdbc.sql(SELECT + FROM + " AND a.id = :attempt ORDER BY t.pos")
                .param("center", centerId).param("status", "ALL").param("attempt", attemptId).query(this::row).list();
        return rows.stream().filter(row -> row.activityId().equals(activityId)).findFirst().map(row -> {
            WritingItem item = items(centerId, List.of(row)).get(0);
            WritingGuide guide = published.writingGuide(row.versionId(), row.courseId(), row.activityId()).orElse(null);
            boolean percent = !"IELTS_BAND".equals(item.scoreScale()) && !"TOEIC_SCALED".equals(item.scoreScale());
            return new Writing(row.studentId(), item.prompt(), item.text(), guide, siblingText(row, rows), percent ? row.score() : null);
        });
    }

    /**
     * Movers viết câu có hai câu về cùng một tranh: AI cần câu kia để biết em có chép lại không. Cùng tranh nghĩa là hai bài cùng dạng, cùng phần, cùng mô tả tranh; đề có nhiều tranh thì không ghép nhầm
     * câu của tranh khác. Không rõ câu nào (không đúng một câu khớp) thì thôi.
     */
    private String siblingText(Row current, List<Row> rows) {
        WritingGuide guide = published.writingGuide(current.versionId(), current.courseId(), current.activityId()).orElse(null);
        if (guide == null || !"MOVERS_WRITE_SENTENCE".equals(guide.taskType())) {
            return null;
        }
        List<Row> others = rows.stream().filter(row -> !row.activityId().equals(current.activityId()) && Objects.equals(row.section(), current.section()))
                .filter(row -> published.writingGuide(row.versionId(), row.courseId(), row.activityId())
                        .map(g -> guide.taskType().equals(g.taskType()) && Objects.equals(guide.visualFacts(), g.visualFacts())).orElse(false))
                .toList();
        return others.size() == 1 ? textOf(others.get(0).answer()) : null;
    }

    static boolean validScore(String scale, double score) {
        return switch (scale) {
            case "IELTS_BAND" -> score >= 0 && score <= 9 && score * 2 == Math.rint(score * 2);
            case "TOEIC_SCALED" -> score >= 0 && score <= ExamScoring.TOEIC_WRITING_MAX && score % ExamScoring.TOEIC_WRITING_STEP == 0;
            default -> score >= 0 && score <= 100 && score == Math.rint(score);
        };
    }

    private String textOf(String answer) {
        if (answer == null) {
            return null;
        }
        try {
            JsonNode node = json.readTree(answer);
            return node.path("text").isTextual() ? node.get("text").asText() : null;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }

    private Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        OffsetDateTime graded = rs.getObject("graded_at", OffsetDateTime.class);
        java.math.BigDecimal score = rs.getBigDecimal("score");
        return new Row(rs.getObject("attempt_id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class),
                rs.getObject("version_id", UUID.class), rs.getObject("submitted_at", OffsetDateTime.class).toInstant(), rs.getObject("activity_id", UUID.class), rs.getString("section"),
                rs.getString("answer"), score == null ? null : score.doubleValue(), rs.getString("comment"), graded == null ? null : graded.toInstant());
    }
}
