package com.moovpark.moovapp.payment.internal;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Dựng và ký dữ liệu giống VNPAY gửi về, bằng khoá test ({@code moovapp.vnpay.hash-secret} trong application.properties). */
final class VnPayTestSupport {

    static final String TMN = "TESTTMN1";
    static final String SECRET = "test-only-vnpay-hash-secret";

    private VnPayTestSupport() {
    }

    /** Mã đơn gửi VNPAY: uuid không gạch. */
    static String ref(UUID orderId) {
        return orderId.toString().replace("-", "");
    }

    /** IPN thành công đúng số tiền (VND). */
    static Map<String, String> success(UUID orderId, long amountVnd) {
        return signed(orderId, amountVnd * 100L, "00", "00");
    }

    static Map<String, String> signed(UUID orderId, long amountMinor, String responseCode, String transactionStatus) {
        Map<String, String> params = new HashMap<>();
        params.put("vnp_TmnCode", TMN);
        params.put("vnp_Amount", String.valueOf(amountMinor));
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_OrderInfo", "Nap credit");
        params.put("vnp_PayDate", "20261111101500");
        params.put("vnp_ResponseCode", responseCode);
        params.put("vnp_TransactionNo", "14" + Math.abs(orderId.getLeastSignificantBits() % 1_000_000));
        params.put("vnp_TransactionStatus", transactionStatus);
        params.put("vnp_TxnRef", ref(orderId));
        return sign(params);
    }

    /** Thêm vnp_SecureHash đúng cách VNPAY ký (cùng thuật toán với {@link VnPayLibrary#validate}). */
    static Map<String, String> sign(Map<String, String> params) {
        Map<String, String> copy = new HashMap<>(params);
        String query = VnPayLibrary.signedQuery(copy, SECRET);
        copy.put("vnp_SecureHash", query.substring(query.indexOf("vnp_SecureHash=") + "vnp_SecureHash=".length()));
        return copy;
    }
}
