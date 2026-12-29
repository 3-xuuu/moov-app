package com.moovpark.moovapp.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Cổng thanh toán RIÊNG của trung tâm cho cửa hàng khoá (Nhóm 11, K10): VNPAY, PayPal, Stripe của chính trung tâm, tiền về thẳng tài khoản của họ.
 * Khác {@link CoursePayments} (cổng của Moov, chỉ cho trung tâm bán lẻ của Moov). Khoá bí mật nằm ở module {@code payment}, mã hoá, không bao giờ ra ngoài
 * module này. Cổng báo đã trả thì {@code payment} gọi {@link CourseOrderSettlement} trong cùng transaction với việc đổi đơn cổng sang PAID.
 */
public interface CenterGateways {

    /** Cổng riêng đã kết nối ĐỦ để nhận tiền, theo thứ tự hiển thị: {@code VNPAY}, {@code PAYPAL}, {@code STRIPE} (Stripe cần cả restricted key và signing secret). */
    Set<String> connected(UUID centerId);

    /** Trong các trung tâm này, trung tâm nào đã kết nối đủ một cổng thu USD (PayPal hay Stripe). Một câu SELECT cho mọi trung tâm. */
    Set<UUID> acceptingUsd(Collection<UUID> centerIds);

    /**
     * Bảo đảm đơn mua có MỘT đơn cổng còn dùng được; gọi lặp không tạo thêm khi đơn đang chờ còn sống. VNPAY và Stripe hết hạn thì đóng đơn cũ và cấp đơn mới
     * (link chết đúng giờ hết hạn). PayPal KHÔNG cấp đơn thứ hai (cùng lý do với cổng Moov: hai link cùng trả được là tính tiền hai lần). Không gọi mạng.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 503 {@code PAYMENT_NOT_CONFIGURED} nếu trung tâm chưa kết nối cổng đó
     */
    void register(CoursePayments.Registration registration);

    /** Link vừa phát còn trả được bao lâu (Stripe đòi tối thiểu 30 phút): cửa hàng giữ lượt mã giảm giá đúng chừng đó. */
    Duration linkLifetime(String provider);

    /**
     * Link để khách sang trả tiền. Gọi NGOÀI transaction (PayPal và Stripe là HTTP ra ngoài). Rỗng nếu đơn cổng không còn chờ trả.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 502 {@code PAYMENT_UNAVAILABLE} nếu cổng không tạo được đơn
     */
    Optional<String> checkoutUrl(UUID courseOrderId, String description, String locale, String clientIp);

    /** Đơn PayPal của đơn mua này đã bị từ chối capture vì mã giảm giá hết lượt: đóng hẳn, không trả được nữa. */
    boolean promoRefused(UUID courseOrderId);

    /** Hạn của link VNPAY hay Stripe đang chờ trả; rỗng với PayPal (không có hạn cứng do ta đặt). */
    Optional<Instant> expiresAt(UUID courseOrderId);
}
