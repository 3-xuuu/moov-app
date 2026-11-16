package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

/** Đăng nhập bằng OTP và làm mới phiên của học sinh. Cookie do controller đặt: service chỉ trả token. */
@Service
class StudentAuthService {

    /** @param deviceId rỗng nếu tài khoản đã đủ máy: học sinh phải xoá một máy rồi đăng ký lại */
    record Login(StudentAccounts.Account account, String accessToken, String refreshToken, UUID deviceUid, Optional<UUID> deviceId) {
    }

    record Refreshed(String accessToken, String refreshToken) {
    }

    private final OtpService otp;
    private final StudentAccounts accounts;
    private final StudentSessions sessions;
    private final StudentJwt jwt;
    private final DeviceService devices;
    private final TransactionTemplate tx;

    StudentAuthService(OtpService otp, StudentAccounts accounts, StudentSessions sessions, StudentJwt jwt, DeviceService devices,
                       TransactionTemplate tx) {
        this.otp = otp;
        this.accounts = accounts;
        this.sessions = sessions;
        this.jwt = jwt;
        this.devices = devices;
        this.tx = tx;
    }

    /**
     * @param deviceUid uid trong cookie của trình duyệt; rỗng thì sinh mới (lần đầu trình duyệt này gọi tới, mục 4.6)
     */
    Login verifyOtp(Identifier identifier, String code, String locale, Optional<UUID> deviceUid, String userAgent, String clientIp) {
        otp.verify(identifier, code, clientIp);
        UUID uid = deviceUid.orElseGet(UUID::randomUUID);
        return tx.execute(status -> {
            StudentAccounts.Account account = accounts.findOrCreate(identifier, locale);
            if (account.disabled()) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Tài khoản đã bị khoá, hãy liên hệ trung tâm.");
            }
            Optional<UUID> deviceId = devices.register(account.id(), uid, userAgent);
            return new Login(account, jwt.issueAccessToken(account.id()), sessions.issueNewFamily(account.id()), uid, deviceId);
        });
    }

    /** Rỗng nếu refresh token sai, hết hạn, đã dùng, hoặc tài khoản đã bị khoá. */
    /** @see StudentSessions#justRotated */
    boolean justRotated(String rawRefreshToken) {
        return sessions.justRotated(rawRefreshToken);
    }

    Optional<Refreshed> refresh(String rawRefreshToken) {
        return sessions.rotate(rawRefreshToken).flatMap(rotated -> {
            if (accounts.require(rotated.studentId()).disabled()) {
                sessions.revokeFamilyOf(rotated.rawToken());
                return Optional.empty();
            }
            return Optional.of(new Refreshed(jwt.issueAccessToken(rotated.studentId()), rotated.rawToken()));
        });
    }

    void logout(String rawRefreshToken) {
        sessions.revokeFamilyOf(rawRefreshToken);
    }

    StudentAccounts.Account me(UUID studentId) {
        return accounts.require(studentId);
    }
}
