package com.moovpark.moovapp.quota.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Hạn mức và gói nâng hạn mức của trung tâm (màn Ví &amp; Thanh toán). Trung tâm lấy từ host; chỉ OWNER xem và mua vì gói trừ credit. */
@RestController
@RequestMapping("/api/admin/quotas")
class QuotaController {

    /** @param credits tổng số credit chủ trung tâm đã thấy */
    record QuotaPurchaseRequest(@NotNull UUID requestId, @NotNull QuotaPackService.Kind kind, @NotNull @Positive Integer quantity, @NotNull @Positive Integer credits) {
    }

    private final CenterAccess access;
    private final QuotaPackService packs;

    QuotaController(CenterAccess access, QuotaPackService packs) {
        this.access = access;
        this.packs = packs;
    }

    @GetMapping
    QuotaPackService.QuotaView view() {
        return packs.view(access.require(CenterRole.OWNER).centerId());
    }

    @PostMapping("/purchases")
    QuotaPackService.QuotaView buy(@Valid @RequestBody QuotaPurchaseRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        packs.buy(center.centerId(), center.staffId(), request.requestId(), request.kind(), request.quantity(), request.credits());
        return packs.view(center.centerId());
    }
}
