package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.payment.CenterGateways;
import com.moovpark.moovapp.payment.CoursePayments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Đơn cổng của đơn mua khoá qua cổng RIÊNG của trung tâm (K10, V109 {@code center_gateway_payments}). Cùng khuôn với {@link CoursePaymentsService} (cổng Moov):
 * VNPAY dựng link cục bộ, PayPal và Stripe tạo đơn phía cổng bằng khoá của trung tâm và lưu link ở {@code checkout_url}. Chốt kết quả ở
 * {@link CenterGatewaySettlement}. Khách luôn quay về host của trung tâm ({@code /buy/orders/<id>}), không về trang của Moov.
 */
@Service
class CenterGatewayPayments implements CenterGateways {

    private static final List<String> ORDER = List.of(GatewayAccountService.VNPAY, GatewayAccountService.PAYPAL, GatewayAccountService.STRIPE);

    record Row(UUID id, UUID centerId, UUID courseOrderId, String provider, String currency, long amountMinor, String status, Instant createdAt, Instant expiresAt,
               String providerRef, String checkoutUrl) {
    }

    /** Stripe không nhận Checkout Session sống dưới 30 phút; thêm một phút cho độ trễ mạng. */
    private static final java.time.Duration STRIPE_MIN_LIFETIME = java.time.Duration.ofMinutes(31);
    private static final String COLUMNS = "id, center_id, course_order_id, provider, currency, amount_minor, status, created_at, expires_at, provider_ref, checkout_url";

    private final JdbcClient jdbc;
    private final GatewayAccountService accounts;
    private final CenterPaypalFactory paypal;
    private final StripeGateway stripe;
    private final VnPayProperties vnpay;
    private final AppUrls urls;
    private final CenterLookup centers;
    private final PlatformSettings settings;

    CenterGatewayPayments(JdbcClient jdbc, GatewayAccountService accounts, CenterPaypalFactory paypal, StripeGateway stripe, VnPayProperties vnpay, AppUrls urls,
                          CenterLookup centers, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.paypal = paypal;
        this.stripe = stripe;
        this.vnpay = vnpay;
        this.urls = urls;
        this.centers = centers;
        this.settings = settings;
    }

    /** Khoá tư vấn (theo giao dịch) cho một (trung tâm, cổng): đổi khoá và tạo đơn cổng đi lần lượt, nên không có đơn mới chèn lọt giữa lúc kiểm "còn đơn chờ" và đổi khoá. */
    static void lock(JdbcClient jdbc, UUID centerId, String provider) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "center-gateway:" + centerId + ":" + provider).query(Object.class).single();
    }

    @Override
    public Set<String> connected(UUID centerId) {
        List<String> kinds = jdbc.sql("""
                        SELECT kind FROM center_payment_accounts
                         WHERE center_id = :center AND secret_enc IS NOT NULL AND (kind IN ('VNPAY', 'PAYPAL') OR (kind = 'STRIPE' AND webhook_secret_enc IS NOT NULL))""")
                .param("center", centerId).query(String.class).list();
        Set<String> sorted = new TreeSet<>((a, b) -> Integer.compare(ORDER.indexOf(a), ORDER.indexOf(b)));
        sorted.addAll(kinds);
        return sorted;
    }

    @Override
    public Set<UUID> acceptingUsd(Collection<UUID> centerIds) {
        if (centerIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT center_id FROM center_payment_accounts
                         WHERE center_id IN (:centers) AND secret_enc IS NOT NULL AND (kind = 'PAYPAL' OR (kind = 'STRIPE' AND webhook_secret_enc IS NOT NULL))""")
                .param("centers", centerIds).query(UUID.class).list());
    }

    @Override
    public java.time.Duration linkLifetime(String provider) {
        java.time.Duration window = java.time.Duration.ofMinutes(settings.getInt("payment.center_gateway_window_minutes"));
        if (!GatewayAccountService.STRIPE.equals(provider)) {
            return window;
        }
        // Link Stripe tạo sau lúc này một chút và có hạn sàn riêng (xem checkoutUrl): thêm một phút để lượt mã không hết trước link.
        return (window.compareTo(STRIPE_MIN_LIFETIME) > 0 ? window : STRIPE_MIN_LIFETIME).plusMinutes(1);
    }

    @Override
    @Transactional
    public void register(CoursePayments.Registration r) {
        if (!ORDER.contains(r.provider())) {
            throw new IllegalArgumentException("provider: " + r.provider());
        }
        boolean usd = !GatewayAccountService.VNPAY.equals(r.provider());
        if (usd != "USD".equals(r.currency()) || !connected(r.centerId()).contains(r.provider())) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_CONFIGURED", "Cách thanh toán này chưa được bật.");
        }
        lock(jdbc, r.centerId(), r.provider());
        // PayPal: KHÔNG bao giờ cấp đơn thứ hai (đơn PayPal vẫn duyệt và trả được hàng giờ sau hạn của ta: hai link cùng trả được là tính tiền hai lần).
        // VNPAY và Stripe: link chết đúng giờ hết hạn ta gửi, nên đơn hết hạn mới thay được an toàn.
        boolean live = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM center_gateway_payments WHERE course_order_id = :course AND status = 'PENDING'
                                          AND (provider = 'PAYPAL' OR expires_at > now()))""")
                .param("course", r.courseOrderId()).query(Boolean.class).single();
        if (live) {
            return;
        }
        jdbc.sql("UPDATE center_gateway_payments SET status = 'EXPIRED' WHERE course_order_id = :course AND status = 'PENDING' AND provider <> 'PAYPAL' AND expires_at <= now()")
                .param("course", r.courseOrderId()).update();
        Instant expires = Instant.now().plus(java.time.Duration.ofMinutes(settings.getInt("payment.center_gateway_window_minutes")));
        jdbc.sql("""
                        INSERT INTO center_gateway_payments (center_id, course_order_id, provider, currency, amount_minor, expires_at)
                        VALUES (:center, :course, :provider, :currency, :minor, :expires)
                        ON CONFLICT (course_order_id) WHERE status = 'PENDING' DO NOTHING""")
                .param("center", r.centerId()).param("course", r.courseOrderId()).param("provider", r.provider()).param("currency", r.currency())
                .param("minor", r.amountMinor()).param("expires", expires.atOffset(ZoneOffset.UTC)).update();
    }

    @Override
    public Optional<String> checkoutUrl(UUID courseOrderId, String description, String locale, String clientIp) {
        Optional<Row> found = latest(courseOrderId);
        if (found.isEmpty() || !"PENDING".equals(found.get().status())
                || (!"PAYPAL".equals(found.get().provider()) && !found.get().expiresAt().isAfter(Instant.now()))) {
            return Optional.empty();
        }
        Row row = found.get();
        GatewayAccountService.Credentials credentials = accounts.credentials(row.centerId(), row.provider())
                .orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_CONFIGURED", "Cách thanh toán này chưa được bật."));
        String ref = ref(row.id());
        String back = returnPage(row);
        switch (row.provider()) {
            case GatewayAccountService.VNPAY -> {
                return Optional.of(VnPayGateway.checkoutUrl(vnpay.baseUrl(), credentials.publicId(), credentials.secret(),
                        new PaymentGateway.Checkout(ref, row.currency(), row.amountMinor(), description, clientIp, locale, back, row.createdAt(), row.expiresAt())));
            }
            case GatewayAccountService.PAYPAL -> {
                if (row.checkoutUrl() != null) {
                    return Optional.of(row.checkoutUrl());
                }
                try {
                    PaypalGateway.Checkout created = paypal.create(credentials.publicId(), credentials.secret()).create(new PaymentGateway.Checkout(ref, "USD", row.amountMinor(),
                            description, clientIp, locale, urls.platform("/api/public/payments/centers/" + row.centerId() + "/paypal/return/" + row.id()), row.createdAt(), row.expiresAt()));
                    return Optional.ofNullable(store(row.id(), created.providerRef(), created.approvalUrl(), null));
                } catch (RuntimeException e) {
                    throw unavailable("PayPal");
                }
            }
            case GatewayAccountService.STRIPE -> {
                if (row.checkoutUrl() != null) {
                    return Optional.of(row.checkoutUrl());
                }
                try {
                    // Stripe đòi hạn session từ 30 phút trở lên tính từ lúc tạo: đơn cổng tạo sớm hơn lúc này một chút nên hạn của nó có thể dưới mức đó.
                    // Nâng hạn lên mức tối thiểu (31 phút) và ghi lại vào đơn cổng, để hạn trên trang và hạn thật của link khớp nhau.
                    Instant minimum = Instant.now().plus(STRIPE_MIN_LIFETIME);
                    Instant sessionExpires = row.expiresAt().isAfter(minimum) ? row.expiresAt() : minimum;
                    StripeGateway.Session session = stripe.createCheckoutSession(credentials.secret(), ref, row.amountMinor(), truncate(description, 250), back, back, sessionExpires);
                    return Optional.ofNullable(store(row.id(), session.id(), session.url(), sessionExpires));
                } catch (RuntimeException e) {
                    throw unavailable("Stripe");
                }
            }
            default -> throw new IllegalStateException(row.provider());
        }
    }

    @Override
    public boolean promoRefused(UUID courseOrderId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM center_gateway_payments WHERE course_order_id = :course AND failure_code = :code)")
                .param("course", courseOrderId).param("code", TopupService.PROMO_REFUSED_CODE).query(Boolean.class).single();
    }

    @Override
    public Optional<Instant> expiresAt(UUID courseOrderId) {
        return jdbc.sql("""
                        SELECT expires_at FROM center_gateway_payments WHERE course_order_id = :course AND status = 'PENDING' AND provider <> 'PAYPAL'
                         ORDER BY created_at DESC LIMIT 1""")
                .param("course", courseOrderId).query((rs, i) -> rs.getObject("expires_at", OffsetDateTime.class).toInstant()).optional();
    }

    // ── Dùng nội bộ bởi bộ chốt đơn và các controller công khai ────────────────

    Optional<Row> find(UUID centerId, UUID paymentId, String provider) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM center_gateway_payments WHERE id = :id AND center_id = :center AND provider = :provider")
                .param("id", paymentId).param("center", centerId).param("provider", provider).query(CenterGatewayPayments::map).optional();
    }

    /** Trang đơn của khách ở host của trung tâm (tên miền riêng nếu có). Rỗng nếu trung tâm không còn. */
    String returnPage(Row row) {
        String slug = centers.findById(row.centerId()).map(CenterLookup.CenterRef::slug).orElseThrow();
        return urls.student(slug, "/buy/orders/" + row.courseOrderId());
    }

    /** Mã gửi cổng: id đơn cổng không gạch (giống cách đơn của Moov), 32 ký tự. */
    static String ref(UUID id) {
        return id.toString().replace("-", "");
    }

    /** Mã cổng gửi về (có hay không gạch) thành id; rỗng nếu không phải uuid. */
    static Optional<UUID> parseRef(String ref) {
        if (ref == null) {
            return Optional.empty();
        }
        try {
            String s = ref.trim();
            if (s.length() == 32) {
                s = s.substring(0, 8) + "-" + s.substring(8, 12) + "-" + s.substring(12, 16) + "-" + s.substring(16, 20) + "-" + s.substring(20);
            }
            return s.length() == 36 ? Optional.of(UUID.fromString(s)) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private Optional<Row> latest(UUID courseOrderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM center_gateway_payments WHERE course_order_id = :course ORDER BY created_at DESC LIMIT 1")
                .param("course", courseOrderId).query(CenterGatewayPayments::map).optional();
    }

    /** Lưu mã và link của cổng cho đơn (chỉ khi chưa có: hai lượt song song thì lượt sau dùng lại bản đã lưu; cổng cũng chống lặp bằng khoá chống trùng). */
    private String store(UUID id, String providerRef, String url, Instant expiresAt) {
        if (expiresAt == null) {
            jdbc.sql("UPDATE center_gateway_payments SET provider_ref = :ref, checkout_url = :url WHERE id = :id AND checkout_url IS NULL")
                    .param("ref", providerRef).param("url", url).param("id", id).update();
        } else {
            jdbc.sql("UPDATE center_gateway_payments SET provider_ref = :ref, checkout_url = :url, expires_at = :expires WHERE id = :id AND checkout_url IS NULL")
                    .param("ref", providerRef).param("url", url).param("expires", expiresAt.atOffset(ZoneOffset.UTC)).param("id", id).update();
        }
        return jdbc.sql("SELECT checkout_url FROM center_gateway_payments WHERE id = :id").param("id", id).query(String.class).single();
    }

    private static ApiException unavailable(String gateway) {
        return new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_UNAVAILABLE", "Không tạo được thanh toán " + gateway + ", hãy thử lại sau ít phút.");
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    private static Row map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("course_order_id", UUID.class), rs.getString("provider"),
                rs.getString("currency"), rs.getLong("amount_minor"), rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant(), rs.getString("provider_ref"), rs.getString("checkout_url"));
    }
}
