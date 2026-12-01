package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.CenterCodeStats;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tổng quan của MỘT trung tâm cho trang đầu khu quản trị (Figma V5-01, plan mục 4.9). Chỉ GHÉP số liệu từ API công khai của
 * {@code code}, {@code content}, {@code learning}; không đọc bảng của module khác. Giáo viên (TEACHER) và chủ trung tâm đều xem
 * được: toàn số đếm, không có liên hệ học sinh, không có tiền (số dư và mức nạp tối thiểu là của ví, chỉ OWNER, đã có
 * {@code /api/admin/wallet}). Trung tâm lấy từ HOST ({@code CenterAccess}). Số câu SELECT cố định cho mọi cỡ trung tâm, ngoại trừ
 * tiến độ trung bình: mỗi khoá trong danh sách một câu (tối đa {@link #TOP_COURSES}).
 */
@RestController
@RequestMapping("/api/admin/overview")
class CenterOverviewController {

    /** Số tuần của biểu đồ. Lựa chọn hiển thị (Figma V5-01 vẽ 10 cột), không phải luật nghiệp vụ. */
    static final int WEEKS = 10;
    /** "Học sinh mới" là học sinh lần đầu có khoá ở trung tâm trong chừng này ngày qua. */
    static final int NEWCOMER_DAYS = 7;
    /** Bảng "Khoá học nhiều học sinh nhất" hiện chừng này dòng. */
    static final int TOP_COURSES = 4;
    /**
     * Lấy dư ứng viên: khoá đã bị Moov admin gỡ vẫn còn quyền học chưa hết hạn, và bị loại sau khi tra tên (module {@code code} không
     * biết khoá nào đã gỡ). Gỡ nhiều hơn chừng này khoá cùng lúc ở một trung tâm thì bảng ngắn hơn {@link #TOP_COURSES}.
     */
    static final int TOP_CANDIDATES = 12;
    /**
     * Số học sinh tối đa của một khoá đưa vào tiến độ trung bình. Khoá đông hơn thì trung bình tính trên nhóm đầu này: đủ cho
     * hàng trăm học sinh của một trung tâm pilot, và không để một câu IN (...) dài vô hạn.
     */
    static final int PROGRESS_SAMPLE = 2000;

    record CenterOverviewCodes(long issuedThisMonth, long issuedLastMonth, long activatedThisMonth, long unsent) {
    }

    record CenterOverviewStudents(long learning, long newLast7Days) {
    }

    record CenterOverviewWeek(LocalDate weekStart, long issued, long activated) {
    }

    /** @param averageProgress 0..1, trung bình tiến độ của học sinh còn hạn; null nếu khoá chưa có bài tập nào */
    record CenterOverviewCourse(UUID courseId, String title, String world, long students, Double averageProgress) {
    }

    /**
     * @param today              hôm nay theo lịch của TRUNG TÂM (không theo trình duyệt: số liệu tháng và tuần tính theo múi giờ trung tâm)
     * @param unpublishedCourses số khoá của trung tâm có thay đổi chưa xuất bản
     */
    record CenterOverview(LocalDate today, CenterOverviewCodes codes, CenterOverviewStudents students, List<CenterOverviewWeek> weeks, List<CenterOverviewCourse> topCourses, long unpublishedCourses,
                          CenterOnboarding onboarding) {
    }

    /**
     * Thẻ "Bắt đầu" cho trung tâm mới (C2): mỗi bước đã làm xong hay chưa, tính từ dữ liệu thật. Bước "đã chia sẻ link hay QR app" không có ở đây: web lưu ở máy.
     *
     * @param hasCourse có khoá riêng; @param published đã xuất bản; @param hasLogo đã có logo; @param funded đã nạp credit hoặc đang có số dư; @param hasBatch đã tạo lô mã
     */
    record CenterOnboarding(boolean hasCourse, boolean published, boolean hasLogo, boolean funded, boolean hasBatch) {
    }

    private final CenterAccess access;
    private final CenterCodeStats codes;
    private final StudentEnrollments enrollments;
    private final StudentReports reports;
    private final CourseCatalog catalog;
    private final CenterLookup centers;
    private final CreditQuery credit;

    CenterOverviewController(CenterAccess access, CenterCodeStats codes, StudentEnrollments enrollments, StudentReports reports, CourseCatalog catalog, CenterLookup centers, CreditQuery credit) {
        this.access = access;
        this.codes = codes;
        this.enrollments = enrollments;
        this.reports = reports;
        this.catalog = catalog;
        this.centers = centers;
        this.credit = credit;
    }

    @GetMapping
    CenterOverview centerOverview() {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        Instant now = Instant.now();
        UUID centerId = center.centerId();

        CenterCodeStats.Stats code = codes.stats(centerId, center.timezone(), now, WEEKS);
        StudentEnrollments.LearnerCounts learners = enrollments.learnerCounts(centerId, now, now.minus(Duration.ofDays(NEWCOMER_DAYS)));
        List<StudentEnrollments.CourseSize> top = enrollments.topCourses(centerId, now, TOP_CANDIDATES);
        Map<UUID, CourseCatalog.Summary> summaries = catalog.summaries(top.stream().map(StudentEnrollments.CourseSize::courseId).toList());

        List<CenterOverviewCourse> topCourses = top.stream()
                .filter(c -> summaries.containsKey(c.courseId()))
                .limit(TOP_COURSES)
                .map(c -> new CenterOverviewCourse(c.courseId(), summaries.get(c.courseId()).title(), summaries.get(c.courseId()).world(), c.students(),
                        averageProgress(centerId, c.courseId(), now)))
                .toList();

        return new CenterOverview(
                now.atZone(center.timezone()).toLocalDate(),
                new CenterOverviewCodes(code.issuedThisMonth(), code.issuedLastMonth(), code.activatedThisMonth(), code.unsent()),
                new CenterOverviewStudents(learners.learning(), learners.newcomers()),
                code.weeks().stream().map(w -> new CenterOverviewWeek(w.weekStart(), w.issued(), w.activated())).toList(),
                topCourses, catalog.countUnpublished(centerId), onboarding(centerId));
    }

    /** Năm câu truy vấn cố định, không phụ thuộc cỡ trung tâm. */
    private CenterOnboarding onboarding(UUID centerId) {
        CourseCatalog.OwnCourses courses = catalog.ownCourses(centerId);
        CenterLookup.Brand brand = centers.brands(List.of(centerId)).get(centerId);
        boolean funded = credit.issuing(centerId).map(i -> i.balance() > 0).orElse(false) || credit.ledger(centerId, CreditQuery.EntryType.TOPUP, 1, 0).total() > 0;
        return new CenterOnboarding(courses.hasCourse(), courses.hasPublished(), brand != null && brand.logoUrl() != null, funded, codes.hasBatch(centerId));
    }

    /** Trung bình (bài đã làm / tổng bài) trên học sinh còn hạn của khoá. Null khi khoá chưa có bài tập hoặc chưa có học sinh. */
    private Double averageProgress(UUID centerId, UUID courseId, Instant now) {
        List<UUID> students = enrollments.activeStudents(centerId, courseId, now, PROGRESS_SAMPLE);
        if (students.isEmpty()) {
            return null;
        }
        Map<StudentReports.StudentCourse, StudentReports.CourseProgress> progress = reports.courseProgress(centerId,
                students.stream().map(s -> new StudentReports.StudentCourse(s, courseId)).toList());
        double sum = 0;
        for (StudentReports.CourseProgress p : progress.values()) {
            if (p.activitiesTotal() == 0) {
                return null;
            }
            sum += (double) p.activitiesDone() / p.activitiesTotal();
        }
        return sum / students.size();
    }
}
