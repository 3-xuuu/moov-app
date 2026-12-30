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
                        String system, String variant, int sections, String state, Best best, List<String> writingTasks, boolean learned) {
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

    private record Listed(PublishedCourses.Outline outline, PublishedCourses.LessonOutline lesson, int activities, int done, boolean learned) {
    }

    private final JdbcClient jdbc;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final StudentLanguages languages;
    private final ObjectMapper json;

    private final Quests quests;

    PracticeService(Quests quests, JdbcClient jdbc, StudentEnrollments enrollments, PublishedCourses published, StudentLanguages languages, ObjectMapper json) {
        this.quests = quests;
        this.json = json;
        this.languages = languages;
        this.jdbc = jdbc;
        this.enrollments = enrollments;
        this.published = published;
    }

    /** @param picture khối CONTENT chỉ có một ảnh đứng ngay trước câu (đó là hình của câu, cùng luật với {@code ?only=} ở web); null nếu không có */
    record ReviewEntry(UUID courseId, UUID lessonId, String language, LearningService.ActivityView activity, JsonNode picture) {}

    /** Hỏi ở mỗi lần mở bảng nhiệm vụ nên rẻ trước: nhiệm vụ tắt hay hôm nay đã chọn bộ thì không phải quét lại khoá. */
    boolean prepareDaily(UUID studentId, UUID centerId) {
        if (dailyTarget() == 0) {
            return false;
        }
        boolean chosen = jdbc.sql("SELECT EXISTS (SELECT 1 FROM daily_challenges WHERE student_id = :student AND center_id = :center AND day = :day)")
                .param("student", studentId).param("center", centerId).param("day", quests.today(centerId)).query(Boolean.class).single();
        return chosen || !candidates(studentId, centerId, true).isEmpty();
    }

    private int dailyTarget() {
        return jdbc.sql("SELECT target FROM daily_quests WHERE kind = 'DAILY_CHALLENGE' AND enabled").query(Integer.class).optional().orElse(0);
    }

    private List<Candidate> candidates(UUID studentId, UUID centerId, boolean daily) {
        var active = enrollments.list(studentId, centerId).stream().filter(e -> e.activeAt(Instant.now())).toList();
        var outlines = languages.outlines(centerId, studentId, active.stream().map(StudentEnrollments.Entitlement::courseId).toList(), LearningService.chosenLanguages(active));
        Map<UUID, UUID> lessons = new HashMap<>();
        Map<UUID, Candidate> eligible = new HashMap<>();
        for (var outline : outlines.values()) {
            for (var module : outline.modules()) {
                for (var lesson : module.lessons()) {
                    if (!"EXAM".equals(lesson.kind())) {
                        lessons.put(lesson.id(), outline.courseId());
                        for (var activity : lesson.activities()) {
                            if (reviewable(activity.type())) eligible.put(activity.id(), new Candidate(outline.courseId(), lesson.id(), activity.id()));
                        }
                    }
                }
            }
        }
        Map<UUID, Candidate> pool = new java.util.LinkedHashMap<>();
        var rows = jdbc.sql("""
                SELECT course_id, lesson_id, activity_id FROM activity_progress
                WHERE student_id = :student AND center_id = :center AND best_fraction < 1
                ORDER BY updated_at, activity_id
                """).param("student", studentId).param("center", centerId)
                .query((rs, i) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class))).list();
        for (var row : rows) {
            if (eligible.containsKey(row.activity()) && row.course().equals(lessons.get(row.lesson()))) pool.put(row.activity(), row);
        }
        if (daily) {
            Map<String, Integer> usage = new HashMap<>();
            Map<UUID, Instant> attempted = new HashMap<>();
            jdbc.sql("SELECT activity_id, updated_at FROM activity_progress WHERE student_id = :student AND center_id = :center")
                    .param("student", studentId).param("center", centerId)
                    .query((rs, i) -> attempted.put(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant())).list();
            var mistakes = new java.util.LinkedHashMap<>(pool);
            pool.clear();
            for (var mistake : mistakes.values()) {
                if (pool.size() == 3) break;
                pool.put(mistake.activity(), mistake);
            }
            Map<String, List<Candidate>> groups = new HashMap<>();
            List<Candidate> others = new ArrayList<>();
            for (var outline : outlines.values()) {
                for (var module : outline.modules()) {
                    for (var lesson : module.lessons()) {
                        if (!lessons.containsKey(lesson.id()) || lesson.activities().stream().noneMatch(a -> attempted.containsKey(a.id()))) continue;
                        for (var a : lesson.activities()) {
                            if (a.skill() != null && attempted.containsKey(a.id())) usage.merge(a.skill(), 1, Integer::sum);
                            if (!reviewable(a.type())) continue;
                            var candidate = new Candidate(outline.courseId(), lesson.id(), a.id());
                            if (mistakes.containsKey(a.id())) continue;
                            (a.skill() == null ? others : groups.computeIfAbsent(a.skill(), key -> new ArrayList<>())).add(candidate);
                        }
                    }
                }
            }
            // Chưa làm bao giờ đứng trước, rồi tới bài lâu chưa làm: không thì ngày nào cũng ra đúng mấy bài đầu khoá.
            var freshest = java.util.Comparator.<Candidate, Instant>comparing(c -> attempted.getOrDefault(c.activity(), Instant.EPOCH));
            var candidates = pool;
            groups.keySet().stream().sorted(java.util.Comparator.<String>comparingInt(skill -> usage.getOrDefault(skill, 0))
                    .thenComparing(java.util.Comparator.naturalOrder())).flatMap(skill -> groups.get(skill).stream().sorted(freshest))
                    .forEach(a -> candidates.putIfAbsent(a.activity(), a));
            // Bài không thuộc kỹ năng nào (trắc nghiệm, điền chỗ trống...) bù sau cùng, để trung tâm dạy lập trình hay toán vẫn có thử thách.
            others.stream().sorted(freshest).forEach(a -> candidates.putIfAbsent(a.activity(), a));
            int target = dailyTarget();
            boolean available = target > 0 && pool.size() >= target;
            var ids = pool.keySet().stream().limit(target).map(UUID::toString).collect(java.util.stream.Collectors.joining(","));
            var day = quests.today(centerId);
            jdbc.sql("""
                    INSERT INTO daily_challenges(student_id, center_id, day, activity_ids)
                    SELECT :student, :center, :day, string_to_array(:ids, ',')::uuid[] WHERE :available
                    ON CONFLICT DO NOTHING
                    """).param("student", studentId).param("center", centerId).param("day", day).param("ids", ids).param("available", available).update();
            var saved = jdbc.sql("""
                    SELECT unnest(activity_ids) FROM daily_challenges
                    WHERE student_id = :student AND center_id = :center AND day = :day
                    """).param("student", studentId).param("center", centerId).param("day", day).query(UUID.class).list();
            if (target == 0 || (!available && saved.isEmpty())) return List.of();
            var selected = new java.util.LinkedHashMap<UUID, Candidate>();
            for (var id : saved) {
                if (eligible.containsKey(id)) selected.put(id, eligible.get(id));
            }
            if (selected.size() < target) {
                for (var candidate : pool.values()) {
                    selected.putIfAbsent(candidate.activity(), candidate);
                    if (selected.size() >= target) break;
                }
                if (selected.size() < target) return List.of();
                var replacement = selected.keySet().stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(","));
                jdbc.sql("""
                        UPDATE daily_challenges SET activity_ids = string_to_array(:ids, ',')::uuid[]
                        WHERE student_id = :student AND center_id = :center AND day = :day
                        """).param("student", studentId).param("center", centerId).param("day", day).param("ids", replacement).update();
            }
            pool = selected;
        }
        return daily ? List.copyOf(pool.values()) : pool.values().stream().limit(10).toList();
    }

    List<ReviewEntry> session(UUID studentId, UUID centerId, boolean daily) {
        var selected = candidates(studentId, centerId, daily);
        if (daily) {
            Set<UUID> submitted = new HashSet<>(jdbc.sql("""
                    SELECT unnest(done_ids) FROM daily_challenges
                    WHERE student_id = :student AND center_id = :center AND day = :day
                    """).param("student", studentId).param("center", centerId).param("day", quests.today(centerId)).query(UUID.class).list());
            selected = selected.stream().filter(row -> !submitted.contains(row.activity())).toList();
        }
        Map<UUID, UUID> courses = new HashMap<>();
        Map<UUID, UUID> lessons = new HashMap<>();
        for (var row : selected) {
            courses.put(row.lesson(), row.course());
            lessons.put(row.activity(), row.lesson());
        }
        var active = enrollments.list(studentId, centerId).stream().filter(e -> e.activeAt(Instant.now())).toList();
        var base = published.outlines(centerId, active.stream().map(StudentEnrollments.Entitlement::courseId).toList());
        var langs = languages.forCourses(studentId, LearningService.chosenLanguages(active), base);
        courses.values().retainAll(base.keySet());
        Map<UUID, UUID> before = contentBefore(base, lessons.keySet());
        before.values().forEach(picture -> base.values().forEach(outline -> outline.modules().forEach(module -> module.lessons().forEach(lesson -> {
            if (lesson.activities().stream().anyMatch(a -> a.id().equals(picture))) lessons.put(picture, lesson.id());
        }))));
        var delivered = published.deliverPractice(centerId, courses, lessons, langs);
        List<ReviewEntry> entries = new ArrayList<>();
        for (var row : selected) {
            var activity = delivered.get(row.activity());
            if (activity == null || !reviewable(activity.type())) continue;
            var lang = langs.get(row.course());
            var available = base.get(row.course()).languages();
            if (lang == null && !available.isEmpty()) lang = available.get(0);
            var view = new LearningService.ActivityView(activity.id(), activity.type(), activity.title(), activity.points(),
                    activity.content(), false, activity.hintAvailable(), com.moovpark.moovapp.content.PracticeSkills.of(activity.type(), activity.content()));
            entries.add(new ReviewEntry(row.course(), row.lesson(), lang, view, picture(delivered.get(before.get(row.activity())))));
        }
        return entries;
    }

    private record Candidate(UUID course, UUID lesson, UUID activity) {}

    /** Câu được chọn → bài CONTENT đứng ngay trước nó trong bài học. */
    private static Map<UUID, UUID> contentBefore(Map<UUID, PublishedCourses.Outline> outlines, Set<UUID> selected) {
        Map<UUID, UUID> before = new HashMap<>();
        for (var outline : outlines.values()) {
            for (var module : outline.modules()) {
                for (var lesson : module.lessons()) {
                    var activities = lesson.activities();
                    for (int i = 1; i < activities.size(); i++) {
                        if (selected.contains(activities.get(i).id()) && "CONTENT".equals(activities.get(i - 1).type())) {
                            before.put(activities.get(i).id(), activities.get(i - 1).id());
                        }
                    }
                }
            }
        }
        return before;
    }

    private static JsonNode picture(PublishedCourses.DeliveredActivity content) {
        if (content == null) return null;
        JsonNode blocks = content.content().path("blocks");
        return blocks.size() == 1 && "IMAGE".equals(blocks.get(0).path("type").asText()) ? blocks.get(0) : null;
    }

    private static boolean reviewable(String type) {
        return Set.of("MCQ", "FILL_BLANK", "MATCH", "ORDER", "NUMERIC", "DIALOGUE", "PASSAGE", "LISTENING").contains(type);
    }

    record DailyStatus(int done, int target) {}

    record PracticeResume(UUID courseId, UUID lessonId, String lessonTitle, String skill) {}

    record PracticeSummary(Map<String, Integer> counts, PracticeResume resume, int mistakes, DailyStatus daily) {}

    PracticeSummary summary(UUID studentId, UUID centerId) {
        var active = enrollments.list(studentId, centerId).stream().filter(e -> e.activeAt(Instant.now())).toList();
        var outlines = languages.outlines(centerId, studentId, active.stream().map(StudentEnrollments.Entitlement::courseId).toList(), LearningService.chosenLanguages(active));
        Map<UUID, Double> fractions = new HashMap<>();
        jdbc.sql("SELECT activity_id, best_fraction FROM activity_progress WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> fractions.put(rs.getObject("activity_id", UUID.class), rs.getDouble("best_fraction"))).list();
        Map<String, Integer> counts = new HashMap<>();
        int mistakes = 0;
        PracticeResume resume = null;
        for (var outline : outlines.values()) {
            for (var module : outline.modules()) {
                for (var lesson : module.lessons()) {
                    Set<String> skills = new HashSet<>();
                    Set<String> started = new HashSet<>();
                    Set<String> remaining = new HashSet<>();
                    for (var activity : lesson.activities()) {
                        if (activity.skill() != null && !"EXAM".equals(lesson.kind())) {
                            (fractions.containsKey(activity.id()) ? started : remaining).add(activity.skill());
                        }
                        if (activity.skill() != null && skills.add(activity.skill())) {
                            counts.merge(activity.skill(), 1, Integer::sum);
                        }
                        if (!"EXAM".equals(lesson.kind()) && fractions.getOrDefault(activity.id(), 1.0) < 1
                                && reviewable(activity.type())) {
                            mistakes++;
                        }
                    }
                    started.retainAll(remaining);
                    if (resume == null && !started.isEmpty()) {
                        resume = new PracticeResume(outline.courseId(), lesson.id(), lesson.title(), started.iterator().next());
                    }
                }
            }
        }
        boolean available = prepareDaily(studentId, centerId);
        var daily = jdbc.sql("""
                SELECT cardinality(done_ids), cardinality(activity_ids) FROM daily_challenges
                WHERE student_id = :student AND center_id = :center AND day = :day
                """).param("student", studentId).param("center", centerId).param("day", quests.today(centerId))
                .query((rs, i) -> new DailyStatus(rs.getInt(1), rs.getInt(2))).optional().orElse(null);
        return new PracticeSummary(counts, resume, mistakes, available ? daily : null);
    }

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
                    List<PublishedCourses.ActivityOutline> matching = lesson.activities().stream().filter(activity -> type.equals(activity.skill())).toList();
                    if (matching.isEmpty()) {
                        continue;
                    }
                    int doneCount = (int) matching.stream().filter(activity -> done.contains(activity.id())).count();
                    listed.add(new Listed(outline, lesson, matching.size(), doneCount, lesson.activities().stream().anyMatch(a -> done.contains(a.id()))));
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
                    entry.activities(), entry.done(), set == null ? null : set.system(), set == null ? null : set.variant(), lesson.sections(), progress.state(), progress.best(), lesson.writingTasks(), entry.learned()));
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

        var skills = published.examSkills(configs.keySet());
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
            Best score = score(type, skills.getOrDefault(attempt.versionId(), Map.of()), config, attempt.result(), graded, maxes.getOrDefault(attempt.versionId(), Map.of()));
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
    private Best score(String type, Map<UUID, String> skills, PublishedCourses.ExamConfig config, JsonNode result, Map<UUID, Double> grades, Map<UUID, Integer> maxes) {
        Set<String> relevant = new HashSet<>();
        double written = 0;
        int writings = 0;
        for (JsonNode activity : result.path("activities")) {
            String skill = skills.getOrDefault(UUID.fromString(activity.path("id").asText()), activity.path("type").asText());
            if (!type.equals(skill)) {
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
