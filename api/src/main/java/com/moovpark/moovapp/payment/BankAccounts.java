package com.moovpark.moovapp.payment;

import java.util.Optional;
import java.util.UUID;

/**
 * Tài khoản ngân hàng nhận tiền chuyển khoản (VietQR) của trung tâm, cho cửa hàng khoá (module {@code shop}, Nhóm 11, K2). Thông tin công khai:
 * người mua thấy nó ở trang thanh toán.
 */
public interface BankAccounts {

    /** @param bankCode mã ngắn của VietQR; @param bin mã NAPAS 6 số, nằm trong mã QR */
    record Account(String bankCode, String bankName, String bin, String accountNumber, String accountName) {
    }

    /** Tài khoản đang dùng của trung tâm; rỗng nếu chưa đặt (cửa hàng không nhận đơn chuyển khoản). */
    Optional<Account> active(UUID centerId);
}
