package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.Capstones;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Nộp dự án tốt nghiệp (Nhóm 11, K5c). Module {@code workshop} giữ dự án của em (Sân khấu Khối, Sân khấu Bé, Xưởng App), nên bước nộp nằm ở đây: kiểm khoá còn hạn, dự án tốt nghiệp của khoá
 * (theo bản xuất bản mới nhất), rồi {@link CapstoneProjects} kiểm và giữ bản dự án, {@link Capstones#submit} ghi bài nộp. Trạng thái và chấm điểm do {@code learning} lo.
 */
@RestController
class CapstoneSubmitController {

    record CapstoneSubmitRequest(@NotNull @Size(min = 1, max = 2000) String description) {
    }

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final CapstoneProjects projects;

    CapstoneSubmitController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, StudentEnrollments enrollments, PublishedCourses published, CapstoneProjects projects) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.enrollments = enrollments;
        this.published = published;
        this.projects = projects;
    }

    /** Em còn thiếu gì trước khi nộp: số bài phải học thêm, đã lưu dự án chưa, từng yêu cầu của đề theo bản đang lưu. */
    @GetMapping("/api/student/courses/{courseId}/capstone/readiness")
    CapstoneProjects.CapstoneReadiness readiness(@PathVariable UUID courseId) {
        Entered in = enter(courseId);
        return projects.readiness(in.studentId(), in.centerId(), courseId, capstone(in.centerId(), courseId));
    }

    @PostMapping("/api/student/courses/{courseId}/capstone")
    Capstones.CapstoneSubmission submit(@PathVariable UUID courseId, @Valid @RequestBody CapstoneSubmitRequest request) {
        Entered in = enter(courseId);
        return projects.submit(in.studentId(), in.centerId(), courseId, capstone(in.centerId(), courseId), request.description());
    }

    private record Entered(UUID studentId, UUID centerId) {
    }

    private Entered enter(UUID courseId) {
        UUID studentId = student.requireId();
        UUID centerId = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để nộp dự án.");
        }
        return new Entered(studentId, centerId);
    }

    private PublishedCourses.CapstoneRef capstone(UUID centerId, UUID courseId) {
        return published.capstone(centerId, courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CAPSTONE_NOT_FOUND", "Khoá này chưa có dự án tốt nghiệp."));
    }
}
