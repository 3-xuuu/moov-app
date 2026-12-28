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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;
import java.util.UUID;

/** Đăng nhập học sinh bằng SĐT hoặc email và OTP (plan mục 4.5). Token chỉ nằm trong cookie HttpOnly, không có trong body. */
@RestController
@RequestMapping("/api/student/auth")
class StudentAuthController {

    private final OtpService otp;
    private final StudentAuthService auth;
    private final StudentCookies cookies;
    private final CurrentStudent currentStudent;
    private final DeviceService devices;
    private final ClientIp clientIp;
    private final FamilyService families;

    StudentAuthController(OtpService otp, StudentAuthService auth, StudentCookies cookies, CurrentStudent currentStudent,
                          DeviceService devices, ClientIp clientIp, FamilyService families) {
        this.families = families;
        this.otp = otp;
        this.auth = auth;
        this.cookies = cookies;
        this.currentStudent = currentStudent;
        this.devices = devices;
        this.clientIp = clientIp;
    }

    record OtpRequest(@NotBlank @Size(max = 254) String identifier, @Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    record VerifyRequest(@NotBlank @Size(max = 254) String identifier, @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
                         @Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    record OtpSent(int resendAfterSeconds, int expiresInSeconds) {
    }

    /** @param deviceRegistered false nếu tài khoản đã đủ máy: app hiện danh sách để xoá một máy rồi {@code POST /devices/current} */
    record Session(StudentView student, boolean deviceRegistered, java.util.List<ProfileView> profiles) {

        Session(StudentView student, boolean deviceRegistered) {
            this(student, deviceRegistered, null);
        }
    }

    /** Hồ sơ con để chọn sau OTP (gia đình nhiều con): {@code student} rỗng và chưa có phiên học. */
    record ProfileView(UUID id, String name, String avatar) {
    }

    record StudentView(UUID id, String contact, String locale) {
    }

    /** Luôn 202 nếu hợp lệ, dù SĐT hay email đã có tài khoản hay chưa. */
    @PostMapping("/otp")
    @ResponseStatus(HttpStatus.ACCEPTED)
    OtpSent requestOtp(@Valid @RequestBody OtpRequest request, HttpServletRequest http) {
        Identifier identifier = parse(request.identifier());
        OtpService.Sent sent = otp.request(identifier, request.locale() == null ? "vi" : request.locale(), clientIp.of(http));
        return new OtpSent(sent.resendAfterSeconds(), sent.expiresInSeconds());
    }

    @PostMapping("/otp/verify")
    Session verify(@Valid @RequestBody VerifyRequest request, HttpServletRequest http, HttpServletResponse response) {
        StudentAuthService.Login login = auth.verifyOtp(parse(request.identifier()), request.code(),
                request.locale() == null ? "vi" : request.locale(), cookies.readDevice(http), http.getHeader(HttpHeaders.USER_AGENT), clientIp.of(http));
        // Phiên gia đình cũ của trình duyệt này (nếu có) hết hiệu lực khi có phiên mới: bảng không phình và cookie cũ bị chép không dùng được.
        cookies.read(http, StudentCookies.FAMILY).ifPresent(families::leave);
        cookies.writeFamily(response, login.familyToken(), families.sessionTtl());
        cookies.writeDevice(response, login.deviceUid());
        if (login.needsPick()) {
            // Nhiều con: chưa cấp phiên học, nhưng xoá phiên học cũ còn sót của trình duyệt này (không để hồ sơ trước tiếp tục đăng nhập).
            cookies.clearSession(response);
            return new Session(null, false, login.profiles().stream().map(c -> new ProfileView(c.id(), c.name(), c.avatar())).toList());
        }
        cookies.writeSession(response, login.accessToken(), login.refreshToken());
        return new Session(view(login.account()), login.deviceId().isPresent());
    }

    /** 204 và cookie mới; 401 {@code UNAUTHENTICATED} (cookie bị xoá) nếu phiên không còn hiệu lực. */
    @PostMapping("/refresh")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void refresh(HttpServletRequest http, HttpServletResponse response) {
        Optional<String> raw = cookies.read(http, StudentCookies.REFRESH);
        Optional<StudentAuthService.Refreshed> refreshed = raw.flatMap(auth::refresh);
        if (refreshed.isEmpty()) {
            if (raw.isPresent() && auth.justRotated(raw.get())) {
                // Yêu cầu làm mới song song vừa đổi token này và đã đặt cặp mới: không đặt, không xoá cookie nào (204). Client thử
                // lại yêu cầu gốc bằng cookie hiện có. Không lộ gì: không có Set-Cookie, kẻ chép token cũ chẳng nhận được token mới.
                return;
            }
            cookies.clearSession(response);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập.");
        }
        cookies.writeSession(response, refreshed.get().accessToken(), refreshed.get().refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest http, HttpServletResponse response) {
        cookies.read(http, StudentCookies.REFRESH).ifPresent(auth::logout);
        // Đăng xuất là hết: phiên gia đình cũng bị thu hồi, không để người dùng máy sau đổi sang hồ sơ của anh chị em chỉ bằng cookie còn sót.
        cookies.read(http, StudentCookies.FAMILY).ifPresent(families::leave);
        cookies.clearSession(response);
        cookies.clearFamily(response);
    }

    @GetMapping("/me")
    Session me(HttpServletRequest http) {
        UUID id = currentStudent.requireId();
        boolean registered = cookies.readDevice(http).map(uid -> devices.list(id, Optional.of(uid)).currentRegistered()).orElse(false);
        return new Session(view(auth.me(id)), registered);
    }

    private static StudentView view(StudentAccounts.Account account) {
        return new StudentView(account.id(), account.contact(), account.locale());
    }

    /** Chỉ nhận email (plan GĐ2, Lát 0). Không có "@" thì coi là em gõ SĐT: báo riêng để giao diện nhắc dùng email. */
    private static Identifier parse(String raw) {
        if (!raw.contains("@")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMAIL_REQUIRED", "Hãy đăng nhập bằng email.");
        }
        return Identifier.parseEmail(raw).orElseThrow(() ->
                new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER", "Email không hợp lệ."));
    }
}
