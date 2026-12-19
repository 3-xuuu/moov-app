package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Trang chủ của học sinh ở một trung tâm và menu chuyển trung tâm (plan mục 4.9, 4.10, tuần 5, lát B2).
 *
 * <p>Cả hai chỉ ĐỌC và KHÔNG qua {@code StudentDevices.requireActive}: cổng đó giành chỗ "máy đang học" và đánh dấu máy đã
 * học (tính vào hạn mức tự xoá máy, plan mục 4.6), mà mở trang chủ chưa phải là đang học. Chỉ trả dữ liệu của chính học
 * sinh (id lấy từ token). Mọi khoá lấy từ {@link PublishedCourses}, nên không bao giờ có bản nháp hay đáp án.</p>
 */
@Service
class HomeService {

    /** @param lastActivityAt lần nộp bài gần nhất của học sinh trong khoá này; null nếu chưa làm bài nào */
    record HomeCourse(LearningService.CourseSummary course, Instant lastActivityAt) {
    }

    /** Bài học nên học tiếp: bài đầu tiên còn bài tập chưa làm, trong khoá em học gần nhất còn hạn. */
    /** @param timeLimitMinutes giờ làm bài nếu {@code lessonKind} là EXAM: đề thi mở bằng luồng thi, không mở như bài thường */
    /** @param moduleTitle tên chặng chứa bài; @param world thế giới của khoá (null: web tự chọn theo id khoá) */
    record Resume(UUID courseId, String courseTitle, String world, String moduleTitle, UUID lessonId, String lessonTitle, String lessonKind, Integer timeLimitMinutes,
                  int lessonActivitiesTotal, int lessonActivitiesDone, int courseLessonsTotal, int courseLessonsDone) {
    }

    /** @param resume null nếu không còn gì để học tiếp (chưa có khoá còn hạn, hoặc đã làm hết) */
    record Home(List<HomeCourse> courses, Resume resume) {
    }

    /**
     * Một trung tâm của học sinh.
     *
     * @param origin origin của app học sinh của trung tâm (không có / cuối): tên miền riêng đã xác minh (C5) nếu có, không thì subdomain; web dùng nó cho link chuyển trung tâm
     * @param current đúng trung tâm của host đang mở
     * @param activeCourses số khoá còn hạn; 0 nghĩa là mọi khoá đã hết hạn (app nhắc nhập mã gia hạn)
     * @param status ACTIVE, SUSPENDED hoặc CLOSED
     */
    record StudentCenter(String slug, String origin, String name, String appName, String primaryColor, String logoUrl, String status,
                         boolean current, int activeCourses, Instant accessEnd) {
    }

    private final AppUrls urls;
    private final JdbcClient jdbc;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final StudentLanguages languages;
    private final CenterLookup centers;

    HomeService(JdbcClient jdbc, StudentEnrollments enrollments, PublishedCourses published, CenterLookup centers, AppUrls urls, StudentLanguages languages) {
        this.languages = languages;
        this.urls = urls;
        this.jdbc = jdbc;
        this.enrollments = enrollments;
        this.published = published;
        this.centers = centers;
    }

    /**
     * Khoá còn hạn trước (em học gần nhất lên đầu, chưa làm bài nào thì theo hạn xa nhất), khoá hết hạn sau cùng.
     * Khoá chưa xuất bản bản nào thì vắng, như {@code GET /api/student/courses}.
     */
    Home home(UUID studentId, UUID centerId) {
        Instant now = Instant.now();
        Set<UUID> done = new HashSet<>();
        Map<UUID, Instant> lastActivity = new HashMap<>();
        progress(studentId, centerId, done, lastActivity);
        // Đề thi đã nộp tính là xong (như bản đồ): nếu không "Học tiếp" cứ đưa em vào lại phòng thi vừa nộp.
        Set<UUID> submittedExams = LearningService.submittedExamLessons(jdbc, studentId, centerId, null);

        record Entry(PublishedCourses.Outline outline, LearningService.CourseSummary summary, Instant last, boolean active, Set<UUID> done) {
        }
        List<StudentEnrollments.Entitlement> entitlements = enrollments.list(studentId, centerId);
        // Một câu SELECT cho mọi khoá (không phải mỗi khoá một câu): số query không tăng theo số khoá.
        Map<UUID, PublishedCourses.Outline> outlines = languages.outlines(centerId, studentId, entitlements.stream().map(StudentEnrollments.Entitlement::courseId).toList(), LearningService.chosenLanguages(entitlements));
        List<Entry> entries = entitlements.stream()
                .map(entitlement -> Optional.ofNullable(outlines.get(entitlement.courseId())).map(outline -> {
                    Set<UUID> courseDone = LearningService.withSubmittedExams(done, outline, submittedExams);
                    LearningService.CourseSummary summary = LearningService.summary(outline, entitlement, courseDone, now);
                    return new Entry(outline, summary, lastActivity.get(outline.courseId()), entitlement.activeAt(now), courseDone);
                }))
                .flatMap(Optional::stream)
                // sort ổn định: cùng điều kiện thì giữ thứ tự của enrollments.list (hạn xa nhất trước)
                .sorted(Comparator.comparing((Entry e) -> !e.active())
                        .thenComparing(Comparator.comparing(Entry::last, Comparator.nullsLast(Comparator.reverseOrder()))))
                .toList();

        Resume resume = entries.stream().filter(Entry::active)
                .map(e -> resumeIn(e.outline(), e.summary(), e.done())).flatMap(Optional::stream).findFirst().orElse(null);
        return new Home(entries.stream().map(e -> new HomeCourse(e.summary(), e.last())).toList(), resume);
    }

    /**
     * Mọi trung tâm học sinh có khoá, hạn xa nhất trước. Trung tâm lấy từ {@code enrollments} của chính học sinh, nên không
     * lộ trung tâm nào khác. {@code currentSlug} chỉ để đánh dấu, không dùng để lọc.
     */
    List<StudentCenter> centers(UUID studentId, String currentSlug) {
        List<StudentEnrollments.CenterEnrollment> rows = enrollments.centers(studentId);
        Map<UUID, CenterLookup.Brand> brands = centers.brands(rows.stream().map(StudentEnrollments.CenterEnrollment::centerId).toList());
        return rows.stream().flatMap(row -> Optional.ofNullable(brands.get(row.centerId())).map(brand ->
                new StudentCenter(brand.slug(), urls.studentOrigin(brand.slug(), brand.customHost()), brand.name(), brand.appName(), brand.primaryColor(), brand.logoUrl(), brand.status(),
                        brand.slug().equals(currentSlug), row.activeCourses(), row.accessEnd())).stream()).toList();
    }

    private static Optional<Resume> resumeIn(PublishedCourses.Outline outline, LearningService.CourseSummary summary, Set<UUID> done) {
        for (PublishedCourses.ModuleOutline module : outline.modules()) {
            for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                int total = lesson.activities().size();
                int lessonDone = (int) lesson.activities().stream().filter(a -> done.contains(a.id())).count();
                // Bài không có bài tập (bản xuất bản schema 1) không có gì để làm.
                if (total > 0 && lessonDone < total) {
                    return Optional.of(new Resume(outline.courseId(), outline.title(), outline.world(), module.title(), lesson.id(), lesson.title(), lesson.kind(), lesson.timeLimitMinutes(),
                            total, lessonDone, summary.lessonsTotal(), summary.lessonsDone()));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Bài tập đã làm và lần làm gần nhất của từng khoá, từ MỘT câu SELECT trên bảng cộng dồn (ix_activity_progress_course),
     * không quét lần nộp.
     */
    private void progress(UUID studentId, UUID centerId, Set<UUID> done, Map<UUID, Instant> lastActivity) {
        jdbc.sql("SELECT activity_id, course_id, updated_at FROM activity_progress WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> {
                    done.add(rs.getObject("activity_id", UUID.class));
                    lastActivity.merge(rs.getObject("course_id", UUID.class), rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                            (a, b) -> a.isAfter(b) ? a : b);
                    return null;
                })
                .list();
    }
}
