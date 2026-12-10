package com.moovpark.moovapp.payment;

import java.util.UUID;

/**
 * Cửa hàng ({@code shop}) cài đặt; {@code payment} gọi khi cổng báo đơn mua đã được trả tiền. Chạy TRONG transaction của việc chốt
 * đơn cổng: lỗi ném ra làm cả IPN (hay đối soát) rollback, đơn cổng còn PENDING và cổng gọi lại sau, nên tiền đã thu không bao giờ
 * mất mã. Phải idempotent: đơn mua đã trả thì không làm gì. Nơi cài đặt PHẢI đối chiếu trung tâm, tiền tệ và số tiền của đơn cổng với đơn mua
 * và từ chối khi lệch (lớp chặn thứ hai sau bước kiểm số tiền với cổng).
 */
public interface CourseOrderSettlement {

    /** @param source nơi báo (IPN, RECONCILE, PAYPAL_RETURN, PAYPAL_WEBHOOK, BANK_FEED), để ghi nhật ký */
    void markPaid(UUID courseOrderId, UUID centerId, String currency, long amountMinor, String source);

    /**
     * Đơn chuyển khoản (BANK_QR) của trung tâm theo mã đơn ngắn (K11: webhook SePay hay Casso). KHOÁ dòng đơn (FOR UPDATE) tới hết transaction của người gọi, để hai giao dịch cùng mã đơn đến song song không cùng thấy đơn chưa trả. Chỉ đơn của {@code centerId}; đơn khác loại hay trung tâm khác thì rỗng.
     * {@code accountNumber} là tài khoản nhận CHỤP lúc tạo đơn (null với đơn tạo trước K2). Đơn quá hạn hay đã huỷ vẫn trả về: tiền đã về thì phải phát mã.
     */
    java.util.Optional<BankTransferOrder> findBankTransfer(UUID centerId, String ref);

    record BankTransferOrder(UUID orderId, String status, String currency, long amountMinor, String accountNumber) {
    }
}
