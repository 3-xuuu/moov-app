package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Báo cáo cho giáo viên (plan mục 4.9, tuần 6). Giáo viên (TEACHER) và chủ trung tâm đều xem được: giáo viên là người dạy học sinh, và
 * dữ liệu hiện ra chỉ có liên hệ dạng che. Trung tâm lấy từ HOST ({@code CenterAccess}), không từ đường dẫn hay query: id học sinh, khoá
 * hay lần thi của trung tâm khác là 404.
 */
@RestController
@RequestMapping("/api/admin/reports")
class ReportController {

    private final CenterAccess access;
    private final ReportService reports;
    private final StudentEnrollments enrollments;

    ReportController(CenterAccess access, ReportService reports, StudentEnrollments enrollments) {
        this.access = access;
        this.reports = reports;
        this.enrollments = enrollments;
    }

    /** Số khoá có học sinh còn hạn quá chừng này thì danh sách bị cắt (khoá ít học sinh nhất rơi ra). Một trung tâm pilot chỉ có vài chục khoá. */
    static final int MAX_COURSE_SIZES = 500;

    /** Số học sinh còn hạn của từng khoá của trung tâm (thẻ khoá ở màn Khoá học). Khoá không có học sinh vắng trong danh sách. */
    @GetMapping("/courses")
    List<StudentEnrollments.CourseSize> courseSizes() {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return enrollments.topCourses(center.centerId(), Instant.now(), MAX_COURSE_SIZES);
    }

    /** Học sinh của trung tâm, hạn xa nhất trước. {@code status}: ALL (mặc định), ACTIVE (còn hạn), EXPIRED (hết hạn). */
    @GetMapping("/students")
    PageResponse<ReportService.StudentRow> students(@RequestParam(required = false) UUID courseId, @RequestParam(defaultValue = StudentEnrollments.ALL) String status,
                                                    @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        if (!status.equals(StudentEnrollments.ALL) && !status.equals(StudentEnrollments.ACTIVE) && !status.equals(StudentEnrollments.EXPIRED)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "status phải là ALL, ACTIVE hoặc EXPIRED.");
        }
        return reports.students(center.centerId(), courseId, status, Paging.of(page, size));
    }

    /** Tiến độ và điểm từng bài của một học sinh trong một khoá, kèm các lần thi. */
    @GetMapping("/students/{studentId}/courses/{courseId}")
    ReportService.StudentCourseDetail detail(@PathVariable UUID studentId, @PathVariable UUID courseId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return reports.detail(center.centerId(), studentId, courseId);
    }

    /** Một lần thi đã nộp: kết quả từng bài và bài viết của học sinh. */
    @GetMapping("/exam-attempts/{attemptId}")
    StudentReports.ExamAttemptDetail examAttempt(@PathVariable UUID attemptId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return reports.examAttempt(center.centerId(), attemptId);
    }
}
