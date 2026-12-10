package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.payment.BankAccounts;
import com.moovpark.moovapp.payment.VietQrBanks;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tài khoản nhận tiền chuyển khoản của trung tâm (K2). Chủ trung tâm CHỌN ngân hàng từ danh sách VietQR ({@link VietQrBanks}), không tự gõ mã BIN:
 * BIN sai là tiền chuyển nhầm ngân hàng. Số tài khoản không phải bí mật (hiện cho người trả tiền) nên lưu bản rõ; nhật ký chỉ ghi ngân hàng và 4 số cuối.
 */
@Service
class BankAccountService implements BankAccounts {

    private static final Pattern ACCOUNT_NUMBER = Pattern.compile("\\d{6,19}");

    record BankAccountView(String bankCode, String bankName, String accountNumber, String accountName) {
    }

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    BankAccountService(JdbcClient jdbc, AuditLog audit, RateLimiter limiter, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.limiter = limiter;
        this.settings = settings;
    }

    @Override
    public Optional<Account> active(UUID centerId) {
        return jdbc.sql("SELECT bank_code, bank_bin, account_number, account_name FROM center_payment_accounts WHERE center_id = :center AND kind = 'BANK_QR'")
                .param("center", centerId)
                .query((rs, i) -> new Account(rs.getString("bank_code"), VietQrBanks.byCode(rs.getString("bank_code")).map(VietQrBanks.Bank::name).orElse(rs.getString("bank_code")),
                        rs.getString("bank_bin"), rs.getString("account_number"), rs.getString("account_name")))
                .optional();
    }

    Optional<BankAccountView> view(UUID centerId) {
        return active(centerId).map(a -> new BankAccountView(a.bankCode(), a.bankName(), a.accountNumber(), a.accountName()));
    }

    @Transactional
    BankAccountView set(UUID centerId, UUID staffId, String bankCode, String accountNumber, String accountName) {
        VietQrBanks.Bank bank = VietQrBanks.byCode(bankCode == null ? "" : bankCode)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "BANK_INVALID", "Ngân hàng này không có trong danh sách."));
        String number = accountNumber == null ? "" : accountNumber.replaceAll("\\s", "");
        if (!ACCOUNT_NUMBER.matcher(number).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACCOUNT_NUMBER_INVALID", "Số tài khoản gồm 6 đến 19 chữ số.");
        }
        String name = FreeTextPolicy.accept(accountName, 2, 60);
        if (name == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACCOUNT_NAME_INVALID", "Tên chủ tài khoản từ 2 đến 60 ký tự, không có liên kết hay số điện thoại.");
        }
        limiter.check("bank-account:" + centerId, settings.getInt("payment.bank_account_changes_per_hour"), Duration.ofHours(1));
        jdbc.sql("""
                        INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name)
                        VALUES (:center, 'BANK_QR', :code, :bin, :number, :name)
                        ON CONFLICT (center_id, kind) DO UPDATE
                           SET bank_code = EXCLUDED.bank_code, bank_bin = EXCLUDED.bank_bin, account_number = EXCLUDED.account_number,
                               account_name = EXCLUDED.account_name, updated_at = now()""")
                .param("center", centerId).param("code", bank.code()).param("bin", bank.bin()).param("number", number).param("name", name).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "payment.bank_account_set", "center_payment_account", centerId.toString(), details(bank, number));
        return new BankAccountView(bank.code(), bank.name(), number, name);
    }

    @Transactional
    void remove(UUID centerId, UUID staffId) {
        int removed = jdbc.sql("DELETE FROM center_payment_accounts WHERE center_id = :center AND kind = 'BANK_QR'").param("center", centerId).update();
        if (removed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "payment.bank_account_remove", "center_payment_account", centerId.toString(), Map.of());
        }
    }

    private static Map<String, Object> details(VietQrBanks.Bank bank, String number) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bank", bank.code());
        payload.put("last4", number.substring(number.length() - 4));
        return payload;
    }
}
