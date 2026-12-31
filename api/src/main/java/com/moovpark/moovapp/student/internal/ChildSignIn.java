package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.StudentSignIn;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Mở phiên cho bé vào bằng tên đăng nhập (Nhóm 19): dùng chung cho đăng nhập, đặt lại mật khẩu và tạo tài khoản bằng mã thẻ. */
@Service
class ChildSignIn implements StudentSignIn {

    private final ChildLogins logins;
    private final StudentAccounts accounts;
    private final StudentSessions sessions;
    private final StudentJwt jwt;
    private final DeviceService devices;
    private final FamilyService families;
    private final StudentCookies cookies;
    private final TransactionTemplate tx;

    ChildSignIn(ChildLogins logins, StudentAccounts accounts, StudentSessions sessions, StudentJwt jwt, DeviceService devices, FamilyService families,
                StudentCookies cookies, TransactionTemplate tx) {
        this.logins = logins;
        this.accounts = accounts;
        this.sessions = sessions;
        this.jwt = jwt;
        this.devices = devices;
        this.families = families;
        this.cookies = cookies;
        this.tx = tx;
    }

    static StudentView view(StudentAccounts.Account account) {
        return new StudentView(account.id(), account.contact(), account.locale(), account.username(), account.mustChangePassword(), account.hasParentEmail());
    }

    static ApiException disabled() {
        return new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Tài khoản đã bị khoá, hãy liên hệ trung tâm.");
    }

    static void requireUsername(String username) {
        if (!ChildLoginPolicy.isValidUsername(ChildLoginPolicy.normalize(username))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "USERNAME_INVALID", "Tên đăng nhập gồm 4 đến 20 chữ không dấu và số, bắt đầu bằng chữ, không chứa số điện thoại.");
        }
    }

    static void requirePassword(String password) {
        if (!ChildLoginPolicy.isStrongPassword(password)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_WEAK", "Mật khẩu gồm đúng 6 số và không được quá dễ đoán.");
        }
    }

    @Override
    public void requireValidCredentials(String username, String password) {
        requireUsername(username);
        requirePassword(password);
    }

    @Override
    public <T> T limitTakenUsernames(String clientIp, Supplier<T> action) {
        return logins.limitTaken(clientIp, action);
    }

    @Override
    public UUID createAccount(String username, String password, String locale, UUID centerId) {
        return logins.create(username, password, locale, centerId);
    }

    @Override
    public Session signIn(UUID studentId, HttpServletRequest request, HttpServletResponse response) {
        return open(studentId, () -> { }, request, response);
    }

    /** Vào bằng mật khẩu vừa so: đăng ký máy và cấp phiên chỉ khi mật khẩu đó chưa bị đặt lại, cùng một transaction. */
    Session signIn(ChildLogins.Verified verified, HttpServletRequest request, HttpServletResponse response) {
        return open(verified.studentId(), () -> logins.lockUnchanged(verified.studentId(), verified.version()), request, response);
    }

    private Session open(UUID studentId, Runnable guard, HttpServletRequest request, HttpServletResponse response) {
        UUID uid = cookies.readDevice(request).orElseGet(UUID::randomUUID);
        record Opened(StudentAccounts.Account account, Optional<UUID> deviceId, String refreshToken) {
        }
        Opened opened = tx.execute(status -> {
            guard.run();
            return new Opened(accounts.require(studentId), devices.register(studentId, uid, request.getHeader(HttpHeaders.USER_AGENT)), issue(studentId));
        });
        // Máy ở lớp có thể còn phiên gia đình của nhà khác: thu hồi và xoá, và KHÔNG mở phiên gia đình mới (chỉ OTP của phụ huynh mới mở được). Phiên phụ huynh thì chỉ xoá cookie: moov_pm chỉ đi kèm
        // /api/student/parent nên không đọc được ở đây; dòng còn lại vô hại vì nó chỉ dùng được cùng phiên học của đúng em đó, và tự hết hạn.
        cookies.read(request, StudentCookies.FAMILY).ifPresent(families::leave);
        cookies.clearFamily(response);
        cookies.clearParent(response);
        writeSession(studentId, opened.refreshToken(), response);
        cookies.writeDevice(response, uid);
        return new Session(view(opened.account()), opened.deviceId().isPresent());
    }

    /**
     * Phiên học mới (family mới) cho trình duyệt đang gọi, cũng là cách giữ phiên đang dùng sau khi thu hồi mọi phiên của bé. Gọi trong CÙNG transaction với câu thu hồi: tab khác làm mới đúng lúc đó
     * nhìn thấy "đã có phiên mới" và không xoá cookie ({@code StudentSessions#justRotated}).
     *
     * @return refresh token; đặt cookie bằng {@link #writeSession} sau khi commit
     */
    String issue(UUID studentId) {
        return sessions.issueNewFamily(studentId);
    }

    void writeSession(UUID studentId, String refreshToken, HttpServletResponse response) {
        cookies.writeSession(response, jwt.issueAccessToken(studentId), refreshToken);
    }
}
