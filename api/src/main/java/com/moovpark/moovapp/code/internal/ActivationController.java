package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.shared.tenant.CurrentTenant;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Học sinh kích hoạt mã ở trung tâm của subdomain đang mở. Học sinh lấy từ token, trung tâm từ host: không có id nào trong
 * body hay đường dẫn.
 */
@RestController
@RequestMapping("/api/student")
class ActivationController {

    private final ActivationService activation;
    private final CurrentStudent currentStudent;
    private final CurrentTenant tenant;
    private final ClientIp clientIp;

    private final StudentSignIn signIn;

    ActivationController(ActivationService activation, CurrentStudent currentStudent, CurrentTenant tenant, ClientIp clientIp, StudentSignIn signIn) {
        this.signIn = signIn;
        this.activation = activation;
        this.currentStudent = currentStudent;
        this.tenant = tenant;
        this.clientIp = clientIp;
    }

    /** @param code chấp nhận cả dạng có gạch và chữ thường: {@code abcd-2345-...} hay {@code ABCD2345...} */
    /**
     * @param confirmRenew học sinh đã thấy "khoá sắp hết hạn, kích hoạt sẽ gia hạn" và bấm xác nhận; không gửi là false: 409 {@code COURSE_ALREADY_ACTIVE}
     *                     (mã chưa bị dùng). Khoá chưa tới lúc gia hạn thì luôn 409 {@code COURSE_ALREADY_OWNED}, xác nhận cũng không dùng được mã
     */
    record ActivateRequest(@NotBlank @Size(max = 40) String code, boolean acceptTerms, boolean confirmRenew) {
    }

    record ChildRegisterRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 32) String password,
                           boolean acceptTerms, @Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    record ChildRegistered(StudentSignIn.Session session, ActivationService.Activated activated) {
    }

    /** Bé không có email tự tạo tài khoản bằng mã thẻ (Nhóm 19), công khai, ở host trung tâm. Cookie phiên chỉ đặt sau khi transaction đã commit. */
    @PostMapping("/auth/register")
    ChildRegistered register(@Valid @RequestBody ChildRegisterRequest request, HttpServletRequest http, HttpServletResponse response) {
        ActivationService.Registration created = activation.register(tenant.requireCenterSlug(), request.code(), request.username(), request.password(),
                request.acceptTerms(), request.locale() == null ? "vi" : request.locale(), clientIp.of(http));
        return new ChildRegistered(signIn.signIn(created.studentId(), http, response), created.activated());
    }

    /** Form kích hoạt cần biết có phải hiện ô tick đồng ý không. */
    @GetMapping("/activation")
    ActivationService.Context context() {
        return activation.context(currentStudent.requireId(), tenant.requireCenterSlug());
    }

    @PostMapping("/activate")
    ActivationService.Activated activate(@Valid @RequestBody ActivateRequest request, HttpServletRequest http) {
        return activation.activate(currentStudent.requireId(), tenant.requireCenterSlug(), request.code(), request.acceptTerms(), request.confirmRenew(), clientIp.of(http));
    }

    @GetMapping("/enrollments")
    List<ActivationService.Enrollment> enrollments() {
        return activation.enrollments(currentStudent.requireId(), tenant.requireCenterSlug());
    }
}
