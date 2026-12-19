package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/** Đăng nhập nhân sự. Token nằm trong cookie HttpOnly, body chỉ trả thông tin hiển thị. */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AuthService auth;
    private final AuthCookies cookies;
    private final CurrentStaff currentStaff;
    private final PasswordService passwords;
    private final InvitationService invitations;
    private final RateLimiter limiter;
    private final ClientIp clientIp;
    private final PlatformSettings settings;

    AuthController(AuthService auth, AuthCookies cookies, CurrentStaff currentStaff, PasswordService passwords,
                   InvitationService invitations, RateLimiter limiter, ClientIp clientIp, PlatformSettings settings) {
        this.settings = settings;
        this.auth = auth;
        this.cookies = cookies;
        this.currentStaff = currentStaff;
        this.passwords = passwords;
        this.invitations = invitations;
        this.limiter = limiter;
        this.clientIp = clientIp;
    }

    // Hạn mức đặt ở đây (không phải trong service): tính cả lượt bị từ chối, và tách khỏi transaction nghiệp vụ.
    private static final Duration HOUR = Duration.ofHours(1);

    /** Cửa sổ đếm của đăng nhập đọc từ setting mỗi lần: Moov admin nới hay siết được mà không cần deploy. */
    private Duration loginWindow() {
        return Duration.ofMinutes(settings.getInt("auth.login_window_minutes"));
    }

    record LoginRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 128) String password) {
    }

    record ForgotPasswordRequest(@NotBlank @Email @Size(max = 254) String email) {

        ForgotPasswordRequest {
            email = email == null ? null : email.trim();
        }
    }

    record SetPasswordRequest(@NotBlank @Size(max = 200) String token, @NotBlank @Size(min = 8, max = 64) String password) {
    }

    /** {@code password} chỉ cần với tài khoản chưa có mật khẩu (giáo viên mới); tài khoản đã có thì bị bỏ qua. */
    record AcceptInviteRequest(@NotBlank @Size(max = 200) String token, @Size(min = 8, max = 64) String password) {
    }

    record StaffProfile(UUID id, String email, String fullName, String locale, String platformRole) {

        static StaffProfile of(StaffUser user) {
            return new StaffProfile(user.getId(), user.getEmail(), user.getFullName(), user.getLocale(), user.getPlatformRole());
        }
    }

    @PostMapping("/login")
    StaffProfile login(@Valid @RequestBody LoginRequest request, HttpServletRequest http, HttpServletResponse response) {
        // Giới hạn theo email chặn dò mật khẩu một tài khoản; theo IP chặn quét nhiều tài khoản.
        limiter.check(RateLimiter.key("login:email", request.email().trim().toLowerCase(Locale.ROOT)), settings.getInt("auth.login_per_email"), loginWindow());
        limiter.check(RateLimiter.key("login:ip", clientIp.of(http)), settings.getInt("auth.login_per_ip"), loginWindow());
        AuthService.Session session = auth.login(request.email(), request.password());
        cookies.write(response, session.accessToken(), session.refreshToken());
        return StaffProfile.of(session.user());
    }

    @PostMapping("/refresh")
    StaffProfile refresh(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = cookies.read(request, AuthCookies.REFRESH)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "Phiên đăng nhập đã hết hạn."));
        try {
            AuthService.Session session = auth.refresh(refreshToken);
            cookies.write(response, session.accessToken(), session.refreshToken());
            return StaffProfile.of(session.user());
        } catch (ApiException e) {
            // Cookie hỏng thì xoá, để trình duyệt không gửi lại mãi.
            cookies.clear(response);
            throw e;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request, HttpServletResponse response) {
        cookies.read(request, AuthCookies.REFRESH).ifPresent(auth::logout);
        cookies.clear(response);
    }

    /** Luôn trả 202, dù email có tài khoản hay không và dù bị giới hạn theo email (không để dò email đã đăng ký). */
    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        limiter.check(RateLimiter.key("forgot:ip", clientIp.of(http)), settings.getInt("auth.forgot_per_ip_per_hour"), HOUR);
        if (limiter.tryAcquire(RateLimiter.key("forgot:email", request.email().trim().toLowerCase(Locale.ROOT)), settings.getInt("auth.forgot_per_email_per_hour"), HOUR)) {
            passwords.requestReset(request.email());
        }
    }

    @PostMapping("/set-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setPassword(@Valid @RequestBody SetPasswordRequest request, HttpServletRequest http) {
        limiter.check(RateLimiter.key("setpw:ip", clientIp.of(http)), settings.getInt("auth.set_password_per_ip_per_hour"), HOUR);
        passwords.setPassword(request.token(), request.password());
    }

    @PostMapping("/accept-invite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void acceptInvite(@Valid @RequestBody AcceptInviteRequest request, HttpServletRequest http) {
        limiter.check(RateLimiter.key("acceptinv:ip", clientIp.of(http)), settings.getInt("auth.accept_invite_per_ip_per_hour"), HOUR);
        invitations.accept(request.token(), request.password());
    }

    @GetMapping("/me")
    StaffProfile me() {
        return StaffProfile.of(auth.requireUser(currentStaff.requireId()));
    }
}
