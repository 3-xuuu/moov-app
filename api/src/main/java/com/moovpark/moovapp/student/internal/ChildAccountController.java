package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentSignIn;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;
import java.util.UUID;

/** Bé đã đăng nhập: đổi mật khẩu và thêm email bố mẹ (Nhóm 19). Học sinh lấy từ token, không có id nào trong body hay đường dẫn. */
@RestController
@RequestMapping("/api/student")
class ChildAccountController {

    private final ChildPasswordService passwords;
    private final ParentEmailService parentEmails;
    private final CurrentStudent currentStudent;
    private final StudentAccounts accounts;
    private final StudentCookies cookies;
    private final DeviceService devices;
    private final ClientIp clientIp;

    ChildAccountController(ChildPasswordService passwords, ParentEmailService parentEmails, CurrentStudent currentStudent, StudentAccounts accounts,
                           StudentCookies cookies, DeviceService devices, ClientIp clientIp) {
        this.passwords = passwords;
        this.parentEmails = parentEmails;
        this.currentStudent = currentStudent;
        this.accounts = accounts;
        this.cookies = cookies;
        this.devices = devices;
        this.clientIp = clientIp;
    }

    record ChangePasswordRequest(@NotBlank @Size(max = 32) String currentPassword, @NotBlank @Size(max = 32) String password) {
    }

    record ParentEmailOtpRequest(@NotBlank @Size(max = 254) String email, @Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    record ParentEmailRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Pattern(regexp = "[0-9]{6}") String code, @NotBlank @Size(max = 32) String password) {
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@Valid @RequestBody ChangePasswordRequest request, HttpServletRequest http, HttpServletResponse response) {
        passwords.change(currentStudent.requireId(), request.currentPassword(), request.password(), clientIp.of(http), response);
    }

    @PostMapping("/parent-email/otp")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudentAuthController.OtpSent parentEmailOtp(@Valid @RequestBody ParentEmailOtpRequest request, HttpServletRequest http) {
        OtpService.Sent sent = parentEmails.requestOtp(currentStudent.requireId(), request.email(), request.locale() == null ? "vi" : request.locale(), clientIp.of(http));
        return new StudentAuthController.OtpSent(sent.resendAfterSeconds(), sent.expiresInSeconds());
    }

    @PostMapping("/parent-email")
    StudentSignIn.Session parentEmail(@Valid @RequestBody ParentEmailRequest request, HttpServletRequest http) {
        UUID me = currentStudent.requireId();
        parentEmails.link(me, request.email(), request.code(), request.password(), clientIp.of(http));
        boolean registered = cookies.readDevice(http).map(uid -> devices.list(me, Optional.of(uid)).currentRegistered()).orElse(false);
        return new StudentSignIn.Session(ChildSignIn.view(accounts.require(me)), registered);
    }
}
