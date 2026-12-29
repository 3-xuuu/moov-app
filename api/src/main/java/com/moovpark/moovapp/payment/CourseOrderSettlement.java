package com.moovpark.moovapp.payment;

import java.time.Instant;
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
     * Khoá dòng đơn mua rồi giữ lại lượt mã giảm giá của nó tới {@code heldUntil} ({@code PromoCodes.reclaim}); đơn không có mã thì luôn được. Gọi
     * TRƯỚC khi thu thêm tiền của đơn. Chạy trong transaction của người gọi (hoặc tự mở).
     *
     * @return false khi mã đã hết lượt: không được thu tiền
     */
    boolean reclaimPromo(UUID courseOrderId, Instant heldUntil);

    /** Như {@link #reclaimPromo} cho một lần capture PayPal ({@code PromoCodes.capture}: chỉ ghi {@code capture_until}). */
    boolean capturePromo(UUID courseOrderId, Instant until);

    /**
     * Đơn chuyển khoản (BANK_QR) của trung tâm theo mã đơn ngắn (K11: webhook SePay hay Casso). KHOÁ dòng đơn (FOR UPDATE) tới hết transaction của người gọi, để hai giao dịch cùng mã đơn đến song song không cùng thấy đơn chưa trả. Chỉ đơn của {@code centerId}; đơn khác loại hay trung tâm khác thì rỗng.
     * {@code accountNumber} là tài khoản nhận CHỤP lúc tạo đơn (null với đơn tạo trước K2). Đơn quá hạn hay đã huỷ vẫn trả về: tiền đã về thì phải phát mã.
     * {@code sellerCancelled}: đơn do NGƯỜI BÁN huỷ; người mua không tạo ra được trạng thái này.
     */
    java.util.Optional<BankTransferOrder> findBankTransfer(UUID centerId, String ref);

    record BankTransferOrder(UUID orderId, String status, String currency, long amountMinor, String accountNumber, boolean sellerCancelled) {
    }
}
