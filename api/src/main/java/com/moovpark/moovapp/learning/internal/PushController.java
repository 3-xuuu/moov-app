package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.WebPush;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.function.Supplier;

/**
 * Thông báo đẩy (B26): trình duyệt của em đăng ký và huỷ đăng ký. Như {@link NotificationsController}: chỉ cần đăng nhập, không qua cổng "máy đang học"; học sinh từ
 * token, trung tâm từ host. Không có id học sinh hay trung tâm trong URL hay body. Chỉ trình duyệt của em tự đăng ký cho mình; không có endpoint nào đăng ký hộ.
 */
@RestController
@RequestMapping("/api/student/push")
class PushController {

    /** @param enabled nền tảng có bật web push; @param publicKey khoá VAPID công khai (null khi tắt) */
    record PushConfig(boolean enabled, String publicKey) {
    }

    /** @param subscribed endpoint này đang đăng ký cho chính em này (không phải của em khác dùng chung máy) */
    record PushStatus(boolean subscribed) {
    }

    record Keys(@NotBlank @Size(max = 200) String p256dh, @NotBlank @Size(max = 100) String auth) {
    }

    record SubscribeRequest(@NotBlank @Size(max = 1000) String endpoint, @Valid @jakarta.validation.constraints.NotNull Keys keys) {
    }

    record UnsubscribeRequest(@NotBlank @Size(max = 1000) String endpoint) {
    }

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final WebPush push;

    PushController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, WebPush push) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.push = push;
    }

    @GetMapping
    PushConfig config() {
        var config = push.config();
        return new PushConfig(config.enabled(), config.publicKey());
    }

    /** POST (không phải GET) để endpoint của trình duyệt, vốn là bí mật của đăng ký, không nằm trong URL và log truy cập. */
    @PostMapping("/status")
    PushStatus status(@Valid @RequestBody UnsubscribeRequest request) {
        return new PushStatus(push.owns(student.requireId(), center().id(), request.endpoint()));
    }

    @PutMapping("/subscription")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void subscribe(@Valid @RequestBody SubscribeRequest request) {
        push.subscribe(student.requireId(), center().id(), request.endpoint(), request.keys().p256dh(), request.keys().auth());
    }

    @DeleteMapping("/subscription")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unsubscribe(@Valid @RequestBody UnsubscribeRequest request) {
        push.unsubscribe(student.requireId(), center().id(), request.endpoint());
    }

    private CenterLookup.CenterRef center() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(NOT_FOUND);
    }

    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm.");
}
