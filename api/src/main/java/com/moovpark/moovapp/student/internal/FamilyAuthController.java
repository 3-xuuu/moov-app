package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Chọn và đổi hồ sơ con của gia đình (Nhóm 12, lát F). Các đường dẫn này xác thực bằng cookie phiên gia đình {@code moov_fs} (do OTP cấp), không cần phiên học {@code moov_st}:
 * chúng nằm trong {@code StudentSecurityConfig.publicPaths}. Cookie không có hay hết hạn là 401 {@code FAMILY_SESSION_INVALID} (đăng nhập lại bằng OTP).
 */
@RestController
@RequestMapping("/api/student/auth")
class FamilyAuthController {

    private final FamilyService families;
    private final StudentCookies cookies;
    private final ClientIp clientIp;

    FamilyAuthController(FamilyService families, StudentCookies cookies, ClientIp clientIp) {
        this.families = families;
        this.cookies = cookies;
        this.clientIp = clientIp;
    }

    record Profile(UUID id, String name, String avatar, boolean owner) {
    }

    /** @param pinRequired đổi hồ sơ lúc này phải nhập PIN phụ huynh */
    record Profiles(List<Profile> profiles, boolean pinRequired) {
    }

    record SelectRequest(@Pattern(regexp = "[0-9]{4}") String pin) {
    }

    @GetMapping("/profiles")
    Profiles profiles(HttpServletRequest http) {
        FamilyService.Profiles result = families.profiles(token(http));
        return new Profiles(result.children().stream().map(c -> new Profile(c.id(), c.name(), c.avatar(), c.owner())).toList(), result.pinRequired());
    }

    /** Cấp phiên học cho hồ sơ đã chọn (cùng cookie và hình dạng trả về như {@code /otp/verify}). Quá cửa sổ sau OTP thì cần {@code pin} (403 {@code PIN_REQUIRED}). */
    @PostMapping("/profiles/{studentId}/select")
    StudentAuthController.Session select(@PathVariable UUID studentId, @Valid @RequestBody(required = false) SelectRequest request, HttpServletRequest http, HttpServletResponse response) {
        StudentAuthService.Login login = families.select(token(http), studentId, request == null ? null : request.pin(), cookies.readDevice(http), http.getHeader(HttpHeaders.USER_AGENT), clientIp.of(http));
        cookies.writeSession(response, login.accessToken(), login.refreshToken());
        cookies.writeDevice(response, login.deviceUid());
        StudentAccounts.Account account = login.account();
        return new StudentAuthController.Session(new StudentAuthController.StudentView(account.id(), account.contact(), account.locale()), login.deviceId().isPresent());
    }

    /** "Máy riêng của con": máy này không đổi được sang hồ sơ khác nữa (phiên gia đình bị thu hồi). Luôn 204, kể cả khi không có cookie. */
    @PostMapping("/family/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(HttpServletRequest http, HttpServletResponse response) {
        cookies.read(http, StudentCookies.FAMILY).ifPresent(families::leave);
        cookies.clearFamily(response);
    }

    private String token(HttpServletRequest http) {
        return cookies.read(http, StudentCookies.FAMILY).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "FAMILY_SESSION_INVALID", "Hãy đăng nhập lại bằng email."));
    }
}
