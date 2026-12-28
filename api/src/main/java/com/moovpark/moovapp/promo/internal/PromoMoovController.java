package com.moovpark.moovapp.promo.internal;

import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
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

/** Mã giảm giá của Moov (nạp code, Kim cương). Quyền vào {@code /api/moov-admin/**} quy định một chỗ ({@code SecurityConfig}). */
@RestController
@RequestMapping("/api/moov-admin/promo-codes")
class PromoMoovController {

    private final PromoAdminService promos;
    private final CurrentStaff currentStaff;

    PromoMoovController(PromoAdminService promos, CurrentStaff currentStaff) {
        this.promos = promos;
        this.currentStaff = currentStaff;
    }

    @GetMapping
    PageResponse<PromoAdminService.PromoView> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return promos.list(null, Paging.of(page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PromoAdminService.PromoView create(@RequestBody PromoAdminService.PromoCreateRequest request) {
        return promos.create(null, currentStaff.requireId(), request);
    }

    @PatchMapping("/{id}")
    PromoAdminService.PromoView update(@PathVariable UUID id, @RequestBody PromoAdminService.PromoUpdateRequest request) {
        return promos.update(null, currentStaff.requireId(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        promos.delete(null, currentStaff.requireId(), id);
    }

    @GetMapping("/{id}/redemptions")
    PageResponse<PromoAdminService.PromoRedemptionView> redemptions(@PathVariable UUID id, @RequestParam(required = false) Integer page,
                                                                    @RequestParam(required = false) Integer size) {
        return promos.redemptions(null, id, Paging.of(page, size));
    }
}
