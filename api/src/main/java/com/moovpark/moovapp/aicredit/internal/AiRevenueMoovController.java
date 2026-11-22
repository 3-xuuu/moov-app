package com.moovpark.moovapp.aicredit.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

/**
 * Doanh thu AI và chi trả cho Moov admin (plan GĐ2 B17, Figma V6-08, V6-11). Quyền MOOV_ADMIN do {@code SecurityConfig} quy định (một chỗ), controller không
 * tự kiểm tra lại. Không có id trung tâm nào lấy từ body để phân quyền: đây là khu của Moov, thấy mọi trung tâm.
 */
@RestController
@RequestMapping("/api/moov-admin")
class AiRevenueMoovController {

    /** Tháng theo giờ Việt Nam như tổng quan Moov admin. */
    private static final ZoneId PLATFORM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    record AiPayoutNote(@Size(max = 500) String note) {
    }

    /** Lý do bắt buộc: trung tâm thấy lý do khi bị từ chối. */
    record AiPayoutRejection(@NotBlank @Size(min = 3, max = 500) String reason) {

        AiPayoutRejection {
            reason = reason == null ? null : reason.trim();
        }
    }

    /** @param centerName tên trung tâm do trung tâm tự đặt (không xác minh), dùng để nhận ra người nhận tiền cùng thông tin ngân hàng */
    record AiPayoutRow(AiRevenueService.PayoutView payout, String centerSlug, String centerName) {
    }

    private final AiRevenueService revenue;
    private final CurrentStaff currentStaff;

    AiRevenueMoovController(AiRevenueService revenue, CurrentStaff currentStaff) {
        this.revenue = revenue;
        this.currentStaff = currentStaff;
    }

    /** Doanh thu AI theo tháng (tổng thu, phần trung tâm 20%, phần Moov 80%), tổng số dư doanh thu của các trung tâm và khoản đang chờ chi trả. */
    @GetMapping("/ai-revenue")
    AiRevenueService.MoovAiSummary moovAiRevenueSummary(@RequestParam(required = false) Integer months) {
        int count = months == null ? 6 : Math.min(Math.max(months, 1), 24);
        return revenue.moovSummary(PLATFORM_ZONE, count);
    }

    @GetMapping("/ai-payouts")
    PageResponse<AiPayoutRow> moovAiPayouts(@RequestParam(required = false) String status, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        PageResponse<AiRevenueService.PayoutView> result = revenue.payouts(status, Paging.of(page, size));
        Map<UUID, CenterLookup.Brand> brands = revenue.brands(result.items());
        return new PageResponse<>(result.items().stream().map(p -> {
            CenterLookup.Brand brand = brands.get(p.centerId());
            return new AiPayoutRow(p, brand == null ? null : brand.slug(), brand == null ? null : brand.name());
        }).toList(), result.page(), result.size(), result.total());
    }

    /** Đã chuyển khoản. */
    @PostMapping("/ai-payouts/{id}/paid")
    AiRevenueService.PayoutView markAiPayoutPaid(@PathVariable UUID id, @Valid @RequestBody(required = false) AiPayoutNote request) {
        return revenue.markPaid(id, currentStaff.requireId(), request == null ? null : request.note());
    }

    /** Từ chối: hoàn lại số dư doanh thu của trung tâm. */
    @PostMapping("/ai-payouts/{id}/reject")
    AiRevenueService.PayoutView rejectAiPayout(@PathVariable UUID id, @Valid @RequestBody AiPayoutRejection request) {
        return revenue.reject(id, currentStaff.requireId(), request.reason());
    }
}
