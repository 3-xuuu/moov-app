package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Dòng trạng thái đọc to của khoá ở Studio (Nhóm 11, K8). Giáo viên của trung tâm (host); khoá của trung tâm khác là 404 như khoá không tồn tại. Xuất bản tự xếp job dựng audio
 * ({@link ReadAloudJobs#onPublished}); nút "Dựng lại" ở đây dành cho khi nó lỗi hay bị sót.
 */
@RestController
@RequestMapping("/api/admin/ai/read-aloud/courses")
class ReadAloudStatusController {

    private final CenterAccess access;
    private final ReadAloudJobs jobs;

    ReadAloudStatusController(CenterAccess access, ReadAloudJobs jobs) {
        this.access = access;
        this.jobs = jobs;
    }

    @GetMapping("/{courseId}")
    ReadAloudJobs.Status status(@PathVariable UUID courseId) {
        return jobs.status(access.require(CenterRole.TEACHER).centerId(), courseId);
    }

    /** Dựng lại audio còn thiếu của bản xuất bản mới nhất (202). Chỉ gọi TTS cho chữ CHƯA có audio. */
    @PostMapping("/{courseId}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ReadAloudJobs.Status rebuild(@PathVariable UUID courseId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return jobs.request(center.centerId(), center.staffId(), courseId);
    }
}
