package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.StudentContacts;
import com.moovpark.moovapp.student.StudentLogins;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Báo cáo cho giáo viên (plan mục 4.9, tuần 6, lát B6): danh sách học sinh với tiến độ, XP, streak; tiến độ và điểm từng bài của một
 * học sinh; điểm đề thi theo phần và bài viết. Module {@code report} chỉ GHÉP dữ liệu từ API công khai của {@code code} (quyền học),
 * {@code learning} (tiến độ, điểm), {@code student} (liên hệ dạng che) và {@code content} (tên khoá, sườn khoá): không đọc bảng của module khác.
 *
 * <p>Số câu SELECT không tăng theo số dòng: mỗi trang là một câu quyền học, một câu liên hệ, một câu đăng nhập bằng tên, một câu thống kê, một câu tiến độ cho mỗi
 * khoá khác nhau, một câu tên khoá. Mọi hàm nhận {@code centerId} do người gọi lấy từ host ({@code CenterAccess}), không từ client.</p>
 */
@Service
public class ReportService {

    /**
     * Một dòng danh sách: một học sinh ở một khoá.
     *
     * @param contact SĐT hoặc email dạng che, không bao giờ bản rõ; học sinh không có tên thật trong hệ thống
     * @param nickname biệt danh trên bảng xếp hạng, null nếu chưa đặt
     * @param classLabel nhãn lô mã đã kích hoạt (thường là tên lớp), null nếu không có
     * @param lastActivityAt lần làm bài gần nhất trong khoá, null nếu chưa làm bài nào
     * @param xp XP của học sinh ở trung tâm (chung các khoá)
     * @param canResetLogin giáo viên đặt lại được mật khẩu: bé chưa có email bố mẹ và đã tự tạo tài khoản ở trung tâm này (Nhóm 19)
     */
    public record StudentRow(UUID studentId, String contact, String nickname, String classLabel, UUID courseId, String courseTitle, Instant accessEnd,
                             boolean expired, Instant lastActivityAt, int activitiesDone, int activitiesTotal, int xp, int streak, int streakBest, boolean canResetLogin) {
    }

    public record ActivityRow(UUID id, String type, String title, int points, boolean done, Double firstFraction, Integer firstPoints, Double bestFraction,
                              Integer attempts, Instant completedAt) {
    }

    /**
     * @param moduleId chặng chứa bài (giao diện gom bài theo chặng bằng id, không theo tên: hai chặng có thể trùng tên)
     * @param examAttempts các lần thi của bài học EXAM, mới nhất trước; rỗng với bài học thường
     */
    public record LessonRow(UUID id, UUID moduleId, String moduleTitle, String title, String kind, Integer timeLimitMinutes, int activitiesDone, int activitiesTotal,
                            List<ActivityRow> activities, List<StudentReports.ExamAttempt> examAttempts) {
    }

    public record StudentCourseDetail(UUID studentId, String contact, String nickname, UUID courseId, String courseTitle, Instant accessEnd, boolean expired,
                                      int xp, int streak, int streakBest, List<LessonRow> lessons) {
    }

    private final StudentEnrollments enrollments;
    private final StudentReports reports;
    private final StudentContacts contacts;
    private final CourseCatalog catalog;
    private final PublishedCourses published;
    private final StudentLogins logins;

    ReportService(StudentEnrollments enrollments, StudentReports reports, StudentContacts contacts, CourseCatalog catalog, PublishedCourses published, StudentLogins logins) {
        this.logins = logins;
        this.enrollments = enrollments;
        this.reports = reports;
        this.contacts = contacts;
        this.catalog = catalog;
        this.published = published;
    }

    /**
     * Danh sách học sinh của trung tâm, hạn xa nhất trước.
     *
     * @param courseId null là mọi khoá
     * @param status {@code ALL}, {@code ACTIVE} hoặc {@code EXPIRED}
     */
    public PageResponse<StudentRow> students(UUID centerId, UUID courseId, String status, Paging paging) {
        StudentEnrollments.ReportPage page = enrollments.page(centerId, courseId, status, paging.size(), (int) paging.offset());
        return new PageResponse<>(rows(centerId, page.items()), paging.page(), paging.size(), page.total());
    }

    /** Ghép một trang quyền học với liên hệ, tiến độ, thống kê và tên khoá. Dùng cả cho xuất Excel (từng trang một). */
    public List<StudentRow> rows(UUID centerId, List<StudentEnrollments.ReportRow> items) {
        if (items.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = items.stream().map(StudentEnrollments.ReportRow::studentId).collect(Collectors.toSet());
        Map<UUID, String> contactOf = contacts.masked(centerId, studentIds);
        Set<UUID> resettable = logins.resettableBy(centerId, studentIds);
        Map<UUID, StudentReports.StudentStat> stats = reports.stats(centerId, studentIds);
        Map<StudentReports.StudentCourse, StudentReports.CourseProgress> progress = reports.courseProgress(centerId,
                items.stream().map(r -> new StudentReports.StudentCourse(r.studentId(), r.courseId())).toList());
        Map<UUID, String> titles = catalog.titles(items.stream().map(StudentEnrollments.ReportRow::courseId).collect(Collectors.toSet()));
        Instant now = Instant.now();
        List<StudentRow> rows = new ArrayList<>();
        for (StudentEnrollments.ReportRow item : items) {
            StudentReports.StudentStat stat = stats.get(item.studentId());
            StudentReports.CourseProgress done = progress.get(new StudentReports.StudentCourse(item.studentId(), item.courseId()));
            rows.add(new StudentRow(item.studentId(), contactOf.getOrDefault(item.studentId(), ""), stat == null ? null : stat.nickname(), item.classLabel(),
                    item.courseId(), titles.getOrDefault(item.courseId(), ""), item.accessEnd(), !item.accessEnd().isAfter(now),
                    done == null ? null : done.lastActivityAt(), done == null ? 0 : done.activitiesDone(), done == null ? 0 : done.activitiesTotal(),
                    stat == null ? 0 : stat.xp(), stat == null ? 0 : stat.streak(), stat == null ? 0 : stat.streakBest(), resettable.contains(item.studentId())));
        }
        return rows;
    }

    /**
     * Tiến độ và điểm từng bài của một học sinh trong một khoá, theo sườn bản xuất bản mới nhất. Học sinh phải có quyền học khoá này ở
     * trung tâm (đã kích hoạt, kể cả đã hết hạn).
     *
     * @throws ApiException 404 {@code STUDENT_NOT_FOUND}
     */
    public StudentCourseDetail detail(UUID centerId, UUID studentId, UUID courseId) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Không tìm thấy học sinh trong khoá này."));
        Map<UUID, StudentReports.ActivityScore> scores = reports.activityScores(centerId, studentId, courseId).stream()
                .collect(Collectors.toMap(StudentReports.ActivityScore::activityId, s -> s, (a, b) -> a));
        Map<UUID, List<StudentReports.ExamAttempt>> examsByLesson = reports.examAttempts(centerId, studentId, courseId).stream()
                .collect(Collectors.groupingBy(StudentReports.ExamAttempt::lessonId));
        List<LessonRow> lessons = new ArrayList<>();
        Optional<PublishedCourses.Outline> outline = published.outline(centerId, courseId);
        if (outline.isPresent()) {
            for (PublishedCourses.ModuleOutline module : outline.get().modules()) {
                for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                    List<ActivityRow> activities = new ArrayList<>();
                    int done = 0;
                    for (PublishedCourses.ActivityOutline a : lesson.activities()) {
                        StudentReports.ActivityScore score = scores.get(a.id());
                        if (score != null) {
                            done++;
                        }
                        activities.add(new ActivityRow(a.id(), a.type(), a.title(), a.points(), score != null, score == null ? null : score.firstFraction(),
                                score == null ? null : score.firstPoints(), score == null ? null : score.bestFraction(), score == null ? null : score.attempts(),
                                score == null ? null : score.completedAt()));
                    }
                    lessons.add(new LessonRow(lesson.id(), module.id(), module.title(), lesson.title(), lesson.kind(), lesson.timeLimitMinutes(), done, activities.size(),
                            activities, examsByLesson.getOrDefault(lesson.id(), List.of())));
                }
            }
        }
        StudentReports.StudentStat stat = reports.stats(centerId, Set.of(studentId)).get(studentId);
        String contact = contacts.masked(centerId, Set.of(studentId)).getOrDefault(studentId, "");
        Instant now = Instant.now();
        return new StudentCourseDetail(studentId, contact, stat == null ? null : stat.nickname(), courseId,
                catalog.titles(Set.of(courseId)).getOrDefault(courseId, ""), entitlement.accessEnd(), !entitlement.accessEnd().isAfter(now),
                stat == null ? 0 : stat.xp(), stat == null ? 0 : stat.streak(), stat == null ? 0 : stat.streakBest(), lessons);
    }

    /**
     * Một lần thi đã nộp của trung tâm: kết quả từng bài và bài viết của học sinh, để giáo viên đọc và chấm tay phần Viết.
     *
     * @throws ApiException 404 {@code EXAM_NOT_FOUND}
     */
    public StudentReports.ExamAttemptDetail examAttempt(UUID centerId, UUID attemptId) {
        return reports.examAttempt(centerId, attemptId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy lần thi."));
    }
}
