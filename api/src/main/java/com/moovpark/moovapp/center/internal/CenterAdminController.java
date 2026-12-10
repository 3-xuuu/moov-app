package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Moov admin quản lý trung tâm. Quyền MOOV_ADMIN do SecurityConfig quy định cho cả {@code /api/moov-admin/**}. */
@RestController
@RequestMapping("/api/moov-admin/centers")
class CenterAdminController {

    private final CenterAdminService centers;
    private final CurrentStaff currentStaff;

    CenterAdminController(CenterAdminService centers, CurrentStaff currentStaff) {
        this.centers = centers;
        this.currentStaff = currentStaff;
    }

    record ChangeStatusRequest(
            @NotBlank @Pattern(regexp = "ACTIVE|SUSPENDED|CLOSED") String status,
            @NotBlank @Size(min = 3, max = 500) String reason) {

        ChangeStatusRequest {
            reason = reason == null ? null : reason.trim();
        }
    }

    record StatusResponse(String status) {
    }

    /** @param reason lý do, bắt buộc và vào nhật ký thao tác */
    record ShopCreditExemptRequest(@NotNull Boolean exempt,@NotBlank @Size(min = 3, max = 500) String reason) {

        ShopCreditExemptRequest {
            reason = reason == null ? null : reason.trim();
        }
    }

    record ShopCreditExemptResponse(boolean exempt) {
    }

    /** @param q tìm theo tên hoặc slug (không phân biệt hoa thường) */
    @GetMapping
    PageResponse<CenterAdminService.Summary> search(@RequestParam(required = false) String q,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(required = false) Integer page,
                                                    @RequestParam(required = false) Integer size) {
        return centers.search(q, status, Paging.of(page, size));
    }

    @GetMapping("/{centerId}")
    CenterAdminService.Summary get(@PathVariable UUID centerId) {
        return centers.get(centerId);
    }

    @PatchMapping("/{centerId}/status")
    StatusResponse changeStatus(@PathVariable UUID centerId, @Valid @RequestBody ChangeStatusRequest request) {
        return new StatusResponse(centers.changeStatus(centerId, request.status(), request.reason(), currentStaff.requireId()));
    }

    /** Đặt cờ "trung tâm bán lẻ của Moov": mã tạo từ đơn mua khoá không trừ credit của trung tâm này. */
    @PatchMapping("/{centerId}/shop-credit-exempt")
    ShopCreditExemptResponse setShopCreditExempt(@PathVariable UUID centerId, @Valid @RequestBody ShopCreditExemptRequest request) {
        return new ShopCreditExemptResponse(centers.setShopCreditExempt(centerId, request.exempt(), request.reason(), currentStaff.requireId()));
    }
}
