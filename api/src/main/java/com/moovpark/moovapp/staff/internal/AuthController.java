package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.CurrentStaff;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Đăng nhập nhân sự. Token nằm trong cookie HttpOnly, body chỉ trả thông tin hiển thị. */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AuthService auth;
    private final AuthCookies cookies;
    private final CurrentStaff currentStaff;

    AuthController(AuthService auth, AuthCookies cookies, CurrentStaff currentStaff) {
        this.auth = auth;
        this.cookies = cookies;
        this.currentStaff = currentStaff;
    }

    record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    record StaffProfile(UUID id, String email, String fullName, String locale, String platformRole) {

        static StaffProfile of(StaffUser user) {
            return new StaffProfile(user.getId(), user.getEmail(), user.getFullName(), user.getLocale(), user.getPlatformRole());
        }
    }

    @PostMapping("/login")
    StaffProfile login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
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

    @GetMapping("/me")
    StaffProfile me() {
        return StaffProfile.of(auth.requireUser(currentStaff.requireId()));
    }
}
