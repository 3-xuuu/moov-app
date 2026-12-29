package com.moovpark.moovapp.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Thanh toán đơn mua khoá (module {@code shop}) bằng cổng của Moov: VNPAY (VND) hay PayPal (USD). Module {@code payment} giữ đơn
 * cổng ({@code topup_orders}, loại COURSE), IPN, capture và đối soát; cửa hàng giữ đơn mua. Cổng báo đã trả thì {@code payment}
 * gọi {@link CourseOrderSettlement} (cài đặt ở cửa hàng) trong cùng transaction với việc đổi đơn cổng sang PAID.
 */
public interface CoursePayments {

    /** @param amountMinor VND x 100 với VNPAY, cent với PayPal */
    record Registration(UUID centerId, UUID courseOrderId, String provider, String currency, long amountMinor) {
    }

    /** Cổng đã đủ cấu hình để nhận đơn chưa (VNPAY hay PAYPAL). */
    boolean available(String provider);

    /** Link vừa phát còn trả được bao lâu: cửa hàng giữ lượt mã giảm giá đúng chừng đó. */
    Duration linkLifetime(String provider);

    /**
     * Bảo đảm đơn mua có MỘT đơn cổng còn dùng được: gọi lặp không tạo thêm khi đơn cổng đang chờ còn sống. VNPAY hết hạn (link sống 15 phút, chết đúng
     * giờ đó) thì đóng đơn cũ (EXPIRED) và cấp đơn mới. PayPal thì KHÔNG cấp đơn thứ hai (đơn cũ còn duyệt được hàng giờ: hai link cùng trả được là
     * tính tiền hai lần, không có hoàn tiền). Chạy trong transaction của người gọi (hoặc tự mở), không gọi mạng. Người gọi
     * chỉ gọi khi đơn mua còn PENDING và chưa quá hạn.
     */
    void register(Registration registration);

    /**
     * Link để khách sang trả tiền. Gọi NGOÀI transaction (PayPal là HTTP ra ngoài). Rỗng nếu đơn cổng không còn chờ trả
     * (đã trả, quá hạn) hay chưa có.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 502 {@code PAYMENT_UNAVAILABLE} nếu PayPal không tạo được đơn
     */
    Optional<String> checkoutUrl(UUID courseOrderId, String description, String locale, String clientIp);

    /** Đơn PayPal của đơn mua này đã bị từ chối capture vì mã giảm giá hết lượt: đóng hẳn, không trả được nữa. */
    boolean promoRefused(UUID courseOrderId);

    /** Hạn của link VNPAY đang chờ trả, để hiện cho khách; rỗng nếu không có hay là PayPal (không có hạn cứng do ta đặt). */
    Optional<Instant> expiresAt(UUID courseOrderId);
}
