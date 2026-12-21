package com.moovpark.moovapp.learning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Số liệu học tập cho báo cáo của giáo viên (plan mục 4.9, tuần 6, lát B6). API công khai của module {@code learning}: module
 * {@code report} không đọc bảng của {@code learning}. Mọi hàm lọc theo {@code center_id} do người gọi lấy từ host.
 *
 * <p>Đọc từ các bảng cộng dồn ({@code activity_progress}, {@code student_stats}) và {@code exam_attempts}, một câu SELECT cho cả danh
 * sách học sinh (không mỗi học sinh một câu). Tiến độ chỉ đếm bài tập có trong bản xuất bản mới nhất, như app của học sinh.</p>
 */
@Service
public class StudentReports {

    public record StudentCourse(UUID studentId, UUID courseId) {
    }

    /** @param lastActivityAt lần làm bài gần nhất trong khoá (mọi bài tập, kể cả bài đã bị xoá); null nếu chưa làm gì */
    public record CourseProgress(int activitiesDone, int activitiesTotal, Instant lastActivityAt) {
    }

    /**
     * @param streak chuỗi ngày hiện tại (0 nếu đã đứt); @param nickname null nếu chưa đặt
     */
    public record StudentStat(int xp, int activitiesCompleted, int streak, int streakBest, String nickname) {
    }

    /** Điểm của một bài tập: lần làm ĐẦU (tính điểm), lần tốt nhất, số lần làm. */
    public record ActivityScore(UUID activityId, UUID lessonId, double firstFraction, int firstPoints, double bestFraction, int attempts, Instant completedAt) {
    }

    /** @param sections điểm theo phần ({@code name}, {@code pointsEarned}, {@code pointsPossible}, {@code ungradedAnswers}); null khi chưa nộp */
    public record ExamAttempt(UUID id, UUID studentId, UUID courseId, UUID lessonId, String status, Instant startedAt, Instant submittedAt,
                              boolean autoSubmitted, Integer pointsEarned, Integer pointsPossible, JsonNode sections) {
    }

    /**
     * Một lần thi đã nộp, đủ để giáo viên xem: kết quả từng bài và bài viết của học sinh.
     *
     * @param result kết quả đã chấm (từng bài kèm đáp án đúng: giáo viên là người soạn đề)
     * @param writing bài viết (WRITING) đã nộp, theo id bài tập
     */
    public record ExamAttemptDetail(ExamAttempt attempt, JsonNode result, Map<UUID, String> writing) {
    }

    /** Số liệu một ngày học (mọi bài học cộng lại), cho dashboard phụ huynh (B16). {@code activities}: bài làm lần đầu; {@code seconds}: thời gian app đo. */
    public record DayStat(LocalDate day, int activities, int seconds, int xp) {
    }

    /**
     * Độ đúng của một bài học, cộng cả các ngày: {@code scored} là số bài CÓ chấm điểm đã làm lần đầu (mẫu số), {@code correct} là số bài
     * đúng hoàn toàn ngay lần đầu. Thẻ từ và bài đọc không có điểm nên không vào mẫu số.
     */
    public record LessonAccuracy(UUID lessonId, int scored, int correct, int points, int pointsPossible) {
    }

    private final JdbcClient jdbc;
    private final PublishedCourses published;
    private final CenterLookup centers;
    private final ObjectMapper json;
    private final PlatformSettings platform;

    StudentReports(JdbcClient jdbc, PublishedCourses published, CenterLookup centers, ObjectMapper json, PlatformSettings platform) {
        this.platform = platform;
        this.jdbc = jdbc;
        this.published = published;
        this.centers = centers;
        this.json = json;
    }

    /** Tiến độ của từng (học sinh, khoá): một câu SELECT cho mỗi khoá khác nhau trong danh sách. Cặp chưa làm gì có 0 bài. */
    @Transactional(readOnly = true)
    public Map<StudentCourse, CourseProgress> courseProgress(UUID centerId, Collection<StudentCourse> pairs) {
        Map<StudentCourse, CourseProgress> progress = new HashMap<>();
        Map<UUID, Set<UUID>> studentsByCourse = pairs.stream().collect(Collectors.groupingBy(StudentCourse::courseId,
                Collectors.mapping(StudentCourse::studentId, Collectors.toSet())));
        studentsByCourse.forEach((courseId, students) -> {
            Set<UUID> inCourse = new HashSet<>();
            published.outline(centerId, courseId).ifPresent(outline -> outline.modules().forEach(m -> m.lessons().forEach(l -> l.activities().forEach(a -> inCourse.add(a.id())))));
            // Hai bảng đếm: bài trong bản xuất bản mới nhất (tử số của tiến độ), và lần làm gần nhất tính trên mọi bài.
            String done = inCourse.isEmpty() ? "0" : "count(*) FILTER (WHERE activity_id IN (:ids))";
            var query = jdbc.sql("SELECT student_id, " + done + " AS done, max(updated_at) AS last FROM activity_progress"
                            + " WHERE center_id = :center AND course_id = :course AND student_id IN (:students) GROUP BY student_id")
                    .param("center", centerId).param("course", courseId).param("students", students);
            if (!inCourse.isEmpty()) {
                query = query.param("ids", inCourse);
            }
            Set<UUID> seen = new HashSet<>();
            query.query((rs, i) -> {
                UUID student = rs.getObject("student_id", UUID.class);
                seen.add(student);
                progress.put(new StudentCourse(student, courseId), new CourseProgress(rs.getInt("done"), inCourse.size(),
                        rs.getObject("last", OffsetDateTime.class).toInstant()));
                return null;
            }).list();
            students.stream().filter(s -> !seen.contains(s)).forEach(s -> progress.put(new StudentCourse(s, courseId), new CourseProgress(0, inCourse.size(), null)));
        });
        return progress;
    }

    /** XP, streak, biệt danh của một nhóm học sinh ở trung tâm này. Học sinh chưa làm bài nào vắng trong kết quả. */
    @Transactional(readOnly = true)
    public Map<UUID, StudentStat> stats(UUID centerId, Collection<UUID> studentIds) {
        Map<UUID, StudentStat> stats = new HashMap<>();
        if (studentIds.isEmpty()) {
            return stats;
        }
        ZoneId zone = centers.learningSettings(centerId).map(CenterLookup.LearningSettings::zone).orElse(ZoneId.of("UTC"));
        LocalDate today = LocalDate.now(zone);
        int grace = platform.getInt("gamification.streak_grace_days");
        jdbc.sql("SELECT student_id, xp_total, activities_completed, streak_current, streak_best, last_active_date, nickname FROM student_stats"
                        + " WHERE center_id = :center AND student_id IN (:students)")
                .param("center", centerId).param("students", studentIds)
                .query((rs, i) -> {
                    LocalDate last = rs.getObject("last_active_date", LocalDate.class);
                    boolean alive = StreakRules.alive(last, today, grace);
                    return stats.put(rs.getObject("student_id", UUID.class), new StudentStat(rs.getInt("xp_total"), rs.getInt("activities_completed"),
                            alive ? rs.getInt("streak_current") : 0, rs.getInt("streak_best"), rs.getString("nickname")));
                }).list();
        return stats;
    }

    /** Điểm từng bài tập của một học sinh trong một khoá (chỉ bài đã làm). */
    @Transactional(readOnly = true)
    public List<ActivityScore> activityScores(UUID centerId, UUID studentId, UUID courseId) {
        return jdbc.sql("SELECT activity_id, lesson_id, first_fraction, first_points, best_fraction, attempts, completed_at FROM activity_progress"
                        + " WHERE center_id = :center AND student_id = :student AND course_id = :course ORDER BY completed_at")
                .param("center", centerId).param("student", studentId).param("course", courseId)
                .query((rs, i) -> new ActivityScore(rs.getObject("activity_id", UUID.class), rs.getObject("lesson_id", UUID.class),
                        rs.getDouble("first_fraction"), rs.getInt("first_points"), rs.getDouble("best_fraction"), rs.getInt("attempts"),
                        rs.getObject("completed_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    /** Các lần thi của một học sinh trong một khoá, mới nhất trước (tối đa 100). */
    @Transactional(readOnly = true)
    public List<ExamAttempt> examAttempts(UUID centerId, UUID studentId, UUID courseId) {
        return jdbc.sql(EXAM_SELECT + " WHERE center_id = :center AND student_id = :student AND course_id = :course ORDER BY started_at DESC LIMIT 100")
                .param("center", centerId).param("student", studentId).param("course", courseId)
                .query((rs, i) -> examAttempt(rs)).list();
    }

    /**
     * Như {@link #examAttempts} cho NHIỀU khoá trong MỘT câu SELECT (tối đa 100 lần thi mới nhất mỗi khoá), gộp theo khoá. Khoá không có lần thi nào không có khoá trong map.
     * Số câu SQL không tăng theo số khoá.
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<ExamAttempt>> examAttemptsByCourse(UUID centerId, UUID studentId, Collection<UUID> courseIds) {
        Map<UUID, List<ExamAttempt>> byCourse = new HashMap<>();
        if (courseIds.isEmpty()) {
            return byCourse;
        }
        jdbc.sql("""
                        SELECT id, student_id, course_id, lesson_id, status, started_at, submitted_at, auto_submitted, points_earned, points_possible, sections FROM (
                            SELECT id, student_id, course_id, lesson_id, status, started_at, submitted_at, auto_submitted, points_earned, points_possible,
                                   result->'sections' AS sections,
                                   row_number() OVER (PARTITION BY course_id ORDER BY started_at DESC) AS rn
                              FROM exam_attempts WHERE center_id = :center AND student_id = :student AND course_id IN (:courses)) t
                         WHERE rn <= 100 ORDER BY started_at DESC""")
                .param("center", centerId).param("student", studentId).param("courses", courseIds)
                .query((rs, i) -> examAttempt(rs)).list()
                .forEach(attempt -> byCourse.computeIfAbsent(attempt.courseId(), k -> new ArrayList<>()).add(attempt));
        return byCourse;
    }

    /** Các lần thi ĐÃ NỘP của mọi học sinh trong một nhóm, cho bảng điểm theo phần (xuất Excel). */
    @Transactional(readOnly = true)
    public List<ExamAttempt> submittedExams(UUID centerId, Collection<UUID> studentIds, UUID courseId) {
        if (studentIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(EXAM_SELECT + " WHERE center_id = :center AND student_id IN (:students) AND course_id = :course AND status = 'SUBMITTED' ORDER BY submitted_at")
                .param("center", centerId).param("students", studentIds).param("course", courseId)
                .query((rs, i) -> examAttempt(rs)).list();
    }

    /** Một lần thi đã nộp của trung tâm này. Rỗng nếu không có, của trung tâm khác, hoặc chưa nộp. */
    @Transactional(readOnly = true)
    public Optional<ExamAttemptDetail> examAttempt(UUID centerId, UUID attemptId) {
        record Row(ExamAttempt attempt, String result, String answers) {
        }
        return jdbc.sql(EXAM_SELECT.replace("FROM exam_attempts", ", result::text AS result_json, answers::text AS answers_json FROM exam_attempts")
                        + " WHERE center_id = :center AND id = :id AND status = 'SUBMITTED'")
                .param("center", centerId).param("id", attemptId)
                .query((rs, i) -> new Row(examAttempt(rs), rs.getString("result_json"), rs.getString("answers_json")))
                .optional()
                .map(row -> {
                    JsonNode result = read(row.result());
                    JsonNode answers = read(row.answers());
                    Map<UUID, String> writing = new HashMap<>();
                    for (JsonNode activity : result.path("activities")) {
                        if ("WRITING".equals(activity.path("type").asText()) && activity.path("answered").asBoolean()) {
                            String id = activity.path("id").asText();
                            writing.put(UUID.fromString(id), answers.path(id).path("text").asText(""));
                        }
                    }
                    return new ExamAttemptDetail(row.attempt(), result, writing);
                });
    }

    private static final String EXAM_SELECT = """
            SELECT id, student_id, course_id, lesson_id, status, started_at, submitted_at, auto_submitted, points_earned, points_possible,
                   result->'sections' AS sections FROM exam_attempts""";

    private ExamAttempt examAttempt(java.sql.ResultSet rs) throws java.sql.SQLException {
        OffsetDateTime submitted = rs.getObject("submitted_at", OffsetDateTime.class);
        String sections = rs.getString("sections");
        return new ExamAttempt(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class),
                rs.getObject("lesson_id", UUID.class), rs.getString("status"), rs.getObject("started_at", OffsetDateTime.class).toInstant(),
                submitted == null ? null : submitted.toInstant(), rs.getBoolean("auto_submitted"), (Integer) rs.getObject("points_earned"),
                (Integer) rs.getObject("points_possible"), sections == null ? null : read(sections));
    }

    /** Số liệu theo ngày trong [from, to] (ngày theo múi giờ trung tâm), tăng dần; ngày không học không có dòng. Một câu SELECT. */
    @Transactional(readOnly = true)
    public List<DayStat> dailyStats(UUID studentId, UUID centerId, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT day, sum(activities_done) AS activities, sum(active_ms) AS ms, sum(xp) AS xp
                          FROM study_days
                         WHERE student_id = :student AND center_id = :center AND day BETWEEN :from AND :to
                         GROUP BY day ORDER BY day""")
                .param("student", studentId).param("center", centerId).param("from", from).param("to", to)
                .query((rs, i) -> new DayStat(rs.getObject("day", LocalDate.class), rs.getInt("activities"), (int) Math.round(rs.getLong("ms") / 1000.0), rs.getInt("xp")))
                .list();
    }

    /** Độ đúng theo bài học của một khoá, một câu SELECT. Bài học chưa làm gì không có dòng. */
    @Transactional(readOnly = true)
    public List<LessonAccuracy> lessonAccuracy(UUID studentId, UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT lesson_id, sum(scored_done) AS scored, sum(first_correct) AS correct, sum(first_points) AS points, sum(max_points) AS possible
                          FROM study_days
                         WHERE student_id = :student AND center_id = :center AND course_id = :course
                         GROUP BY lesson_id HAVING sum(activities_done) > 0 ORDER BY lesson_id""")
                .param("student", studentId).param("center", centerId).param("course", courseId)
                .query((rs, i) -> new LessonAccuracy(rs.getObject("lesson_id", UUID.class), rs.getInt("scored"), rs.getInt("correct"), rs.getInt("points"), rs.getInt("possible")))
                .list();
    }

    /** Như {@link #lessonAccuracy} cho NHIỀU khoá trong MỘT câu SELECT, gộp theo khoá. Số câu SQL không tăng theo số khoá. */
    @Transactional(readOnly = true)
    public Map<UUID, List<LessonAccuracy>> lessonAccuracyByCourse(UUID studentId, UUID centerId, Collection<UUID> courseIds) {
        Map<UUID, List<LessonAccuracy>> byCourse = new HashMap<>();
        if (courseIds.isEmpty()) {
            return byCourse;
        }
        jdbc.sql("""
                        SELECT course_id, lesson_id, sum(scored_done) AS scored, sum(first_correct) AS correct, sum(first_points) AS points, sum(max_points) AS possible
                          FROM study_days
                         WHERE student_id = :student AND center_id = :center AND course_id IN (:courses)
                         GROUP BY course_id, lesson_id HAVING sum(activities_done) > 0 ORDER BY course_id, lesson_id""")
                .param("student", studentId).param("center", centerId).param("courses", courseIds)
                .query((rs, i) -> Map.entry(rs.getObject("course_id", UUID.class), new LessonAccuracy(rs.getObject("lesson_id", UUID.class), rs.getInt("scored"), rs.getInt("correct"),
                        rs.getInt("points"), rs.getInt("possible"))))
                .list()
                .forEach(entry -> byCourse.computeIfAbsent(entry.getKey(), k -> new ArrayList<>()).add(entry.getValue()));
        return byCourse;
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Dữ liệu lần thi không phải JSON", e);
        }
    }
}
