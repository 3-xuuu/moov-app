package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.Capstones;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Dự án tốt nghiệp (K5c): học sinh xem trạng thái (nộp qua {@code workshop}, nơi giữ dự án của em) và giáo viên (TEACHER, trung tâm từ host) chấm. Đường dẫn của giáo viên đặt cạnh các
 * báo cáo khác ({@code /api/admin/reports/capstones}); bài của trung tâm khác là 404.
 */
@RestController
class CapstoneController {

    /** @param available khoá có dự án tốt nghiệp đã xuất bản; @param submission null nếu em chưa nộp */
    record CapstoneState(boolean available, UUID lessonId, String lessonTitle, UUID activityId, String activityType, Capstones.CapstoneSubmission submission) {
    }

    record CapstoneGradeRequest(@NotNull Map<@NotNull String, @NotNull Integer> scores, @Size(max = 2000) String comment, boolean approve) {
    }

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final CapstoneService service;
    private final CenterAccess access;

    CapstoneController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, StudentEnrollments enrollments, PublishedCourses published, CapstoneService service, CenterAccess access) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.enrollments = enrollments;
        this.published = published;
        this.service = service;
        this.access = access;
    }

    @GetMapping("/api/student/courses/{courseId}/capstone")
    CapstoneState state(@PathVariable UUID courseId) {
        UUID studentId = student.requireId();
        UUID centerId = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
        // Xem trạng thái không đòi khoá còn hạn (khoá hết hạn vẫn xem được kết quả chấm); phải có khoá.
        enrollments.find(studentId, centerId, courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        Capstones.CapstoneSubmission submission = service.find(studentId, centerId, courseId).orElse(null);
        return published.capstone(centerId, courseId).map(ref -> new CapstoneState(true, ref.lessonId(), ref.lessonTitle(), ref.activityId(), ref.activityType(), submission))
                .orElseGet(() -> new CapstoneState(false, null, null, null, null, submission));
    }

    /** {@code status}: PENDING (chờ chấm, hạn gần nhất trước, mặc định), GRADED hoặc ALL. */
    @GetMapping("/api/admin/reports/capstones")
    PageResponse<CapstoneService.CapstoneQueueItem> list(@RequestParam(defaultValue = "PENDING") @Pattern(regexp = "PENDING|GRADED|ALL") String status, @RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        Paging paging = Paging.of(page, size);
        return service.list(context.centerId(), status, paging.page(), paging.size());
    }

    @PutMapping("/api/admin/reports/capstones/{id}")
    CapstoneService.CapstoneQueueItem grade(@PathVariable UUID id, @Valid @RequestBody CapstoneGradeRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return service.grade(context.centerId(), context.staffId(), id, request.scores(), request.comment(), request.approve());
    }
}
