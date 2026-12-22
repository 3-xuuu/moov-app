package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Cách khoá cấp chứng chỉ (V153): thi đạt và dự án tốt nghiệp (mặc định, khi khoá có bài đánh dấu dự án), hay chỉ cần thi đạt. TEACHER, trung tâm từ host; khoá không phải của trung tâm
 * (kể cả khoá kho được cấp) là 404. Không nằm trong bản xuất bản nên không đánh dấu khoá là có thay đổi.
 */
@RestController
@RequestMapping("/api/admin/courses/{courseId}/certificate-rule")
class CertificateRuleController {

    record CertificateRuleRequest(@NotNull Boolean examOnly) {
    }

    /** @param hasProject bản nháp có bài học đánh dấu dự án tốt nghiệp: khi đó dự án luôn bắt buộc, {@code examOnly} không có tác dụng */
    record CertificateRule(boolean examOnly, boolean hasProject) {
    }

    private final CenterAccess access;
    private final CourseTreeService tree;
    private final JdbcClient jdbc;

    CertificateRuleController(CenterAccess access, CourseTreeService tree, JdbcClient jdbc) {
        this.access = access;
        this.tree = tree;
        this.jdbc = jdbc;
    }

    @GetMapping
    CertificateRule get(@PathVariable UUID courseId) {
        return load(access.require(CenterRole.TEACHER).centerId(), courseId);
    }

    @PutMapping
    @Transactional
    CertificateRule put(@PathVariable UUID courseId, @Valid @RequestBody CertificateRuleRequest request) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        tree.lockCourse(centerId, courseId);
        jdbc.sql("UPDATE courses SET cert_exam_only = :value WHERE id = :id").param("value", request.examOnly()).param("id", courseId).update();
        return load(centerId, courseId);
    }

    private CertificateRule load(UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT cert_exam_only, EXISTS (SELECT 1 FROM lessons l WHERE l.course_id = c.id AND l.capstone) AS project
                          FROM courses c WHERE c.id = :id AND c.center_id = :center AND c.removed_at IS NULL""")
                .param("id", courseId).param("center", centerId).query((rs, i) -> new CertificateRule(rs.getBoolean("cert_exam_only"), rs.getBoolean("project"))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
    }
}
