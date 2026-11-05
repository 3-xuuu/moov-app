package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Không đánh dấu {@code @Transactional}: so mật khẩu bằng BCrypt mất khoảng 100ms, không giữ kết nối DB trong lúc đó.
 * Từng bước ghi DB (cấp, xoay refresh token) tự có transaction riêng ở {@link RefreshTokenService}.
 */
@Service
class AuthService {

    private final StaffUserRepository staff;
    private final RefreshTokenService refreshTokens;
    private final JwtService jwt;
    private final PasswordEncoder encoder;

    /** Hash giả để so khi email không tồn tại: thời gian trả lời không tiết lộ email có trong hệ thống hay không. */
    private final String dummyHash;

    AuthService(StaffUserRepository staff, RefreshTokenService refreshTokens, JwtService jwt, PasswordEncoder encoder) {
        this.staff = staff;
        this.refreshTokens = refreshTokens;
        this.jwt = jwt;
        this.encoder = encoder;
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    record Session(StaffUser user, String accessToken, String refreshToken) {
    }

    Session login(String email, String password) {
        Optional<StaffUser> found = staff.findByEmail(email.trim().toLowerCase(Locale.ROOT));
        // Không có tài khoản, hoặc chưa đặt mật khẩu: vẫn so một hash giả rồi trả cùng lỗi.
        String hash = found.map(StaffUser::getPasswordHash).orElse(dummyHash);
        boolean matches = encoder.matches(password, hash);
        if (found.isEmpty() || found.get().getPasswordHash() == null || !matches) {
            throw invalidCredentials();
        }
        StaffUser user = found.get();
        if (user.isDisabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Tài khoản đã bị khoá.");
        }
        if (!user.isEmailVerified()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED", "Email chưa được xác minh.");
        }
        RefreshTokenService.Issued refresh = refreshTokens.issueNewFamily(user.getId());
        return new Session(user, jwt.issueAccessToken(user.getId(), refresh.familyId()), refresh.rawToken());
    }

    Session refresh(String rawRefreshToken) {
        RefreshTokenService.Rotated rotated = refreshTokens.rotate(rawRefreshToken).orElseThrow(AuthService::invalidRefresh);
        StaffUser user = staff.findById(rotated.staffUserId()).orElse(null);
        if (user == null || user.isDisabled()) {
            // Bị khoá sau khi đăng nhập: thu hồi luôn token vừa cấp.
            refreshTokens.revokeFamilyOf(rotated.rawToken());
            throw invalidRefresh();
        }
        return new Session(user, jwt.issueAccessToken(user.getId(), rotated.familyId()), rotated.rawToken());
    }

    void logout(String rawRefreshToken) {
        refreshTokens.revokeFamilyOf(rawRefreshToken);
    }

    StaffUser requireUser(UUID id) {
        return staff.findById(id)
                .filter(user -> !user.isDisabled())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập."));
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng.");
    }

    private static ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "Phiên đăng nhập đã hết hạn.");
    }
}
