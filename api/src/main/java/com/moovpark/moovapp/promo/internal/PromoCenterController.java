package com.moovpark.moovapp.promo.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Mã giảm giá mua khoá của trung tâm. Chỉ OWNER: giảm giá là tiền của trung tâm. Trung tâm lấy từ host. */
@RestController
@RequestMapping("/api/admin/shop/promo-codes")
class PromoCenterController {

    private final CenterAccess access;
    private final PromoAdminService promos;

    PromoCenterController(CenterAccess access, PromoAdminService promos) {
        this.access = access;
        this.promos = promos;
    }

    @GetMapping
    PageResponse<PromoAdminService.PromoView> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return promos.list(owner().centerId(), Paging.of(page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PromoAdminService.PromoView create(@RequestBody PromoAdminService.PromoCreateRequest request) {
        CenterAccess.Context context = owner();
        return promos.create(context.centerId(), context.staffId(), request);
    }

    @PatchMapping("/{id}")
    PromoAdminService.PromoView update(@PathVariable UUID id, @RequestBody PromoAdminService.PromoUpdateRequest request) {
        CenterAccess.Context context = owner();
        return promos.update(context.centerId(), context.staffId(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        CenterAccess.Context context = owner();
        promos.delete(context.centerId(), context.staffId(), id);
    }

    @GetMapping("/{id}/redemptions")
    PageResponse<PromoAdminService.PromoRedemptionView> redemptions(@PathVariable UUID id, @RequestParam(required = false) Integer page,
                                                                    @RequestParam(required = false) Integer size) {
        return promos.redemptions(owner().centerId(), id, Paging.of(page, size));
    }

    /** Trung tâm kho giáo trình của Moov không bán khoá nên không có mã. */
    private CenterAccess.Context owner() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        if ("MOOV".equals(context.kind())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROMO_NOT_FOUND", "Không tìm thấy mã giảm giá.");
        }
        return context;
    }
}
