package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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

    ActivationController(ActivationService activation, CurrentStudent currentStudent, CurrentTenant tenant, ClientIp clientIp) {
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
