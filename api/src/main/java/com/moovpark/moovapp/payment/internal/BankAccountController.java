package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.payment.VietQrBanks;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Tài khoản nhận tiền của trung tâm cho cửa hàng khoá (K2, Figma V6-07). Chỉ OWNER (đây là nơi tiền của phụ huynh về); trung tâm lấy từ host.
 * {@code gateways}: ba cổng riêng (VNPAY, PayPal, Stripe, K10), đặt ở {@link GatewayAccountController}; không bao giờ có khoá bí mật.
 */
@RestController
@RequestMapping("/api/admin/payment-accounts")
class BankAccountController {

    record BankOption(String code, String name) {
    }

    record PaymentAccounts(BankAccountService.BankAccountView bank, List<BankOption> banks, List<GatewayAccountService.GatewayView> gateways) {
    }

    record SetBankAccount(@NotBlank @Size(max = 16) String bankCode, @NotBlank @Size(max = 40) String accountNumber, @NotBlank @Size(max = 60) String accountName) {
    }

    private final CenterAccess access;
    private final BankAccountService accounts;
    private final GatewayAccountService gateways;

    BankAccountController(CenterAccess access, BankAccountService accounts, GatewayAccountService gateways) {
        this.access = access;
        this.accounts = accounts;
        this.gateways = gateways;
    }

    /** {@code bank} là null khi chưa đặt; {@code banks} là danh sách để chọn; {@code gateways} luôn đủ ba dòng. */
    @GetMapping
    PaymentAccounts get() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return new PaymentAccounts(accounts.view(context.centerId()).orElse(null),
                VietQrBanks.all().stream().map(b -> new BankOption(b.code(), b.name())).toList(), gateways.views(context.centerId()));
    }

    @PutMapping("/bank")
    BankAccountService.BankAccountView setBank(@Valid @RequestBody SetBankAccount body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return accounts.set(context.centerId(), context.staffId(), body.bankCode(), body.accountNumber(), body.accountName());
    }

    @DeleteMapping("/bank")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeBank() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        accounts.remove(context.centerId(), context.staffId());
    }
}
