package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chính sách bảo mật của trung tâm cho học sinh (V183). Chủ trung tâm soạn ở `/api/admin/privacy-policy`; ai mở trang của trung tâm cũng đọc được ở endpoint công khai
 * (trung tâm lấy từ host). Tách khỏi `/api/public/centers/current` vì trang nào cũng gọi endpoint đó, còn chữ ở đây dài tới 20.000 ký tự. Không giới hạn tần suất riêng,
 * như `/current`: chỉ đọc một dòng theo slug.
 */
@RestController
class PrivacyPolicyController {

    private final CenterAccess access;
    private final CurrentTenant tenant;
    private final PrivacyPolicyService policies;

    PrivacyPolicyController(CenterAccess access, CurrentTenant tenant, PrivacyPolicyService policies) {
        this.access = access;
        this.tenant = tenant;
        this.policies = policies;
    }

    /** Gửi một trong hai; cả hai trống là gỡ chính sách. Độ dài và định dạng kiểm ở service để có mã lỗi riêng. */
    record UpdatePrivacyPolicyRequest(String url, String text) {
    }

    @GetMapping("/api/public/centers/current/privacy-policy")
    PrivacyPolicyService.PrivacyPolicy publicPrivacyPolicy() {
        return policies.published(tenant.requireCenterSlug());
    }

    @GetMapping("/api/admin/privacy-policy")
    PrivacyPolicyService.PrivacyPolicy getPrivacyPolicy() {
        return policies.get(access.require(CenterRole.OWNER).centerId());
    }

    @PutMapping("/api/admin/privacy-policy")
    PrivacyPolicyService.PrivacyPolicy updatePrivacyPolicy(@RequestBody UpdatePrivacyPolicyRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return policies.update(center, request.url(), request.text());
    }
}
