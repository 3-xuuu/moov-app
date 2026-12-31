package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.web.ClientIp;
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

/**
 * Bé đăng nhập bằng tên và quên mật khẩu (Nhóm 19). Công khai ({@code StudentSecurityConfig.publicPaths}). Tên sai dạng không báo riêng: coi như tên không có thật.
 */
@RestController
@RequestMapping("/api/student/auth")
class ChildAuthController {

    private final ChildPasswordService passwords;
    private final ChildSignIn signIn;
    private final ClientIp clientIp;

    ChildAuthController(ChildPasswordService passwords, ChildSignIn signIn, ClientIp clientIp) {
        this.passwords = passwords;
        this.signIn = signIn;
        this.clientIp = clientIp;
    }

    record UsernameLoginRequest(@NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 32) String password) {
    }

    record UsernameForgotRequest(@NotBlank @Size(max = 64) String username, @Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    record UsernameResetRequest(@NotBlank @Size(max = 64) String username, @NotBlank @Pattern(regexp = "[0-9]{6}") String code, @NotBlank @Size(max = 32) String password) {
    }

    @PostMapping("/login")
    StudentSignIn.Session login(@Valid @RequestBody UsernameLoginRequest request, HttpServletRequest http, HttpServletResponse response) {
        return signIn.signIn(passwords.login(request.username(), request.password(), clientIp.of(http)), http, response);
    }

    /** Luôn 202 nếu hợp lệ, dù tên có thật hay bé đã có email bố mẹ hay chưa. */
    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudentAuthController.OtpSent forgot(@Valid @RequestBody UsernameForgotRequest request, HttpServletRequest http) {
        OtpService.Sent sent = passwords.forgot(request.username(), request.locale() == null ? "vi" : request.locale(), clientIp.of(http));
        return new StudentAuthController.OtpSent(sent.resendAfterSeconds(), sent.expiresInSeconds());
    }

    @PostMapping("/password/reset")
    StudentSignIn.Session reset(@Valid @RequestBody UsernameResetRequest request, HttpServletRequest http, HttpServletResponse response) {
        return signIn.signIn(passwords.reset(request.username(), request.code(), request.password(), clientIp.of(http)), http, response);
    }
}
