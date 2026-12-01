package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Tên miền riêng của trung tâm (C5), chỉ chủ trung tâm. Trung tâm luôn lấy từ host ({@link CenterAccess}). */
@RestController
@RequestMapping("/api/admin/domain")
class CustomDomainController {

    private final CenterAccess access;
    private final CustomDomainService domains;

    CustomDomainController(CenterAccess access, CustomDomainService domains) {
        this.access = access;
        this.domains = domains;
    }

    /**
     * @param status PENDING (chờ xác minh), VERIFIED (đang chạy) hoặc LAPSED (từng chạy, DNS không còn đúng)
     * @param txtName bản ghi TXT cần đặt, giá trị {@code txtValue}; @param cnameTarget tên mà tên miền con trỏ CNAME tới; @param ips IP để đặt bản ghi A (tên miền gốc)
     * @param apex tên miền gốc (CNAME không đặt được ở gốc)
     */
    record CustomDomainResponse(String host, String status, String txtName, String txtValue, String cnameTarget, List<String> ips, boolean apex, Instant verifiedAt, Instant lastCheckedAt) {

        static CustomDomainResponse of(CustomDomainService.DomainView view) {
            return new CustomDomainResponse(view.host(), view.status(), view.txtName(), view.txtValue(), view.cnameTarget(), view.ips(), view.apex(), view.verifiedAt(), view.lastCheckedAt());
        }
    }

    /** @param enabled tính năng bật ở môi trường này (thiếu IP của VM thì tắt); @param domain null nếu chưa đặt */
    record CustomDomainState(boolean enabled, CustomDomainResponse domain) {
    }

    /** @param txtOk bản ghi TXT đúng token; @param pointsOk tên miền đã phân giải ra IP của VM */
    record CustomDomainCheckResponse(CustomDomainResponse domain, boolean txtOk, boolean pointsOk) {
    }

    record SetCustomDomainRequest(@NotBlank @Size(max = 300) String host) {
    }

    @GetMapping
    CustomDomainState get() {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return new CustomDomainState(domains.enabled(), domains.get(center.centerId()).map(CustomDomainResponse::of).orElse(null));
    }

    @PutMapping
    CustomDomainResponse set(@Valid @RequestBody SetCustomDomainRequest request) {
        return CustomDomainResponse.of(domains.set(access.require(CenterRole.OWNER), request.host()));
    }

    @PostMapping("/check")
    CustomDomainCheckResponse check() {
        CustomDomainService.CheckResult result = domains.check(access.require(CenterRole.OWNER));
        return new CustomDomainCheckResponse(CustomDomainResponse.of(result.domain()), result.txtOk(), result.pointsOk());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove() {
        domains.remove(access.require(CenterRole.OWNER));
    }
}
