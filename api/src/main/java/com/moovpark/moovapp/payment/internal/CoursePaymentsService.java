package com.moovpark.moovapp.payment.internal;

import java.time.Duration;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.payment.CoursePayments;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * Đơn cổng cho đơn mua khoá (V96, Nhóm 11 K1b). Cùng cách dựng link với {@link AiOrderService}: VNPAY dựng cục bộ (không gọi mạng),
 * PayPal tạo một đơn PayPal cho mỗi đơn của mình và lưu link duyệt ở {@code checkout_url}. Chốt kết quả đi qua
 * {@link TopupService#settle}, nên IPN, đối soát và capture PayPal dùng lại nguyên các lớp chặn đã có (IP, chữ ký, số tiền, khoá dòng).
 */
@Service
class CoursePaymentsService implements CoursePayments {

    private record Row(UUID id, String provider, String currency, long amountMinor, String status, Instant createdAt, Instant expiresAt, String providerRef,
                       String checkoutUrl) {
    }

    private final JdbcClient jdbc;
    private final PaymentGateway gateway;
    private final PaypalGateway paypal;
    private final AppUrls urls;
    private final PlatformSettings settings;

    CoursePaymentsService(JdbcClient jdbc, PaymentGateway gateway, PaypalGateway paypal, AppUrls urls, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.gateway = gateway;
        this.paypal = paypal;
        this.urls = urls;
        this.settings = settings;
    }

    @Override
    public boolean available(String provider) {
        return switch (provider) {
            case "VNPAY" -> gateway.configured();
            case "PAYPAL" -> paypal.configured();
            default -> false;
        };
    }

    @Override
    public Duration linkLifetime(String provider) {
        return Duration.ofMinutes(settings.getInt(TopupService.CHECKOUT_MINUTES));
    }

    @Override
    @Transactional
    public void register(Registration r) {
        if (!"VNPAY".equals(r.provider()) && !"PAYPAL".equals(r.provider())) {
            throw new IllegalArgumentException("provider: " + r.provider());
        }
        if (!available(r.provider())) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_CONFIGURED", "Cách thanh toán này chưa được bật.");
        }
        // PayPal: KHÔNG bao giờ cấp đơn thứ hai. Đơn PayPal của ta vẫn duyệt và trả được hàng giờ sau hạn 15 phút của mình; thay nó bằng đơn mới là
        // để khách có hai link cùng trả được và bị tính tiền hai lần (không có hoàn tiền). Link cũ được dùng lại tới khi đơn cổng được chốt hay đóng.
        // VNPAY: link chết đúng giờ hết hạn ta gửi (vnp_ExpireDate), nên đơn hết hạn mới thay được an toàn.
        boolean live = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM topup_orders WHERE course_order_id = :course AND status = 'PENDING'
                                          AND (provider = 'PAYPAL' OR expires_at > now()))""")
                .param("course", r.courseOrderId()).query(Boolean.class).single();
        if (live) {
            return;
        }
        // Đơn VNPAY cũ hết hạn mà chưa ai chốt: đóng nó để đơn mới thay chỗ (chỉ mục duy nhất chỉ xét đơn PENDING). IPN trễ vào đơn cũ vẫn được chốt.
        jdbc.sql("UPDATE topup_orders SET status = 'EXPIRED' WHERE course_order_id = :course AND status = 'PENDING' AND provider = 'VNPAY' AND expires_at <= now()")
                .param("course", r.courseOrderId()).update();
        UUID id = UUID.randomUUID();
        // request_id là mã ngẫu nhiên riêng của đơn cổng (không phải id đơn mua): một đơn mua có thể có nhiều đơn cổng nối tiếp nhau.
        jdbc.sql("""
                        INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, provider, currency, amount_minor, provider_ref, kind, course_order_id, expires_at)
                        VALUES (:id, :center, :request, 0, :amountVnd, :provider, :currency, :minor, :ref, 'COURSE', :course, :expires)
                        ON CONFLICT (course_order_id) WHERE course_order_id IS NOT NULL AND status = 'PENDING' DO NOTHING""")
                .param("id", id).param("center", r.centerId()).param("request", UUID.randomUUID())
                .param("amountVnd", "VND".equals(r.currency()) ? r.amountMinor() / 100 : 0L)
                .param("provider", r.provider()).param("currency", r.currency()).param("minor", r.amountMinor())
                .param("ref", id.toString().replace("-", "")).param("course", r.courseOrderId())
                .param("expires", Instant.now().plus(linkLifetime(r.provider())).atOffset(ZoneOffset.UTC))
                .update();
    }

    @Override
    public Optional<String> checkoutUrl(UUID courseOrderId, String description, String locale, String clientIp) {
        Optional<Row> found = jdbc.sql("""
                        SELECT id, provider, currency, amount_minor, status, created_at, expires_at, provider_ref, checkout_url
                          FROM topup_orders WHERE course_order_id = :course AND kind = 'COURSE' ORDER BY created_at DESC LIMIT 1""")
                .param("course", courseOrderId)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("provider"), rs.getString("currency"), rs.getLong("amount_minor"),
                        rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant(), rs.getString("provider_ref"), rs.getString("checkout_url")))
                .optional();
        // Đơn VNPAY hết hạn không còn link (register cấp đơn mới); đơn PayPal dùng lại link duyệt đã lưu (xem register).
        if (found.isEmpty() || !"PENDING".equals(found.get().status())
                || ("VNPAY".equals(found.get().provider()) && !found.get().expiresAt().isAfter(Instant.now()))) {
            return Optional.empty();
        }
        Row row = found.get();
        String ref = row.id().toString().replace("-", "");
        if ("VNPAY".equals(row.provider())) {
            // Trang kết quả ở trang Moov (merchant VNPAY cấu hình theo một tên miền); trang đó hỏi đơn này của trung tâm nào rồi chuyển về host trung tâm.
            return Optional.of(gateway.checkoutUrl(new PaymentGateway.Checkout(ref, row.currency(), row.amountMinor(), description, clientIp, locale,
                    urls.platform("/payments/course/" + row.id()), row.createdAt(), row.expiresAt())));
        }
        if (row.checkoutUrl() != null) {
            return Optional.of(row.checkoutUrl());
        }
        PaypalGateway.Checkout created;
        try {
            created = paypal.create(new PaymentGateway.Checkout(ref, "USD", row.amountMinor(), description, clientIp, locale,
                    urls.platform("/api/public/payments/paypal/return/" + row.id()), row.createdAt(), row.expiresAt()));
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_UNAVAILABLE", "Không tạo được thanh toán PayPal, hãy thử lại sau ít phút.");
        }
        jdbc.sql("UPDATE topup_orders SET provider_ref = :ref, checkout_url = :url WHERE id = :id AND provider = 'PAYPAL' AND checkout_url IS NULL")
                .param("ref", created.providerRef()).param("url", created.approvalUrl()).param("id", row.id()).update();
        return jdbc.sql("SELECT checkout_url FROM topup_orders WHERE id = :id").param("id", row.id()).query(String.class).optional();
    }

    @Override
    public boolean promoRefused(UUID courseOrderId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM topup_orders WHERE course_order_id = :course AND failure_code = :code)")
                .param("course", courseOrderId).param("code", TopupService.PROMO_REFUSED_CODE).query(Boolean.class).single();
    }

    @Override
    public Optional<Instant> expiresAt(UUID courseOrderId) {
        return jdbc.sql("SELECT expires_at FROM topup_orders WHERE course_order_id = :course AND kind = 'COURSE' AND status = 'PENDING' AND provider = 'VNPAY' ORDER BY created_at DESC LIMIT 1")
                .param("course", courseOrderId)
                .query((rs, i) -> rs.getObject("expires_at", OffsetDateTime.class).toInstant()).optional();
    }
}
