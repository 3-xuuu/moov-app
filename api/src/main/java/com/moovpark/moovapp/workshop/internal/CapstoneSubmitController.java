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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Nộp dự án tốt nghiệp (Nhóm 11, K5c). Module {@code workshop} giữ dự án của em (Sân khấu Khối, Sân khấu Bé, Xưởng App), nên bước nộp nằm ở đây: kiểm khoá còn hạn, dự án tốt nghiệp của khoá
 * (theo bản xuất bản mới nhất), em ĐÃ LƯU dự án ở bài đó, rồi giao {@link Capstones#submit}. Trạng thái và chấm điểm do {@code learning} lo. Dự án em đang lưu là bản giáo viên sẽ xem
 * (màn xem chỉ đọc của từng loại); {@code projectVersion} ghi lại version lúc nộp.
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
    private final Capstones capstones;
    private final JdbcClient jdbc;

    CapstoneSubmitController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, StudentEnrollments enrollments, PublishedCourses published, Capstones capstones, JdbcClient jdbc) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.enrollments = enrollments;
        this.published = published;
        this.capstones = capstones;
        this.jdbc = jdbc;
    }

    @PostMapping("/api/student/courses/{courseId}/capstone")
    @Transactional
    Capstones.CapstoneSubmission submit(@PathVariable UUID courseId, @Valid @RequestBody CapstoneSubmitRequest request) {
        UUID studentId = student.requireId();
        UUID centerId = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để nộp dự án.");
        }
        PublishedCourses.CapstoneRef ref = published.capstone(centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CAPSTONE_NOT_FOUND", "Khoá này chưa có dự án tốt nghiệp."));
        String table = switch (ref.activityType()) {
            case "BLOCK_STAGE" -> "stage_projects";
            case "BLOCK_JR" -> "jr_projects";
            default -> "app_projects";
        };
        Integer version = jdbc.sql("SELECT version FROM " + table + " WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", ref.activityId()).query(Integer.class).optional().orElse(null);
        if (version == null) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_NOT_SAVED", "Hãy làm và lưu dự án trước khi nộp.");
        }
        // Dấu vân tay nội dung dự án (md5 của facts, hay của thiết kế và khối) để báo nghi trùng cho người chấm.
        String content = switch (ref.activityType()) {
            case "BLOCK_STAGE", "BLOCK_JR" -> "facts::text";
            default -> "design::text || blocks::text";
        };
        String fingerprint = jdbc.sql("SELECT md5(" + content + ") FROM " + table + " WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", ref.activityId()).query(String.class).optional().orElse(null);
        return capstones.submit(studentId, centerId, courseId, ref.lessonId(), ref.activityId(), ref.activityType(), request.description(), version, fingerprint);
    }
}
