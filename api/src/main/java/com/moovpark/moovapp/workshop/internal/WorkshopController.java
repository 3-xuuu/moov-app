package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.ParentSettings;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Xưởng App phía học sinh (B28). Như {@code NotificationsController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (chạy thử trên máy thứ hai không giành chỗ). Học sinh từ
 * token, trung tâm từ host; không có id học sinh hay trung tâm trong URL hay body.
 */
@RestController
@RequestMapping("/api/student")
class WorkshopController {

    /** @param version version em đang sửa (0 khi chưa lưu lần nào); @param design {@code {components: [...]}}; @param blocks danh sách khối cấp cao */
    record AppProjectSaveRequest(@Min(0) int version, @NotNull JsonNode design, @NotNull JsonNode blocks) {
    }

    record AppProjectSaved(int version) {
    }

    private final WorkshopService service;
    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ParentSettings parentSettings;

    WorkshopController(WorkshopService service, CurrentStudent student, CurrentTenant tenant, CenterLookup centers, ParentSettings parentSettings) {
        this.parentSettings = parentSettings;
        this.service = service;
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
    }

    record SensorStatus(boolean enabled) {
    }

    /** Phụ huynh đã bật cảm biến cho em chưa (K9a). Chỉ là công tắc đồng ý: dữ liệu cảm biến chạy ở máy em, không gửi về server. */
    @GetMapping("/workshop/sensors")
    SensorStatus sensors() {
        return new SensorStatus(parentSettings.sensorsEnabled(student.requireId()));
    }

    @GetMapping("/courses/{courseId}/activities/{activityId}/project")
    WorkshopService.AppProjectView get(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        return service.get(student.requireId(), centerId(), courseId, activityId);
    }

    @PutMapping("/courses/{courseId}/activities/{activityId}/project")
    AppProjectSaved save(@PathVariable UUID courseId, @PathVariable UUID activityId, @Valid @RequestBody AppProjectSaveRequest body) {
        return new AppProjectSaved(service.save(student.requireId(), centerId(), courseId, activityId, body.version(), body.design(), body.blocks()));
    }

    @PostMapping("/courses/{courseId}/activities/{activityId}/preview-codes")
    WorkshopService.AppPreviewCodeView createCode(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        return service.createCode(student.requireId(), centerId(), courseId, activityId);
    }

    /**
     * Luồng SSE của máy chạy thử: sự kiện {@code state} mang dự án đầy đủ (kết nối lại nhận ngay bản mới nhất). Máy này phải đăng nhập cùng tài khoản; mã sai, hết hạn hay của em
     * khác là 404.
     */
    @GetMapping(path = "/app-preview/{code}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(HttpServletResponse response, @PathVariable String code) {
        // Không để proxy hay trình duyệt giữ đệm hay nén luồng (như luồng của Đấu trường).
        response.setHeader("Cache-Control", "no-store, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return service.subscribe(student.requireId(), centerId(), code);
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(NOT_FOUND).id();
    }

    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.");
}
