package com.moovpark.moovapp.family.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.ParentReports;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tổng quan học tập của con cho phụ huynh (plan GĐ2 B16, Figma V4-02, V4-03): thời gian học từng ngày, chuỗi ngày, bài học xong, độ đúng lần đầu so với
 * kỳ trước, khoá và hạn, huy hiệu, "khu vườn", điểm theo kỹ năng (các phần của đề thi), điểm mạnh và cần luyện (theo bài học). Chỉ GHÉP từ API công khai
 * của {@code learning}, {@code code}, {@code content}, {@code center}; không đọc bảng của module khác. Phạm vi là MỘT em ở trung tâm của host.
 *
 * <p>Số câu SQL không tăng theo số ngày hay số dòng; tăng theo số khoá (tối đa {@link #MAX_COURSES}: mỗi khoá thêm một câu cho độ đúng theo bài học và
 * một cho các lần thi).</p>
 */
@Service
class ParentOverviewService {

    /** Số khoá tối đa xét điểm mạnh, yếu và kỹ năng: một em thật chỉ có vài khoá, và mỗi khoá thêm hai câu SQL. */
    static final int MAX_COURSES = 20;
    private static final int INSIGHTS = 3;

    record DayMinutes(LocalDate day, int minutes) {
    }

    record OverviewRange(LocalDate from, LocalDate to, int days) {
    }

    record FirstTryAccuracy(Integer percent, Integer previousPercent, int scored) {
    }

    record ParentCourse(UUID courseId, String title, String world, int lessonsDone, int lessonsTotal, int percent, Instant accessEnd, int daysLeft, boolean expired) {
    }

    record BadgeSummary(int opened, int total, List<String> earned) {
    }

    /** {@code stage} từ 1 (hạt giống) đến 5 (ra quả): một nấc mỗi 20% phần trăm khoá đã học; web chọn hình theo nấc. */
    record Garden(int percent, int stage) {
    }

    record SkillScore(String name, int percent, int exams) {
    }

    record LessonInsight(UUID courseId, UUID lessonId, String lessonTitle, String courseTitle, int scored, int correct, int percent) {
    }

    record ParentOverview(OverviewRange range, List<DayMinutes> minutes, int totalMinutes, int previousMinutes, ParentReports.Streak streak, int lessonsDone,
                          int previousLessonsDone, int lessonsDoneAll, int lessonsTotal, FirstTryAccuracy accuracy, List<ParentCourse> courses,
                          BadgeSummary badges, Garden garden, List<SkillScore> skills, List<LessonInsight> strengths, List<LessonInsight> needsWork) {
    }

    private final CenterLookup centers;
    private final StudentReports reports;
    private final ParentReports parentReports;
    private final StudentEnrollments enrollments;
    private final CourseCatalog catalog;
    private final StudentLanguages languages;
    private final PlatformSettings settings;

    ParentOverviewService(CenterLookup centers, StudentReports reports, ParentReports parentReports, StudentEnrollments enrollments, CourseCatalog catalog,
                          StudentLanguages languages, PlatformSettings settings) {
        this.centers = centers;
        this.reports = reports;
        this.parentReports = parentReports;
        this.enrollments = enrollments;
        this.catalog = catalog;
        this.languages = languages;
        this.settings = settings;
    }

    /**
     * @param days 1 (hôm nay), 7 hoặc 30 ngày gần nhất; kỳ trước là cùng độ dài ngay trước đó
     * @throws ApiException 400 {@code RANGE_INVALID}
     */
    @Transactional(readOnly = true)
    ParentOverview overview(UUID studentId, UUID centerId, int days) {
        if (days != 1 && days != 7 && days != 30) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RANGE_INVALID", "Khoảng thời gian phải là 1, 7 hoặc 30 ngày.");
        }
        ZoneId zone = centers.learningSettings(centerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone();
        LocalDate today = LocalDate.now(zone);
        LocalDate from = today.minusDays(days - 1L);
        LocalDate previousFrom = from.minusDays(days);

        // Thời gian học: một câu cho cả hai kỳ.
        Map<LocalDate, Integer> seconds = new HashMap<>();
        for (StudentReports.DayStat stat : reports.dailyStats(studentId, centerId, previousFrom, today)) {
            seconds.put(stat.day(), stat.seconds());
        }
        List<DayMinutes> minutes = new ArrayList<>();
        int total = 0;
        for (LocalDate day = from; !day.isAfter(today); day = day.plusDays(1)) {
            int s = seconds.getOrDefault(day, 0);
            total += s;
            minutes.add(new DayMinutes(day, minutesOf(s)));
        }
        int previous = 0;
        for (LocalDate day = previousFrom; day.isBefore(from); day = day.plusDays(1)) {
            previous += seconds.getOrDefault(day, 0);
        }

        // Khoá, tiến độ và hạn.
        Instant now = Instant.now();
        List<StudentEnrollments.Entitlement> entitlements = enrollments.list(studentId, centerId);
        List<UUID> courseIds = entitlements.stream().map(StudentEnrollments.Entitlement::courseId).toList();
        Map<UUID, CourseCatalog.Summary> summaries = catalog.summaries(courseIds);
        // Tên khoá và tên bài theo ngôn ngữ em đang học, cho khớp trang chủ.
        Map<UUID, String> titles = enrollments.courseTitles(studentId, centerId, courseIds);
        Map<UUID, ParentReports.CourseCompletion> completion = parentReports.completion(studentId, centerId, courseIds);
        List<ParentCourse> courses = new ArrayList<>();
        int lessonsDoneAll = 0;
        int lessonsTotal = 0;
        int activitiesDone = 0;
        int activitiesTotal = 0;
        int lessonsDone = 0;
        int previousLessonsDone = 0;
        Instant rangeStart = from.atStartOfDay(zone).toInstant();
        Instant previousStart = previousFrom.atStartOfDay(zone).toInstant();
        for (StudentEnrollments.Entitlement e : entitlements) {
            ParentReports.CourseCompletion c = completion.get(e.courseId());
            CourseCatalog.Summary summary = summaries.get(e.courseId());
            if (c == null || summary == null) {
                continue; // khoá chưa xuất bản hay đã gỡ
            }
            lessonsDoneAll += c.lessonsDone();
            lessonsTotal += c.lessonsTotal();
            activitiesDone += c.activitiesDone();
            activitiesTotal += c.activitiesTotal();
            for (ParentReports.LessonDone done : c.doneLessons()) {
                if (!done.completedAt().isBefore(rangeStart)) {
                    lessonsDone++;
                } else if (!done.completedAt().isBefore(previousStart)) {
                    previousLessonsDone++;
                }
            }
            boolean expired = !e.activeAt(now);
            long daysLeft = expired ? 0 : Math.max(1, Duration.between(now, e.accessEnd()).plusHours(23).toDays());
            courses.add(new ParentCourse(e.courseId(), titles.getOrDefault(e.courseId(), summary.title()), summary.world(), c.lessonsDone(), c.lessonsTotal(), c.percent(), e.accessEnd(), (int) daysLeft, expired));
        }

        ParentReports.Accuracy current = parentReports.accuracy(studentId, centerId, from, today);
        ParentReports.Accuracy before = parentReports.accuracy(studentId, centerId, previousFrom, from.minusDays(1));
        FirstTryAccuracy accuracy = new FirstTryAccuracy(percent(current.correct(), current.scored()), percent(before.correct(), before.scored()), current.scored());

        List<String> earned = parentReports.badges(studentId, centerId).stream().map(ParentReports.BadgeEarned::badge).distinct().toList();
        BadgeSummary badges = new BadgeSummary(earned.size(), parentReports.badgeKinds(), earned);
        int gardenPercent = activitiesTotal == 0 ? 0 : (int) Math.round(100.0 * activitiesDone / activitiesTotal);
        Garden garden = new Garden(gardenPercent, Math.min(5, gardenPercent / 20 + 1));

        List<ParentCourse> detailed = courses.stream().limit(MAX_COURSES).toList();
        List<SkillScore> skills = skills(studentId, centerId, detailed);
        List<LessonInsight> insights = insights(studentId, centerId, detailed);
        // Từ chừng này % đúng lần đầu là "điểm mạnh", dưới là "cần luyện".
        int strongPercent = settings.getInt("parent.strong_percent");
        List<LessonInsight> strengths = insights.stream().filter(i -> i.percent() >= strongPercent)
                .sorted(Comparator.comparingInt(LessonInsight::percent).reversed().thenComparing(Comparator.comparingInt(LessonInsight::scored).reversed()))
                .limit(INSIGHTS).toList();
        List<LessonInsight> needsWork = insights.stream().filter(i -> i.percent() < strongPercent)
                .sorted(Comparator.comparingInt(LessonInsight::percent).thenComparing(Comparator.comparingInt(LessonInsight::scored).reversed()))
                .limit(INSIGHTS).toList();

        return new ParentOverview(new OverviewRange(from, today, days), minutes, minutesOf(total), minutesOf(previous), parentReports.streak(studentId, centerId, today),
                lessonsDone, previousLessonsDone, lessonsDoneAll, lessonsTotal, accuracy, courses, badges, garden, skills, strengths, needsWork);
    }

    /** Điểm theo kỹ năng: gộp các phần (cùng tên) của lần thi ĐẦU đã nộp của mỗi đề, qua các khoá. Phần không tên hay không có điểm bị bỏ. */
    private List<SkillScore> skills(UUID studentId, UUID centerId, Collection<ParentCourse> courses) {
        Map<String, int[]> bySection = new LinkedHashMap<>();
        // Một câu SELECT cho mọi khoá (không phải một câu mỗi khoá): số câu SQL không tăng theo số khoá.
        Map<UUID, List<StudentReports.ExamAttempt>> exams = reports.examAttemptsByCourse(centerId, studentId, courses.stream().map(ParentCourse::courseId).toList());
        for (ParentCourse course : courses) {
            Map<UUID, StudentReports.ExamAttempt> firstPerLesson = new HashMap<>();
            for (StudentReports.ExamAttempt attempt : exams.getOrDefault(course.courseId(), List.of())) {
                if (!"SUBMITTED".equals(attempt.status()) || attempt.sections() == null || !attempt.sections().isArray()) {
                    continue;
                }
                StudentReports.ExamAttempt known = firstPerLesson.get(attempt.lessonId());
                if (known == null || attempt.startedAt().isBefore(known.startedAt())) {
                    firstPerLesson.put(attempt.lessonId(), attempt);
                }
            }
            for (StudentReports.ExamAttempt attempt : firstPerLesson.values()) {
                for (JsonNode section : attempt.sections()) {
                    String name = section.path("name").asText("").strip();
                    int possible = section.path("pointsPossible").asInt(0);
                    if (name.isEmpty() || possible <= 0) {
                        continue;
                    }
                    int[] sums = bySection.computeIfAbsent(name, k -> new int[3]);
                    sums[0] += section.path("pointsEarned").asInt(0);
                    sums[1] += possible;
                    sums[2]++;
                }
            }
        }
        List<SkillScore> out = new ArrayList<>();
        bySection.forEach((name, s) -> out.add(new SkillScore(name, (int) Math.round(100.0 * s[0] / s[1]), s[2])));
        return out;
    }

    private List<LessonInsight> insights(UUID studentId, UUID centerId, Collection<ParentCourse> courses) {
        Map<UUID, PublishedCourses.Outline> outlines = languages.outlines(centerId, studentId, courses.stream().map(ParentCourse::courseId).toList());
        Map<UUID, List<StudentReports.LessonAccuracy>> accuracies = reports.lessonAccuracyByCourse(studentId, centerId, courses.stream().map(ParentCourse::courseId).toList());
        // Bài học cần ít nhất chừng này bài có điểm mới đưa vào điểm mạnh, yếu (ít hơn thì chưa đủ để nói).
        int minScored = settings.getInt("parent.insight_min_scored");
        List<LessonInsight> out = new ArrayList<>();
        for (ParentCourse course : courses) {
            PublishedCourses.Outline outline = outlines.get(course.courseId());
            if (outline == null) {
                continue;
            }
            Map<UUID, String> titles = new HashMap<>();
            outline.modules().forEach(m -> m.lessons().forEach(l -> titles.put(l.id(), l.title())));
            for (StudentReports.LessonAccuracy accuracy : accuracies.getOrDefault(course.courseId(), List.of())) {
                String title = titles.get(accuracy.lessonId());
                if (title == null || accuracy.scored() < minScored) {
                    continue;
                }
                out.add(new LessonInsight(course.courseId(), accuracy.lessonId(), title, course.title(), accuracy.scored(), accuracy.correct(),
                        percent(accuracy.correct(), accuracy.scored())));
            }
        }
        return out;
    }

    private static int minutesOf(int seconds) {
        return (int) Math.round(seconds / 60.0);
    }

    private static Integer percent(int part, int whole) {
        return whole == 0 ? null : (int) Math.round(100.0 * part / whole);
    }
}
