package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * PIN và khoá chế độ phụ huynh (plan GĐ2 B16). Chỉ cần đăng nhập (chain học sinh): đây là các cổng VÀO chế độ phụ huynh nên không thể đòi đã mở
 * khoá. Các endpoint cần mở khoá (tổng quan, cài đặt) ở module {@code family}, gọi {@code ParentMode.requireUnlocked}.
 */
@RestController
@RequestMapping("/api/student/parent")
class ParentModeController {

    record ParentPinOtpRequest(@Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    record SetPinRequest(@NotBlank @Size(max = 10) String code, @NotBlank @Size(max = 10) String pin) {
    }

    record UnlockRequest(@NotBlank @Size(max = 10) String pin) {
    }

    record ParentPinOtpSent(int resendAfterSeconds, int expiresInSeconds) {
    }

    record UnlockResult(Instant expiresAt) {
    }

    private final ParentPinService pins;
    private final CurrentStudent student;
    private final StudentCookies cookies;
    private final ClientIp clientIp;

    ParentModeController(ParentPinService pins, CurrentStudent student, StudentCookies cookies, ClientIp clientIp) {
        this.pins = pins;
        this.student = student;
        this.cookies = cookies;
        this.clientIp = clientIp;
    }

    /** Đã đặt PIN chưa, đang mở khoá không, bị khoá tới lúc nào, có phải đặt lại bằng OTP không, email che nơi OTP sẽ được gửi. */
    @GetMapping("/status")
    ParentPinService.ParentPinStatus parentStatus(HttpServletRequest http) {
        return pins.status(student.requireId(), http);
    }

    /** Gửi OTP đặt hoặc đặt lại PIN tới email tài khoản. */
    @PostMapping("/pin/otp")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ParentPinOtpSent requestParentPinOtp(@Valid @RequestBody(required = false) ParentPinOtpRequest request, HttpServletRequest http) {
        OtpService.Sent sent = pins.requestOtp(student.requireId(), request == null || request.locale() == null ? "vi" : request.locale(), clientIp.of(http));
        return new ParentPinOtpSent(sent.resendAfterSeconds(), sent.expiresInSeconds());
    }

    /** Đặt hoặc đặt lại PIN sau khi nhập OTP. Thu hồi mọi phiên phụ huynh. */
    @PostMapping("/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setParentPin(@Valid @RequestBody SetPinRequest request, HttpServletRequest http, HttpServletResponse response) {
        pins.setPin(student.requireId(), request.code(), request.pin(), clientIp.of(http));
        cookies.clearParent(response);
    }

    /** Mở khoá bằng PIN: đặt cookie {@code moov_pm} (HttpOnly) gắn với máy này. */
    @PostMapping("/unlock")
    UnlockResult unlockParentMode(@Valid @RequestBody UnlockRequest request, HttpServletRequest http, HttpServletResponse response) {
        UUID deviceUid = cookies.readDevice(http)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "DEVICE_NOT_REGISTERED", "Thiết bị này chưa được đăng ký."));
        ParentPinService.Unlocked unlocked = pins.unlock(student.requireId(), deviceUid, request.pin(), clientIp.of(http));
        cookies.writeParent(response, unlocked.token(), unlocked.ttl());
        return new UnlockResult(unlocked.expiresAt());
    }

    /** Khoá lại. */
    @PostMapping("/lock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void lockParentMode(HttpServletRequest http, HttpServletResponse response) {
        pins.lock(student.requireId(), http);
        cookies.clearParent(response);
    }
}
