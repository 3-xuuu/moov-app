package com.moovpark.moovapp.aicredit.internal;

import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Doanh thu AI của trung tâm (plan GĐ2 B17, Figma V5-02): phần 20% tiền phụ huynh nạp AI Credit ở app của trung tâm. Chỉ OWNER, vì đây là tiền của trung
 * tâm. Trung tâm lấy từ host ({@link CenterAccess}), không bao giờ từ body, query hay đường dẫn. Trung tâm MOOV (kho giáo trình) không có doanh thu AI: 404.
 */
@RestController
@RequestMapping("/api/admin/ai-revenue")
class AiRevenueCenterController {

    /** @param requestId do giao diện sinh mỗi lần mở form; gửi lại cùng giá trị thì chỉ tính một lần */
    record AiConvertRequest(@Min(1) @Max(10_000_000) int credits, @NotNull UUID requestId) {
    }

    record AiPayoutRequest(@Min(1) @Max(1_000_000_000) long amountVnd,
                         @NotBlank @Size(min = 2, max = 100) @Pattern(regexp = "[\\p{L}\\p{N} .,'&()/-]+") String bankName,
                         @NotBlank @Pattern(regexp = "[0-9A-Za-z]{6,30}") String accountNumber,
                         @NotBlank @Size(min = 2, max = 100) @Pattern(regexp = "[\\p{L}\\p{N} .,'-]+") String accountName,
                         @NotNull UUID requestId) {

        AiPayoutRequest {
            bankName = bankName == null ? null : bankName.trim();
            accountNumber = accountNumber == null ? null : accountNumber.trim();
            accountName = accountName == null ? null : accountName.trim();
        }
    }

    record AiRevenueSummary(long balanceVnd, long earnedVnd, long pendingPayoutVnd, long minPayoutVnd, long vndPerCredit, int sharePercent, PageResponse<AiRevenueService.AiRevenueLedgerRow> ledger) {
    }

    private final CenterAccess access;
    private final AiRevenueService revenue;
    private final PlatformSettings settings;

    AiRevenueCenterController(CenterAccess access, AiRevenueService revenue, PlatformSettings settings) {
        this.access = access;
        this.revenue = revenue;
        this.settings = settings;
    }

    /** Số dư, tổng đã nhận, khoản đang chờ chi trả, các con số quy đổi và một trang sổ (mới nhất trước). */
    @GetMapping
    AiRevenueSummary aiRevenueSummary(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = owner();
        AiRevenueService.Balance balance = revenue.balance(context.centerId());
        return new AiRevenueSummary(balance.balanceVnd(), balance.earnedVnd(), revenue.pendingPayoutVnd(context.centerId()), settings.getInt("ai.payout_min_vnd"),
                settings.getInt("topup.vnd_per_credit"), settings.getInt("ai.center_share_percent"), revenue.ledger(context.centerId(), Paging.of(page, size)));
    }

    /** Đổi {@code credits} credit lấy từ doanh thu AI. 201 nếu vừa đổi, 200 nếu là lần gửi lặp cùng requestId. */
    @PostMapping("/convert")
    ResponseEntity<AiRevenueService.AiConverted> convertAiRevenue(@Valid @RequestBody AiConvertRequest request) {
        CenterAccess.Context context = owner();
        AiRevenueService.AiConverted converted = revenue.convert(context.centerId(), request.credits(), request.requestId(), context.staffId());
        return ResponseEntity.status(converted.created() ? HttpStatus.CREATED : HttpStatus.OK).body(converted);
    }

    /** Xin Moov chuyển khoản: trừ ngay khỏi số dư, chờ Moov. */
    @PostMapping("/payouts")
    ResponseEntity<AiRevenueService.PayoutView> requestAiPayout(@Valid @RequestBody AiPayoutRequest request) {
        CenterAccess.Context context = owner();
        AiRevenueService.PayoutView view = revenue.requestPayout(context.centerId(), request.amountVnd(),
                new AiRevenueService.BankInfo(request.bankName(), request.accountNumber(), request.accountName()), request.requestId(), context.staffId());
        return ResponseEntity.status(HttpStatus.CREATED).body(view);
    }

    /** Các yêu cầu chi trả của trung tâm (số tài khoản đã che). */
    @GetMapping("/payouts")
    PageResponse<AiRevenueService.PayoutView> aiPayoutsOfCenter(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return revenue.payoutsOf(owner().centerId(), Paging.of(page, size));
    }

    private CenterAccess.Context owner() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        if (!"CENTER".equals(context.kind())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "AI_REVENUE_NOT_FOUND", "Trung tâm này không có doanh thu AI.");
        }
        return context;
    }
}
