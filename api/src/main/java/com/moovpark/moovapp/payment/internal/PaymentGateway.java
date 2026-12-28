package com.moovpark.moovapp.payment.internal;

import java.time.Instant;
import java.util.Map;

/**
 * Cổng thanh toán (dịch vụ ngoài đi qua interface, AGENTS.md). Hiện chỉ có VNPAY; PayPal làm sau pilot.
 * Mọi lời gọi ra ngoài có timeout và KHÔNG được gọi trong transaction DB.
 */
interface PaymentGateway {

    /** Kết quả phân loại, cổng nào cũng quy về đây để {@code TopupService} không biết mã riêng của cổng. */
    enum Kind {
        /** Đã trả tiền thành công. */
        SUCCESS,
        /** Cổng báo thất bại (hết hạn, sai OTP ngân hàng...). */
        FAILED,
        /** Khách tự huỷ. */
        CANCELLED,
        /** Chữ ký hoặc dữ liệu không hợp lệ: không tin gì trong đó. */
        INVALID,
        /** Cổng nói không có giao dịch này (khách chưa từng thanh toán). */
        NOT_FOUND,
        /** Hỏi không ra kết quả (lỗi mạng, cổng bận): không đổi gì, hỏi lại sau. */
        INCONCLUSIVE,
        /** PayPal từ chối thẻ khi capture: chắc chắn chưa thu gì, đơn còn chờ và khách chọn thẻ khác trên cùng link. */
        DECLINED
    }

    /**
     * @param orderRef      mã đơn của mình (vnp_TxnRef)
     * @param amountMinor   số tiền cổng báo, đơn vị nhỏ nhất (VNPAY: VND x 100); null nếu cổng không trả
     */
    record Result(Kind kind, String orderRef, String transactionNo, Long amountMinor, String code) {

        static Result of(Kind kind) {
            return new Result(kind, null, null, null, null);
        }
    }

    /**
     * @param amountMinor số tiền theo đơn vị nhỏ nhất đã chụp vào đơn
     * @param description chỉ để hiện ở trang của cổng; cổng tự lọc về ký tự an toàn
     */
    record Checkout(String orderRef, String currency, long amountMinor, String description, String clientIp, String locale,
                    String returnUrl, Instant createdAt, Instant expiresAt) {
        /** Hợp đồng B8 cũ của VNPAY: số VND nguyên, gateway tự nhân 100. */
        Checkout(String orderRef, long amountVnd, String description, String clientIp, String locale, String returnUrl,
                 Instant createdAt, Instant expiresAt) {
            this(orderRef, "VND", amountVnd * 100L, description, clientIp, locale, returnUrl, createdAt, expiresAt);
        }
    }

    /** Đã đủ cấu hình để tạo đơn chưa. */
    boolean configured();

    /** Link để khách chuyển sang trả tiền. */
    String checkoutUrl(Checkout checkout);

    /** Kiểm tra IPN cổng gọi về. Chữ ký sai trả {@link Kind#INVALID}, không ném lỗi. */
    Result verifyIpn(Map<String, String> params);

    /** Hỏi cổng kết cục thật của một đơn (đối soát chủ động). Không bao giờ ném lỗi mạng: trả {@link Kind#INCONCLUSIVE}. */
    Result query(String orderRef, Instant orderCreatedAt);
}
