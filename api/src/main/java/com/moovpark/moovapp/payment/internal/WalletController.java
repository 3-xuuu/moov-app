package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ví &amp; Thanh toán của trung tâm (Figma V5-02, plan mục 4.10): số dư, nạp và dùng trong tháng, mức nạp tối thiểu, sổ
 * credit. Chỉ OWNER, như nạp tiền: đây là tiền của trung tâm. Trung tâm lấy từ host. Đặt ở {@code payment} (không phải
 * {@code credit}) vì cần {@link CenterAccess}, mà {@code center} đã phụ thuộc {@code credit}.
 */
@RestController
@RequestMapping("/api/admin/wallet")
class WalletController {

    private final CenterAccess access;
    private final CreditQuery credits;
    private final WalletService wallet;

    WalletController(CenterAccess access, CreditQuery credits, WalletService wallet) {
        this.access = access;
        this.credits = credits;
        this.wallet = wallet;
    }

    @GetMapping
    CreditQuery.Wallet get() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        // Trung tâm MOOV (kho giáo trình) không dùng credit.
        return credits.wallet(context.centerId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WALLET_NOT_FOUND", "Trung tâm này không có ví credit."));
    }

    /** @param type lọc theo loại dòng; bỏ trống là mọi loại. Giá trị lạ trả 400. */
    @GetMapping("/ledger")
    PageResponse<WalletService.LedgerRow> ledger(@RequestParam(required = false) CreditQuery.EntryType type,
                                                 @RequestParam(required = false) Integer page,
                                                 @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return wallet.ledger(context.centerId(), type, Paging.of(page, size));
    }
}
