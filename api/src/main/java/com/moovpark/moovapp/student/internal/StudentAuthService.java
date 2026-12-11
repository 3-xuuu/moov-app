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
    record Login(StudentAccounts.Account account, String accessToken, String refreshToken, UUID deviceUid, Optional<UUID> deviceId, String familyToken, java.util.List<FamilyService.Child> profiles) {

        /** Gia đình nhiều con: chưa có phiên học (account và token rỗng), người dùng chọn hồ sơ ở {@link FamilyService#select}. */
        boolean needsPick() {
            return profiles != null;
        }
    }

    record Refreshed(String accessToken, String refreshToken) {
    }

    private final OtpService otp;
    private final StudentAccounts accounts;
    private final StudentSessions sessions;
    private final StudentJwt jwt;
    private final DeviceService devices;
    private final TransactionTemplate tx;
    private final FamilyService families;

    StudentAuthService(OtpService otp, StudentAccounts accounts, StudentSessions sessions, StudentJwt jwt, DeviceService devices,
                       TransactionTemplate tx, FamilyService families) {
        this.families = families;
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
            // Gia đình (Nhóm 12): mỗi lần OTP đúng mở một phiên gia đình để chọn và đổi hồ sơ con. Một con thì vào thẳng như trước; nhiều con thì trả danh sách để chọn.
            UUID familyId = families.ensureFamily(account.id());
            String familyToken = families.startSession(familyId);
            java.util.List<FamilyService.Child> children = families.childrenOf(account.id());
            if (children.size() > 1) {
                return new Login(null, null, null, uid, Optional.empty(), familyToken, children);
            }
            StudentAccounts.Account only = children.isEmpty() || children.get(0).id().equals(account.id()) ? account : accounts.require(children.get(0).id());
            Optional<UUID> deviceId = devices.register(only.id(), uid, userAgent);
            return new Login(only, jwt.issueAccessToken(only.id()), sessions.issueNewFamily(only.id()), uid, deviceId, familyToken, null);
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
