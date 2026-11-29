package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Mời bạn (B23). Học sinh từ phiên đăng nhập, trung tâm từ host. Chỉ cần đăng nhập (không qua cổng "máy đang học": mở màn mời bạn chưa phải đang học).
 */
@RestController
@RequestMapping("/api/student/referrals")
class ReferralsController {

    /** @param code mã mời của bạn (8 ký tự, không phân biệt hoa thường) lấy từ link {@code /moi/<mã>} */
    record ClaimRequest(@NotBlank @Size(max = 16) String code) {
    }

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final Referrals referrals;

    ReferralsController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, Referrals referrals) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.referrals = referrals;
    }

    /** Mã mời của em, số lượt đã dùng trong tháng và danh sách bạn đã mời (chỉ biệt danh và trạng thái). */
    @GetMapping
    Referrals.ReferralView view() {
        return referrals.view(student.requireId(), centerId());
    }

    /** Dùng mã mời của một bạn: gọi sau khi kích hoạt mã khoá học đầu tiên ở trung tâm. */
    @PostMapping
    Referrals.ReferralClaimView claim(@Valid @RequestBody ClaimRequest body) {
        return referrals.claim(student.requireId(), centerId(), body.code());
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
