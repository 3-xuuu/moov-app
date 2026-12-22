package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Giọng đọc AI của khoá ở Studio (Nhóm 11, K8; trả phí từ V147). Trung tâm lấy từ host; khoá của trung tâm khác là 404 như khoá không tồn tại. Giáo viên xem được trạng thái, giá và bấm "Dựng lại"
 * khi ký tự dư đủ trả; chỉ OWNER bật, tắt và trả credit.
 */
@RestController
@RequestMapping("/api/admin/ai/read-aloud/courses")
class ReadAloudStatusController {

    record VoiceSettingsRequest(@NotNull Boolean enabled, @Size(max = 20) List<@NotNull @Size(max = 16) String> languages) {
    }

    /** @param credits số credit chủ trung tâm đã thấy ở báo giá; @param renew tạo lại cả đoạn còn giọng cũ */
    record VoiceOrderRequest(@NotNull UUID requestId, @NotNull @PositiveOrZero Integer credits, boolean renew) {
    }

    private final CenterAccess access;
    private final ReadAloudJobs jobs;

    ReadAloudStatusController(CenterAccess access, ReadAloudJobs jobs) {
        this.access = access;
        this.jobs = jobs;
    }

    @GetMapping("/{courseId}")
    ReadAloudJobs.VoiceStatus status(@PathVariable UUID courseId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return jobs.status(center.centerId(), courseId, center.role() == CenterRole.OWNER);
    }

    /** Tạo phần còn thiếu của bản xuất bản mới nhất bằng ký tự dư (202). Không bao giờ trừ credit. */
    @PostMapping("/{courseId}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ReadAloudJobs.VoiceStatus rebuild(@PathVariable UUID courseId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return jobs.rebuild(center.centerId(), center.staffId(), courseId, center.role() == CenterRole.OWNER);
    }

    @PutMapping("/{courseId}/settings")
    ReadAloudJobs.VoiceStatus configure(@PathVariable UUID courseId, @Valid @RequestBody VoiceSettingsRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return jobs.configure(center.centerId(), center.staffId(), courseId, request.enabled(), request.languages());
    }

    /** Xác nhận giá và trả credit (202). */
    @PostMapping("/{courseId}/orders")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ReadAloudJobs.VoiceStatus confirm(@PathVariable UUID courseId, @Valid @RequestBody VoiceOrderRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return jobs.confirm(center.centerId(), center.staffId(), courseId, request.requestId(), request.credits(), request.renew());
    }
}
