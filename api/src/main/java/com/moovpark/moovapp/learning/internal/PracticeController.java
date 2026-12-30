package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Luyện nói và Luyện viết (C6). Chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (chỉ liệt kê, như trang chủ): mở danh sách không được giành chỗ học của máy khác.
 */
@RestController
@RequestMapping("/api/student/practice")
class PracticeController {

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final PracticeService practice;

    PracticeController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, PracticeService practice) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.practice = practice;
    }

    /**
     * Các bài có loại bài tập {@code type} trong khoá còn hạn của em ở trung tâm của host.
     *
     * @param type {@code SPEAKING} hoặc {@code WRITING}; loại khác 400 {@code VALIDATION_FAILED}
     */
    @GetMapping
    PracticeService.Practice list(@RequestParam String type) {
        var studentId = student.requireId();
        if (type == null || !com.moovpark.moovapp.content.PracticeSet.SKILLS.contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "type phải là SPEAKING, WRITING, LISTENING hoặc READING.");
        }
        var center = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        return practice.list(studentId, center.id(), type);
    }

    @GetMapping("/summary")
    PracticeService.PracticeSummary summary() {
        var studentId = student.requireId();
        var center = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        return practice.summary(studentId, center.id());
    }
}
