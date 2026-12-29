package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.content.WritingRubrics;
import com.moovpark.moovapp.learning.ExamWritingDrafts;
import com.moovpark.moovapp.learning.ExamWritings;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Giáo viên chấm bài viết (WRITING) của đề thi (B25). Chỉ bài viết ĐÃ TRẢ LỜI trong lần thi đã nộp của trung tâm này. Học sinh hiện trong danh sách bằng biệt danh (không tên thật, SĐT hay email).
 * Chấm lại thì ghi đè; mọi lần chấm ghi nhật ký. Điểm tổng của đề tính lúc đọc ({@link ExamScoring}), nên chấm xong là kết quả của học sinh đổi theo.
 *
 * <p>Hai cách chấm. Bài có dạng đề mà thang của đề đúng thang của bộ đó ({@link WritingRubrics#examScale}): giáo viên chấm TỪNG TIÊU CHÍ, server tự tính điểm bài (IELTS trung bình làm tròn tới 0,5;
 * Cambridge quy về 0 đến 100; TOEIC Viết là điểm thô của câu). Bài còn lại (không có dạng đề, hay đề cũ đã xuất bản lệch thang): một điểm số theo thang của đề như trước (IELTS band 0 đến 9 bước 0,5;
 * TOEIC 0 đến 200 bội của 10; đề không có thang: 0 đến 100).</p>
 */
@Service
class ExamGradingService implements ExamWritings {

    /**
     * @param status {@code PENDING} chưa chấm, {@code GRADED} đã chấm; @param prompt đề bài (đã bỏ đáp án, URL media ký); @param student biệt danh, null nếu em chưa đặt
     * @param criteria bộ tiêu chí phải chấm, null nếu bài chấm bằng một điểm số; @param grades điểm từng tiêu chí đã chấm, null nếu chưa chấm theo tiêu chí
     * @param system hệ thi suy từ dạng đề (MOVERS, FLYERS, KET, PET, IELTS, TOEIC), null nếu bài không cài dạng đề
     */
    record WritingItem(UUID attemptId, UUID activityId, UUID lessonId, String lessonTitle, String section, String student, Instant submittedAt, String scoreScale, JsonNode prompt,
                       String text, String status, Double score, String comment, Instant gradedAt, String courseTitle, String rubric, String taskType, String system,
                       List<WritingRubrics.RubricCriterion> criteria, Map<String, Integer> grades, int wordCount, Integer minWords, boolean hasDraft) {
    }

    /**
     * Một trang của hàng chờ chấm. {@code total} là số bài khớp bộ lọc (kể cả hệ); {@code allCount} và {@code systemCounts} đếm theo trạng thái đang lọc, KHÔNG theo hệ (cho các nút lọc), bài không
     * có hệ chỉ nằm trong {@code allCount}.
     */
    record WritingQueuePage(List<WritingItem> items, int page, int size, long total, long allCount, Map<String, Long> systemCounts) {
    }

    private static final int MAX_COMMENT = 2000;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PublishedCourses published;
    private final CourseCatalog catalog;
    private final StudentCards cards;
    private final ExamWritingDrafts drafts;
    private final InAppNotifications notifications;
    private final AuditLog audit;

    ExamGradingService(JdbcClient jdbc, ObjectMapper json, PublishedCourses published, CourseCatalog catalog, StudentCards cards, ExamWritingDrafts drafts,
                       InAppNotifications notifications, AuditLog audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.published = published;
        this.catalog = catalog;
        this.cards = cards;
        this.drafts = drafts;
        this.notifications = notifications;
        this.audit = audit;
    }

    private record Row(UUID attemptId, UUID studentId, UUID courseId, UUID lessonId, UUID versionId, Instant submittedAt, UUID activityId, String section, String answer,
                       Double score, String comment, Instant gradedAt, String criteria) {
    }

    private static final String SELECT = """
            SELECT a.id AS attempt_id, a.student_id, a.course_id, a.lesson_id, a.version_id, a.submitted_at, CAST(e ->> 'id' AS uuid) AS activity_id,
                   e ->> 'section' AS section, (a.answers -> (e ->> 'id'))::text AS answer, g.score, g.comment, g.graded_at, g.criteria::text AS criteria
            """;

    private static final String TABLES = """
            FROM exam_attempts a
            CROSS JOIN LATERAL jsonb_array_elements(a.result -> 'activities') WITH ORDINALITY AS t(e, pos)
            LEFT JOIN exam_writing_grades g ON g.attempt_id = a.id AND g.activity_id = CAST(e ->> 'id' AS uuid)
            """;

    private static final String WHERE = """
            WHERE a.center_id = :center AND a.status = 'SUBMITTED' AND e ->> 'type' = 'WRITING' AND (e ->> 'answered')::boolean
              AND (:status = 'ALL' OR (:status = 'PENDING' AND g.attempt_id IS NULL) OR (:status = 'GRADED' AND g.attempt_id IS NOT NULL))
            """;

    /** Hệ thi nằm trong bản đã xuất bản (bảng của {@code content}) chứ không ở bảng của module này: đưa vào câu SQL dưới dạng một mảng để lọc, đếm và phân trang đúng. */
    private static final String SYSTEMS = """
            LEFT JOIN jsonb_to_recordset(CAST(:systems AS jsonb)) AS m(version uuid, activity uuid, system text) ON m.version = a.version_id AND m.activity = CAST(e ->> 'id' AS uuid)
            """;

    private static final String ONE = SELECT + TABLES + WHERE + " AND a.id = :attempt AND CAST(e ->> 'id' AS uuid) = :activity";

    /**
     * Bài viết của các lần thi đã nộp, mới nhất trước ({@code oldestFirst}: cũ nhất trước). Số câu SELECT cố định, không theo số dòng: bản xuất bản có mặt, dạng đề của chúng, số bài theo hệ, một
     * trang, thẻ học sinh, tên khoá, bản AI nháp (cộng một câu ký media cho mỗi đề khác nhau trong trang).
     *
     * @param system chỉ bài của hệ này, null là mọi hệ; @param attemptId chỉ bài của lần thi này (màn chấm cần cả các bài cùng lần thi), null là mọi lần thi
     */
    @Transactional(readOnly = true)
    WritingQueuePage list(UUID centerId, String status, String system, UUID attemptId, boolean oldestFirst, int page, int size) {
        String where = WHERE + (attemptId == null ? "" : " AND a.id = :attempt\n");
        Map<String, Object> filter = new HashMap<>(Map.of("center", centerId, "status", status));
        if (attemptId != null) {
            filter.put("attempt", attemptId);
        }
        List<UUID> versions = jdbc.sql("SELECT DISTINCT a.version_id " + TABLES + where).params(filter).query(UUID.class).list();
        Map<String, Long> counts = new LinkedHashMap<>();
        WritingRubrics.SYSTEMS.forEach(name -> counts.put(name, 0L));
        if (versions.isEmpty()) {
            return new WritingQueuePage(List.of(), page, size, 0, 0, counts);
        }
        filter.put("systems", write(published.writingRubrics(versions).stream().filter(w -> WritingRubrics.system(w.rubric()) != null)
                .map(w -> Map.of("version", w.versionId(), "activity", w.activityId(), "system", WritingRubrics.system(w.rubric()))).toList()));
        long[] all = new long[1];
        jdbc.sql("SELECT m.system, count(*) AS n " + TABLES + SYSTEMS + where + " GROUP BY m.system").params(filter)
                .query(rs -> {
                    long n = rs.getLong("n");
                    all[0] += n;
                    if (rs.getString("system") != null) {
                        counts.put(rs.getString("system"), n);
                    }
                });
        long total = system == null ? all[0] : counts.getOrDefault(system, 0L);
        Map<String, Object> paged = new HashMap<>(filter);
        paged.put("size", size);
        paged.put("offset", (long) page * size);
        if (system != null) {
            paged.put("system", system);
        }
        List<Row> rows = jdbc.sql(SELECT + TABLES + SYSTEMS + where + (system == null ? "" : " AND m.system = :system\n")
                        + " ORDER BY a.submitted_at " + (oldestFirst ? "ASC" : "DESC") + ", a.id, t.pos LIMIT :size OFFSET :offset")
                .params(paged).query(this::row).list();
        return new WritingQueuePage(items(centerId, rows), page, size, total, all[0], counts);
    }

    /** Gắn thẻ học sinh, tên khoá, bản nháp và nội dung đề vào các dòng bài viết: mỗi đề chỉ đọc một lần dù nhiều em cùng thi. */
    private List<WritingItem> items(UUID centerId, List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> students = new HashSet<>();
        Set<UUID> courses = new HashSet<>();
        Set<UUID> attempts = new HashSet<>();
        rows.forEach(row -> {
            students.add(row.studentId());
            courses.add(row.courseId());
            attempts.add(row.attemptId());
        });
        Map<UUID, StudentCards.Card> nicknames = cards.cards(centerId, students);
        Map<UUID, String> courseTitles = catalog.titles(courses);
        Set<ExamWritingDrafts.DraftedWriting> drafted = drafts.drafted(centerId, attempts);
        Map<List<UUID>, Optional<PublishedCourses.DeliveredExam>> exams = new HashMap<>();
        List<WritingItem> items = new ArrayList<>();
        for (Row row : rows) {
            PublishedCourses.DeliveredExam exam = exams.computeIfAbsent(List.of(row.versionId(), row.lessonId()),
                    k -> published.deliverExam(row.versionId(), row.courseId(), row.lessonId())).orElse(null);
            PublishedCourses.ExamActivity activity = activity(exam, row.activityId());
            String scale = exam == null ? "NONE" : exam.config().scoreScale();
            WritingGuide guide = guide(row).orElse(null);
            List<WritingRubrics.RubricCriterion> criteria = criteria(guide, scale);
            String text = textOf(row.answer());
            StudentCards.Card card = nicknames.get(row.studentId());
            items.add(new WritingItem(row.attemptId(), row.activityId(), row.lessonId(), exam == null ? null : exam.title(), row.section(), card == null ? null : card.nickname(), row.submittedAt(),
                    scale, activity == null ? null : activity.content(), text, row.score() == null ? "PENDING" : "GRADED", row.score(), row.comment(), row.gradedAt(),
                    courseTitles.get(row.courseId()), guide == null ? null : guide.rubric(), guide == null ? null : guide.taskType(), guide == null ? null : WritingRubrics.system(guide.rubric()),
                    criteria, criteria == null ? null : marksOf(row.criteria()), words(text), minWords(activity),
                    drafted.contains(new ExamWritingDrafts.DraftedWriting(row.attemptId(), row.activityId()))));
        }
        return items;
    }

    /**
     * Chấm (hoặc chấm lại) một bài viết, bằng {@code criteria} hay {@code score} tuỳ bài. Chấm xong bài viết cuối cùng của lần thi thì em nhận MỘT thông báo.
     *
     * @throws ApiException 404 {@code WRITING_NOT_FOUND} (lần thi của trung tâm khác, chưa nộp, hay bài không phải bài viết đã trả lời), 400 {@code GRADE_INVALID}
     */
    @Transactional
    WritingItem grade(UUID centerId, UUID staffId, UUID attemptId, UUID activityId, Double score, Map<String, BigDecimal> criteria, String comment) {
        // Khoá lần thi TRƯỚC khi đọc: hai giáo viên chấm hai bài cùng lúc đi lần lượt, không thì không ai thấy điểm chưa commit của người kia và em không được báo.
        jdbc.sql("SELECT id FROM exam_attempts WHERE id = :attempt AND center_id = :center FOR NO KEY UPDATE")
                .param("attempt", attemptId).param("center", centerId).query(UUID.class).optional();
        Row row = one(centerId, attemptId, activityId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WRITING_NOT_FOUND", "Không tìm thấy bài viết cần chấm."));
        String scale = published.examConfig(row.versionId(), row.courseId(), row.lessonId()).scoreScale();
        List<WritingRubrics.RubricCriterion> rubric = criteria(guide(row).orElse(null), scale);
        Map<String, Integer> marks = null;
        double value;
        if (rubric != null) {
            if (score != null || criteria == null) {
                throw invalid("Bài này chấm theo tiêu chí: gửi điểm từng tiêu chí, không gửi một điểm số.");
            }
            marks = marks(rubric, criteria);
            value = total(scale, rubric, marks);
        } else {
            if (criteria != null) {
                throw invalid("Bài này chấm bằng một điểm số, không theo tiêu chí.");
            }
            if (score == null || !validScore(scale, score)) {
                throw invalid("Điểm không hợp lệ cho thang của đề.");
            }
            value = score;
        }
        String note = comment == null || comment.isBlank() ? null : comment.strip();
        if (note != null && note.length() > MAX_COMMENT) {
            throw invalid("Nhận xét tối đa " + MAX_COMMENT + " ký tự.");
        }
        jdbc.sql("""
                        INSERT INTO exam_writing_grades (attempt_id, activity_id, score, criteria, comment, graded_by) VALUES (:attempt, :activity, :score, CAST(:criteria AS jsonb), :comment, :staff)
                        ON CONFLICT (attempt_id, activity_id) DO UPDATE SET score = EXCLUDED.score, criteria = EXCLUDED.criteria, comment = EXCLUDED.comment, graded_by = EXCLUDED.graded_by,
                            graded_at = now()""")
                .param("attempt", attemptId).param("activity", activityId).param("score", value).param("criteria", marks == null ? null : write(marks), Types.VARCHAR)
                .param("comment", note).param("staff", staffId).update();
        Map<String, Object> detail = new LinkedHashMap<>(Map.of("activityId", activityId.toString(), "score", value));
        if (marks != null) {
            detail.put("criteria", marks);
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "exam.writing_grade", "exam_attempt", attemptId.toString(), detail);
        WritingItem item = items(centerId, List.of(one(centerId, attemptId, activityId).orElseThrow())).get(0);
        // Chỉ lần chấm ĐẦU của bài mới có thể làm lần thi "đã chấm hết": chấm lại không báo nữa (kể cả khi thông báo cũ đã bị dọn khỏi hộp thư).
        if (row.score() == null && ungraded(centerId, attemptId) == 0) {
            notifications.push(row.studentId(), centerId, InAppNotifications.Kind.WRITING_GRADED, Map.of("courseId", row.courseId(), "lessonId", row.lessonId(), "attemptId", attemptId,
                    "lessonTitle", Objects.toString(item.lessonTitle(), "")), "writing-graded:" + attemptId);
        }
        return item;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Writing> find(UUID centerId, UUID attemptId, UUID activityId) {
        List<Row> rows = jdbc.sql(SELECT + TABLES + WHERE + " AND a.id = :attempt ORDER BY t.pos")
                .param("center", centerId).param("status", "ALL").param("attempt", attemptId).query(this::row).list();
        return rows.stream().filter(row -> row.activityId().equals(activityId)).findFirst().map(row -> {
            PublishedCourses.DeliveredExam exam = published.deliverExam(row.versionId(), row.courseId(), row.lessonId()).orElse(null);
            PublishedCourses.ExamActivity activity = activity(exam, activityId);
            boolean percent = exam == null || "NONE".equals(exam.config().scoreScale());
            return new Writing(row.studentId(), activity == null ? null : activity.content(), textOf(row.answer()), guide(row).orElse(null), siblingText(row, rows), percent ? row.score() : null);
        });
    }

    @Override
    @Transactional
    public Map<UUID, Integer> claimUnannounced() {
        Map<UUID, Integer> counts = new HashMap<>();
        // Một câu: đánh dấu mọi lần thi đã nộp chưa xét, rồi đếm bài viết đã trả lời mà chưa chấm trong số đó (giáo viên chấm trước khi job chạy thì không báo).
        jdbc.sql("""
                        WITH claimed AS (
                            UPDATE exam_attempts SET staff_notified_at = now()
                             WHERE status = 'SUBMITTED' AND staff_notified_at IS NULL
                            RETURNING id, center_id, result)
                        SELECT c.center_id, count(*) AS n
                          FROM claimed c CROSS JOIN LATERAL jsonb_array_elements(c.result -> 'activities') AS t(e)
                         WHERE e ->> 'type' = 'WRITING' AND (e ->> 'answered')::boolean
                           AND NOT EXISTS (SELECT 1 FROM exam_writing_grades g WHERE g.attempt_id = c.id AND g.activity_id = CAST(e ->> 'id' AS uuid))
                         GROUP BY c.center_id""")
                .query(rs -> {
                    counts.put(rs.getObject("center_id", UUID.class), rs.getInt("n"));
                });
        return counts;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> ungradedWritings(UUID centerId, UUID attemptId) {
        return jdbc.sql(SELECT + TABLES + WHERE + " AND a.id = :attempt ORDER BY t.pos")
                .param("center", centerId).param("status", "PENDING").param("attempt", attemptId).query(this::row).list().stream().map(Row::activityId).toList();
    }

    private Optional<Row> one(UUID centerId, UUID attemptId, UUID activityId) {
        return jdbc.sql(ONE).param("center", centerId).param("status", "ALL").param("attempt", attemptId).param("activity", activityId).query(this::row).optional();
    }

    private long ungraded(UUID centerId, UUID attemptId) {
        return jdbc.sql("SELECT count(*) " + TABLES + WHERE + " AND a.id = :attempt")
                .param("center", centerId).param("status", "PENDING").param("attempt", attemptId).query(Long.class).single();
    }

    private Optional<WritingGuide> guide(Row row) {
        return published.writingGuide(row.versionId(), row.courseId(), row.activityId());
    }

    private static PublishedCourses.ExamActivity activity(PublishedCourses.DeliveredExam exam, UUID activityId) {
        return exam == null ? null : exam.activities().stream().filter(a -> a.id().equals(activityId)).findFirst().orElse(null);
    }

    /** Bộ tiêu chí phải chấm: chỉ khi thang của đề đúng thang của dạng đề. Đề cũ lệch thang trả null, chấm bằng một điểm số. */
    private static List<WritingRubrics.RubricCriterion> criteria(WritingGuide guide, String scale) {
        return guide == null || !scale.equals(WritingRubrics.examScale(guide.rubric())) ? null : WritingRubrics.criteria(guide.rubric(), guide.taskType());
    }

    /** Đủ đúng các mã của bộ, mỗi điểm là số nguyên trong 0 đến max; trả theo thứ tự của bộ. */
    static Map<String, Integer> marks(List<WritingRubrics.RubricCriterion> rubric, Map<String, BigDecimal> given) {
        if (given.size() != rubric.size()) {
            throw invalid("Cần chấm đúng và đủ các tiêu chí: " + rubric.stream().map(WritingRubrics.RubricCriterion::code).toList() + ".");
        }
        Map<String, Integer> marks = new LinkedHashMap<>();
        for (WritingRubrics.RubricCriterion criterion : rubric) {
            BigDecimal mark = given.get(criterion.code());
            if (mark == null || mark.stripTrailingZeros().scale() > 0 || mark.signum() < 0 || mark.compareTo(BigDecimal.valueOf(criterion.max())) > 0) {
                throw invalid("Tiêu chí " + criterion.code() + " cần một số nguyên từ 0 đến " + criterion.max() + ".");
            }
            marks.put(criterion.code(), mark.intValue());
        }
        return marks;
    }

    /** Điểm bài từ tiêu chí: IELTS trung bình làm tròn tới 0,5; TOEIC Viết là điểm thô; Cambridge (đề không thang) quy tổng về 0 đến 100. */
    static double total(String scale, List<WritingRubrics.RubricCriterion> rubric, Map<String, Integer> marks) {
        int sum = marks.values().stream().mapToInt(Integer::intValue).sum();
        return switch (scale) {
            case "IELTS_BAND" -> ExamScoring.roundBand((double) sum / rubric.size());
            case "TOEIC_RAW" -> sum;
            default -> Math.round(sum * 100.0 / rubric.stream().mapToInt(WritingRubrics.RubricCriterion::max).sum());
        };
    }

    /**
     * Movers viết câu có hai câu về cùng một tranh: AI cần câu kia để biết em có chép lại không. Cùng tranh nghĩa là hai bài cùng dạng, cùng phần, cùng mô tả tranh; đề có nhiều tranh thì không ghép nhầm
     * câu của tranh khác. Không rõ câu nào (không đúng một câu khớp) thì thôi.
     */
    private String siblingText(Row current, List<Row> rows) {
        WritingGuide guide = guide(current).orElse(null);
        if (guide == null || !"MOVERS_WRITE_SENTENCE".equals(guide.taskType())) {
            return null;
        }
        List<Row> others = rows.stream().filter(row -> !row.activityId().equals(current.activityId()) && Objects.equals(row.section(), current.section()))
                .filter(row -> guide(row).map(g -> guide.taskType().equals(g.taskType()) && Objects.equals(guide.visualFacts(), g.visualFacts())).orElse(false))
                .toList();
        return others.size() == 1 ? textOf(others.get(0).answer()) : null;
    }

    /** Điểm số gửi thẳng (không theo tiêu chí). {@code TOEIC_RAW} không nhận: đề thang này đã buộc mọi bài viết có bộ tiêu chí lúc xuất bản. */
    static boolean validScore(String scale, double score) {
        return switch (scale) {
            case "IELTS_BAND" -> score >= 0 && score <= 9 && score * 2 == Math.rint(score * 2);
            case "TOEIC_SCALED" -> score >= 0 && score <= ExamScoring.TOEIC_WRITING_MAX && score % ExamScoring.TOEIC_WRITING_STEP == 0;
            case "TOEIC_RAW" -> false;
            default -> score >= 0 && score <= 100 && score == Math.rint(score);
        };
    }

    /** Số chữ tối thiểu em đã thấy ở đề (nội dung phát ra đã chọn giữa dạng đề và số giáo viên đặt); null nếu đề không đòi. */
    private static Integer minWords(PublishedCourses.ExamActivity activity) {
        JsonNode min = activity == null ? null : activity.content().get("minWords");
        return min == null || !min.isInt() ? null : min.asInt();
    }

    /** Đếm chữ như phòng viết của web: tách theo khoảng trắng. */
    private static int words(String text) {
        return text == null || text.isBlank() ? 0 : text.strip().split("\\s+").length;
    }

    private String textOf(String answer) {
        if (answer == null) {
            return null;
        }
        try {
            JsonNode node = json.readTree(answer);
            return node.path("text").isTextual() ? node.get("text").asText() : null;
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private Map<String, Integer> marksOf(String criteria) {
        if (criteria == null) {
            return null;
        }
        try {
            return json.readValue(criteria, new TypeReference<LinkedHashMap<String, Integer>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Điểm tiêu chí đã lưu không đọc được", e);
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "GRADE_INVALID", message);
    }

    private Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        OffsetDateTime graded = rs.getObject("graded_at", OffsetDateTime.class);
        BigDecimal score = rs.getBigDecimal("score");
        return new Row(rs.getObject("attempt_id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class),
                rs.getObject("version_id", UUID.class), rs.getObject("submitted_at", OffsetDateTime.class).toInstant(), rs.getObject("activity_id", UUID.class), rs.getString("section"),
                rs.getString("answer"), score == null ? null : score.doubleValue(), rs.getString("comment"), graded == null ? null : graded.toInstant(), rs.getString("criteria"));
    }
}
