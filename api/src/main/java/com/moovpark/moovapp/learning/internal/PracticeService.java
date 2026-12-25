package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PracticeSet;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.WritingRubrics;
import com.moovpark.moovapp.learning.StudentLanguages;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Màn Luyện nói và Luyện viết (C6): các bài có loại bài tập đó trong BẢN XUẤT BẢN mới nhất của các khoá CÒN HẠN của học sinh ở một trung tâm. Lấy từ {@link PublishedCourses#outlines}
 * (cache), nên số câu SQL cố định: một câu quyền học, một câu (hoặc cache) các dàn bài, một câu bài đã làm, và khi có đề thi thêm tối đa bốn câu (lần thi, điểm giáo viên chấm, cấu hình đề của
 * các bản đã thi, điểm tối đa của đề TOEIC Viết). Không câu nào phụ thuộc số khoá, số đề hay số lần thi.
 *
 * <p>SPEAKING và WRITING nằm trong bài học thường hoặc trong đề thi. Chỉ liệt kê và dẫn vào bài/đề: làm bài, chấm và
 * lưu điểm vẫn do các endpoint hiện có (bài học, đề thi), không thêm đường chấm mới.</p>
 */
@Service
class PracticeService {

    static final String SPEAKING = "SPEAKING";
    static final String WRITING = "WRITING";

    private static final String NEW = "NEW";
    private static final String DOING = "DOING";
    private static final String WAITING = "WAITING";
    private static final String DONE = "DONE";

    /** @param kind {@code BAND} (IELTS), {@code PERCENT} (đề không có thang) hay {@code RAW} (điểm thang khác) */
    record Best(String kind, double value, double max) {
    }

    /**
     * @param activities số bài tập loại đó trong bài; @param activitiesDone số bài em đã làm trong số đó
     * @param lessonKind {@code STANDARD} hay {@code EXAM}; @param timeLimitMinutes giờ làm bài nếu là đề
     * @param system hệ thi, null là không rõ (web xếp vào "Bài trong khoá học"); @param state {@code NEW}, {@code DOING}, {@code WAITING}, {@code DONE}
     * @param best lần thi đã đủ điểm cao nhất; null với bài học thường hay chưa lần nào đủ điểm
     * @param writingTasks {@code taskType} các bài viết theo thứ tự soạn, để thẻ ghi "Task 1, Task 2"
     */
    record PracticeItem(UUID courseId, String courseTitle, String world, UUID lessonId, String lessonTitle, String lessonKind, Integer timeLimitMinutes, int activities, int activitiesDone,
                        String system, String variant, int sections, String state, Best best, List<String> writingTasks) {
    }

    record SystemCount(String system, int count) {
    }

    /** @param systems các hệ có ít nhất một đề trong {@code items}, theo thứ tự {@link PracticeSet#SYSTEMS} */
    record Practice(String type, List<PracticeItem> items, List<SystemCount> systems) {
    }

    private record Attempt(UUID id, UUID lessonId, UUID courseId, UUID versionId, boolean submitted, JsonNode result) {
    }

    private record ExamProgress(String state, Best best) {
    }

    private record Listed(PublishedCourses.Outline outline, PublishedCourses.LessonOutline lesson, int activities, int done) {
    }

    private final JdbcClient jdbc;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final StudentLanguages languages;
    private final ObjectMapper json;

    PracticeService(JdbcClient jdbc, StudentEnrollments enrollments, PublishedCourses published, StudentLanguages languages, ObjectMapper json) {
        this.json = json;
        this.languages = languages;
        this.jdbc = jdbc;
        this.enrollments = enrollments;
        this.published = published;
    }

    /** Luyện nói gồm cả đọc to ({@code SPEAKING}) và nói tự do ({@code TALK}). */
    private static boolean matches(String type, String activityType) {
        return type.equals(activityType) || SPEAKING.equals(type) && "TALK".equals(activityType);
    }

    /** @param type {@link #SPEAKING} hoặc {@link #WRITING} (controller đã kiểm) */
    // Cố ý KHÔNG @Transactional (như HomeService): `PublishedCourses.outlines` có thể phải phân tích một bản xuất bản lớn lúc cache nguội, không giữ kết nối DB suốt thời gian đó. Các lần đọc độc lập.
    Practice list(UUID studentId, UUID centerId, String type) {
        Instant now = Instant.now();
        List<StudentEnrollments.Entitlement> active = enrollments.list(studentId, centerId).stream().filter(entitlement -> entitlement.activeAt(now)).toList();
        Map<UUID, PublishedCourses.Outline> outlines = languages.outlines(centerId, studentId, active.stream().map(StudentEnrollments.Entitlement::courseId).toList(), LearningService.chosenLanguages(active));
        Set<UUID> done = new HashSet<>(jdbc.sql("SELECT activity_id FROM activity_progress WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(UUID.class).list());

        List<Listed> listed = new ArrayList<>();
        // Theo thứ tự quyền học (hạn xa nhất trước), rồi thứ tự chương và bài trong khoá.
        for (StudentEnrollments.Entitlement entitlement : active) {
            PublishedCourses.Outline outline = outlines.get(entitlement.courseId());
            if (outline == null) {
                continue;
            }
            for (PublishedCourses.ModuleOutline module : outline.modules()) {
                for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                    List<PublishedCourses.ActivityOutline> matching = lesson.activities().stream().filter(activity -> matches(type, activity.type())).toList();
                    if (matching.isEmpty()) {
                        continue;
                    }
                    int doneCount = (int) matching.stream().filter(activity -> done.contains(activity.id())).count();
                    listed.add(new Listed(outline, lesson, matching.size(), doneCount));
                }
            }
        }
        Map<UUID, ExamProgress> exams = examProgress(studentId, centerId, type,
                listed.stream().filter(l -> "EXAM".equals(l.lesson().kind())).map(l -> l.lesson().id()).distinct().toList());

        List<PracticeItem> items = new ArrayList<>();
        for (Listed entry : listed) {
            PublishedCourses.LessonOutline lesson = entry.lesson();
            ExamProgress progress = "EXAM".equals(lesson.kind())
                    ? exams.getOrDefault(lesson.id(), new ExamProgress(NEW, null))
                    : new ExamProgress(entry.done() == 0 ? NEW : entry.done() < entry.activities() ? DOING : DONE, null);
            PracticeSet set = lesson.practiceSet();
            items.add(new PracticeItem(entry.outline().courseId(), entry.outline().title(), entry.outline().world(), lesson.id(), lesson.title(), lesson.kind(), lesson.timeLimitMinutes(),
                    entry.activities(), entry.done(), set == null ? null : set.system(), set == null ? null : set.variant(), lesson.sections(), progress.state(), progress.best(), lesson.writingTasks()));
        }
        List<SystemCount> systems = PracticeSet.SYSTEMS.stream()
                .map(system -> new SystemCount(system, (int) items.stream().filter(item -> system.equals(item.system())).count()))
                .filter(count -> count.count() > 0).toList();
        return new Practice(type, items, systems);
    }

    /** Trạng thái theo lần thi gần nhất và điểm cao nhất của các đề; đề chưa thi lần nào vắng trong kết quả. */
    private Map<UUID, ExamProgress> examProgress(UUID studentId, UUID centerId, String type, List<UUID> lessonIds) {
        Map<UUID, ExamProgress> out = new HashMap<>();
        if (lessonIds.isEmpty()) {
            return out;
        }
        List<Attempt> attempts = jdbc.sql("""
                        SELECT id, lesson_id, course_id, version_id, status, result::text AS result FROM exam_attempts
                         WHERE student_id = :student AND center_id = :center AND lesson_id IN (:lessons) ORDER BY started_at DESC""")
                .param("student", studentId).param("center", centerId).param("lessons", lessonIds)
                .query((rs, i) -> new Attempt(rs.getObject("id", UUID.class), rs.getObject("lesson_id", UUID.class), rs.getObject("course_id", UUID.class),
                        rs.getObject("version_id", UUID.class), "SUBMITTED".equals(rs.getString("status")), read(rs.getString("result")))).list();
        List<Attempt> submitted = attempts.stream().filter(a -> a.submitted() && a.result() != null).toList();
        Map<UUID, Map<UUID, Double>> grades = grades(submitted.stream().map(Attempt::id).toList());
        Map<PublishedCourses.ExamRef, PublishedCourses.ExamConfig> configs = published.examConfigs(submitted.stream().map(a -> new PublishedCourses.ExamRef(a.versionId(), a.lessonId())).toList());

        Map<UUID, Map<UUID, Integer>> maxes = rawMaxes(configs);

        Map<UUID, String> states = new HashMap<>();
        Map<UUID, Best> best = new HashMap<>();
        for (Attempt attempt : attempts) {
            Map<UUID, Double> graded = grades.getOrDefault(attempt.id(), Map.of());
            boolean pending = attempt.submitted() && pendingWriting(attempt.result(), graded);
            // Mới nhất đứng trước: dòng đầu của mỗi đề quyết định trạng thái.
            states.putIfAbsent(attempt.lessonId(), !attempt.submitted() ? DOING : pending ? WAITING : DONE);
            if (!attempt.submitted() || attempt.result() == null || pending) {
                continue;
            }
            PublishedCourses.ExamConfig config = configs.getOrDefault(new PublishedCourses.ExamRef(attempt.versionId(), attempt.lessonId()), PublishedCourses.ExamConfig.NONE);
            Best score = score(type, config, attempt.result(), graded, maxes.getOrDefault(attempt.versionId(), Map.of()));
            if (score != null) {
                // So theo tỉ lệ: bản đề cũ và mới có thể khác điểm tối đa.
                best.merge(attempt.lessonId(), score, (a, b) -> b.value() / b.max() > a.value() / a.max() ? b : a);
            }
        }
        states.forEach((lesson, state) -> out.put(lesson, new ExamProgress(state, best.get(lesson))));
        return out;
    }

    /** Điểm tối đa từng bài viết theo bản đề, chỉ cho các bản có đề TOEIC Viết điểm thô (thang khác không cần): thêm tối đa một câu SELECT. */
    private Map<UUID, Map<UUID, Integer>> rawMaxes(Map<PublishedCourses.ExamRef, PublishedCourses.ExamConfig> configs) {
        Set<UUID> versions = new HashSet<>();
        configs.forEach((ref, config) -> {
            if ("TOEIC_RAW".equals(config.scoreScale())) {
                versions.add(ref.versionId());
            }
        });
        Map<UUID, Map<UUID, Integer>> out = new HashMap<>();
        for (PublishedCourses.VersionWriting writing : published.writingRubrics(versions)) {
            Integer max = WritingRubrics.maxScore(writing.rubric(), writing.taskType());
            if (max != null) {
                out.computeIfAbsent(writing.versionId(), k -> new HashMap<>()).put(writing.activityId(), max);
            }
        }
        return out;
    }

    private Map<UUID, Map<UUID, Double>> grades(List<UUID> attemptIds) {
        Map<UUID, Map<UUID, Double>> out = new HashMap<>();
        if (attemptIds.isEmpty()) {
            return out;
        }
        jdbc.sql("SELECT attempt_id, activity_id, score FROM exam_writing_grades WHERE attempt_id IN (:attempts)").param("attempts", attemptIds)
                .query((rs, i) -> out.computeIfAbsent(rs.getObject("attempt_id", UUID.class), k -> new HashMap<>()).put(rs.getObject("activity_id", UUID.class), rs.getBigDecimal("score").doubleValue()))
                .list();
        return out;
    }

    /** Còn bài viết đã trả lời mà giáo viên chưa chấm (bài bỏ trống không chờ ai). */
    private static boolean pendingWriting(JsonNode result, Map<UUID, Double> grades) {
        if (result == null) {
            return false;
        }
        for (JsonNode activity : result.path("activities")) {
            if (WRITING.equals(activity.path("type").asText()) && activity.path("answered").asBoolean() && !grades.containsKey(UUID.fromString(activity.path("id").asText()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Điểm của một lần thi đã đủ điểm, cho đúng kỹ năng đang xem. Đề có thang: điểm thang của các phần chứa kỹ năng đó, tính bằng {@link ExamScoring} như màn kết quả. Đề không thang:
     * trung bình điểm giáo viên chấm các bài viết (bỏ trống là 0), không có bài viết thì phần trăm điểm máy chấm.
     */
    private Best score(String type, PublishedCourses.ExamConfig config, JsonNode result, Map<UUID, Double> grades, Map<UUID, Integer> maxes) {
        Set<String> relevant = new HashSet<>();
        double written = 0;
        int writings = 0;
        for (JsonNode activity : result.path("activities")) {
            if (!type.equals(activity.path("type").asText())) {
                continue;
            }
            relevant.add(activity.path("section").asText(null));
            if (WRITING.equals(type)) {
                writings++;
                written += grades.getOrDefault(UUID.fromString(activity.path("id").asText()), 0.0);
            }
        }
        if (relevant.isEmpty()) {
            return null;
        }
        JsonNode scale = ExamScoring.scale(json, config, result, grades, maxes);
        if (scale == null) {
            if (writings > 0) {
                return new Best("PERCENT", twoDecimals(written / writings), 100);
            }
            double possible = result.path("pointsPossible").asDouble();
            return possible > 0 ? new Best("PERCENT", twoDecimals(result.path("pointsEarned").asDouble() * 100 / possible), 100) : null;
        }
        boolean band = "IELTS_BAND".equals(config.scoreScale());
        double sum = 0;
        double max = 0;
        int count = 0;
        for (JsonNode section : scale.path("sections")) {
            if (!relevant.contains(section.path("name").asText(null))) {
                continue;
            }
            if (!section.has("score")) {
                return null;
            }
            sum += section.get("score").asDouble();
            max += section.path("max").asDouble();
            count++;
        }
        if (count == 0) {
            return null;
        }
        if (band) {
            return new Best("BAND", ExamScoring.roundBand(sum / count), 9);
        }
        // Phần quy đổi bằng bảng không ghi điểm tối đa nên không có "tốt nhất trên bao nhiêu".
        return max > 0 ? new Best("RAW", sum, max) : null;
    }

    private static double twoDecimals(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private JsonNode read(String value) {
        if (value == null) {
            return null;
        }
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kết quả đã lưu của lần thi không phải JSON", e);
        }
    }
}
