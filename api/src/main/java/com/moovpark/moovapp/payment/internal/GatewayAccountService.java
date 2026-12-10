package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Khoá cổng thanh toán RIÊNG của trung tâm (K10): VNPAY (TmnCode + HashSecret), PayPal (client id + secret), Stripe (restricted key + signing secret của webhook).
 * Ai có HashSecret VNPAY thì giả được thông báo "đã trả tiền" của trung tâm đó, ai có secret key Stripe thì thu và hoàn tiền được, nên:
 * <ul>
 *   <li>Khoá bí mật mã hoá AES-GCM ({@link PiiCipher}), AAD gồm id trung tâm và loại cổng: chép bản mã sang trung tâm hay loại khác không giải mã được.</li>
 *   <li>KHÔNG BAO GIỜ trả ra API, log hay {@code audit_log}. {@link GatewayView} chỉ có "đã đặt" và 4 ký tự cuối; nhật ký chỉ ghi loại cổng, trường nào đổi
 *       và mã công khai (TmnCode, client id). Thông báo lỗi không lặp lại giá trị người dùng gõ.</li>
 *   <li>Chỉ OWNER đặt (kiểm ở controller). Đổi hay gỡ khoá khi còn đơn của cổng đó đang chờ trả thì chặn (giống {@code PendingTopupGuard}): đơn cũ được ký bằng
 *       khoá cũ, đổi khoá giữa chừng làm IPN và webhook của chúng không kiểm được.</li>
 *   <li>Stripe CHỈ nhận restricted key ({@code rk_}): secret key đầy đủ ({@code sk_}) bị từ chối, vì lộ nó là lộ cả tài khoản Stripe của trung tâm.</li>
 * </ul>
 */
@Service
class GatewayAccountService {

    static final String VNPAY = "VNPAY";
    static final String PAYPAL = "PAYPAL";
    static final String STRIPE = "STRIPE";

    private static final Pattern TMN = Pattern.compile("[A-Za-z0-9]{4,32}");
    private static final Pattern PAYPAL_ID = Pattern.compile("[A-Za-z0-9_-]{10,160}");
    private static final Pattern SECRET = Pattern.compile("[\\x21-\\x7E]{8,255}");
    private static final Pattern STRIPE_RESTRICTED = Pattern.compile("rk_(live|test)_[A-Za-z0-9]{8,240}");
    private static final Pattern STRIPE_WEBHOOK = Pattern.compile("whsec_[A-Za-z0-9]{8,240}");

    /**
     * Thông tin đã giải mã, chỉ sống trong bộ nhớ lúc ký hay gọi cổng. {@code toString} cố ý che: record này mà lọt vào log thì không lộ khoá.
     *
     * @param publicId      TmnCode (VNPAY) hay client id (PayPal); null với Stripe
     * @param secret        HashSecret, client secret hay restricted key
     * @param webhookSecret signing secret của webhook Stripe; null với cổng khác hay khi chưa đặt
     */
    record Credentials(String kind, String publicId, String secret, String webhookSecret) {
        @Override
        public String toString() {
            return "Credentials[" + kind + "]";
        }
    }

    /**
     * @param connected     đủ để nhận tiền (Stripe cần cả restricted key lẫn signing secret)
     * @param publicId      TmnCode hay client id (không phải bí mật)
     * @param secretLast4   4 ký tự cuối của khoá bí mật, để chủ trung tâm nhận ra khoá nào đang dùng
     * @param callbackUrl   địa chỉ phải đăng ký với cổng: IPN URL của VNPAY, webhook URL của Stripe; null với PayPal (capture phía server khi khách quay về)
     */
    record GatewayView(String kind, boolean connected, String publicId, boolean secretSet, String secretLast4, boolean webhookSecretSet,
                       String webhookSecretLast4, String callbackUrl) {
    }

    private final JdbcClient jdbc;
    private final PiiCipher cipher;
    private final AuditLog audit;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AppUrls urls;

    GatewayAccountService(JdbcClient jdbc, PiiCipher cipher, AuditLog audit, RateLimiter limiter, PlatformSettings settings, AppUrls urls) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.audit = audit;
        this.limiter = limiter;
        this.settings = settings;
        this.urls = urls;
    }

    static String secretContext(UUID centerId, String kind) {
        return "center_payment_accounts.secret:" + centerId + ":" + kind;
    }

    static String webhookContext(UUID centerId, String kind) {
        return "center_payment_accounts.webhook_secret:" + centerId + ":" + kind;
    }

    /** Địa chỉ IPN VNPAY của trung tâm: chủ trung tâm đăng ký nó với VNPAY (mỗi merchant một địa chỉ). */
    String vnpayIpnUrl(UUID centerId) {
        return urls.platform("/api/public/payments/centers/" + centerId + "/vnpay/ipn");
    }

    String stripeWebhookUrl(UUID centerId) {
        return urls.platform("/api/public/payments/stripe/webhook/" + centerId);
    }

    /** Ba cổng, luôn đủ ba dòng (chưa kết nối thì {@code connected = false}), theo thứ tự hiển thị. Không có khoá bí mật nào. */
    List<GatewayView> views(UUID centerId) {
        Map<String, GatewayView> found = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT kind, tmn_code, paypal_client_id, secret_last4, webhook_secret_enc IS NOT NULL AS webhook_set, webhook_secret_last4
                          FROM center_payment_accounts WHERE center_id = :center AND kind IN ('VNPAY', 'PAYPAL', 'STRIPE')""")
                .param("center", centerId)
                .query((rs, i) -> {
                    String kind = rs.getString("kind");
                    boolean webhookSet = rs.getBoolean("webhook_set");
                    String publicId = VNPAY.equals(kind) ? rs.getString("tmn_code") : PAYPAL.equals(kind) ? rs.getString("paypal_client_id") : null;
                    boolean connected = !STRIPE.equals(kind) || webhookSet;
                    return new GatewayView(kind, connected, publicId, true, rs.getString("secret_last4"), webhookSet, rs.getString("webhook_secret_last4"), callbackUrl(centerId, kind));
                })
                .list().forEach(v -> found.put(v.kind(), v));
        List<GatewayView> out = new ArrayList<>();
        for (String kind : List.of(VNPAY, PAYPAL, STRIPE)) {
            out.add(found.getOrDefault(kind, new GatewayView(kind, false, null, false, null, false, null, callbackUrl(centerId, kind))));
        }
        return out;
    }

    private String callbackUrl(UUID centerId, String kind) {
        return VNPAY.equals(kind) ? vnpayIpnUrl(centerId) : STRIPE.equals(kind) ? stripeWebhookUrl(centerId) : null;
    }

    /** Thông tin đã giải mã của cổng ĐỦ để dùng; rỗng nếu chưa đặt hay (Stripe) chưa có signing secret. Chỉ dùng trong bộ nhớ. */
    Optional<Credentials> credentials(UUID centerId, String kind) {
        return jdbc.sql("""
                        SELECT tmn_code, paypal_client_id, secret_enc, webhook_secret_enc FROM center_payment_accounts
                         WHERE center_id = :center AND kind = :kind AND secret_enc IS NOT NULL
                           AND (kind <> 'STRIPE' OR webhook_secret_enc IS NOT NULL)""")
                .param("center", centerId).param("kind", kind)
                .query((rs, i) -> {
                    byte[] webhook = rs.getBytes("webhook_secret_enc");
                    String publicId = VNPAY.equals(kind) ? rs.getString("tmn_code") : PAYPAL.equals(kind) ? rs.getString("paypal_client_id") : null;
                    String secret = cipher.decrypt(secretContext(centerId, kind), rs.getBytes("secret_enc"));
                    String webhookSecret = webhook == null ? null : cipher.decrypt(webhookContext(centerId, kind), webhook);
                    return new Credentials(kind, publicId, secret, webhookSecret);
                })
                .optional();
    }

    @Transactional
    GatewayView setVnpay(UUID centerId, UUID staffId, String tmnCode, String hashSecret) {
        String tmn = tmnCode == null ? "" : tmnCode.trim();
        if (!TMN.matcher(tmn).matches()) {
            throw invalid("TMN_CODE_INVALID", "TmnCode gồm 4 đến 32 chữ và số.");
        }
        String secret = requireSecret(hashSecret, "HASH_SECRET_INVALID", "HashSecret không hợp lệ (8 đến 255 ký tự, không có khoảng trắng).");
        guard(centerId, VNPAY);
        jdbc.sql("""
                        INSERT INTO center_payment_accounts (center_id, kind, tmn_code, secret_enc, secret_last4, updated_by)
                        VALUES (:center, 'VNPAY', :tmn, :enc, :last4, :by)
                        ON CONFLICT (center_id, kind) DO UPDATE
                           SET tmn_code = EXCLUDED.tmn_code, secret_enc = EXCLUDED.secret_enc, secret_last4 = EXCLUDED.secret_last4,
                               updated_by = EXCLUDED.updated_by, updated_at = now()""")
                .param("center", centerId).param("tmn", tmn).param("enc", cipher.encrypt(secretContext(centerId, VNPAY), secret))
                .param("last4", last4(secret)).param("by", staffId).update();
        recordSet(centerId, staffId, VNPAY, tmn, List.of("tmnCode", "secret"));
        return view(centerId, VNPAY);
    }

    @Transactional
    GatewayView setPaypal(UUID centerId, UUID staffId, String clientId, String clientSecret) {
        String id = clientId == null ? "" : clientId.trim();
        if (!PAYPAL_ID.matcher(id).matches()) {
            throw invalid("PAYPAL_CLIENT_ID_INVALID", "Client ID của PayPal không hợp lệ.");
        }
        String secret = requireSecret(clientSecret, "PAYPAL_SECRET_INVALID", "Client secret của PayPal không hợp lệ.");
        guard(centerId, PAYPAL);
        jdbc.sql("""
                        INSERT INTO center_payment_accounts (center_id, kind, paypal_client_id, secret_enc, secret_last4, updated_by)
                        VALUES (:center, 'PAYPAL', :id, :enc, :last4, :by)
                        ON CONFLICT (center_id, kind) DO UPDATE
                           SET paypal_client_id = EXCLUDED.paypal_client_id, secret_enc = EXCLUDED.secret_enc, secret_last4 = EXCLUDED.secret_last4,
                               updated_by = EXCLUDED.updated_by, updated_at = now()""")
                .param("center", centerId).param("id", id).param("enc", cipher.encrypt(secretContext(centerId, PAYPAL), secret))
                .param("last4", last4(secret)).param("by", staffId).update();
        recordSet(centerId, staffId, PAYPAL, id, List.of("clientId", "secret"));
        return view(centerId, PAYPAL);
    }

    /**
     * Stripe đặt hai bước: restricted key trước, signing secret của webhook sau (Stripe chỉ cấp signing secret sau khi ta đăng ký địa chỉ webhook). Mỗi giá trị
     * không gửi (null hay rỗng) thì GIỮ giá trị đang có; lần đầu phải có restricted key.
     */
    @Transactional
    GatewayView setStripe(UUID centerId, UUID staffId, String restrictedKey, String webhookSecret) {
        boolean hasKey = restrictedKey != null && !restrictedKey.isBlank();
        boolean hasWebhook = webhookSecret != null && !webhookSecret.isBlank();
        if (!hasKey && !hasWebhook) {
            throw invalid("STRIPE_NOTHING_TO_SET", "Hãy nhập restricted key hoặc signing secret của webhook.");
        }
        String key = hasKey ? restrictedKey.trim() : null;
        if (key != null && !STRIPE_RESTRICTED.matcher(key).matches()) {
            // Không lặp lại giá trị đã gõ. Khoá sk_ đầy đủ có nói riêng để chủ trung tâm biết cách làm đúng.
            if (key.startsWith("sk_")) {
                throw invalid("STRIPE_SECRET_KEY_REJECTED", "Không nhận secret key đầy đủ (sk_). Hãy tạo restricted key (rk_) chỉ có quyền tạo Checkout Session.");
            }
            throw invalid("STRIPE_KEY_INVALID", "Restricted key của Stripe phải bắt đầu bằng rk_live_ hay rk_test_.");
        }
        String hook = hasWebhook ? webhookSecret.trim() : null;
        if (hook != null && !STRIPE_WEBHOOK.matcher(hook).matches()) {
            throw invalid("STRIPE_WEBHOOK_SECRET_INVALID", "Signing secret của webhook phải bắt đầu bằng whsec_.");
        }
        boolean exists = Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM center_payment_accounts WHERE center_id = :center AND kind = 'STRIPE')")
                .param("center", centerId).query(Boolean.class).single());
        if (!exists && key == null) {
            throw invalid("STRIPE_KEY_REQUIRED", "Hãy nhập restricted key trước, rồi mới nhập signing secret của webhook.");
        }
        guard(centerId, STRIPE);
        List<String> changed = new ArrayList<>();
        if (!exists) {
            jdbc.sql("INSERT INTO center_payment_accounts (center_id, kind, secret_enc, secret_last4, updated_by) VALUES (:center, 'STRIPE', :enc, :last4, :by)")
                    .param("center", centerId).param("enc", cipher.encrypt(secretContext(centerId, STRIPE), key)).param("last4", last4(key)).param("by", staffId).update();
            changed.add("secret");
        } else if (key != null) {
            jdbc.sql("UPDATE center_payment_accounts SET secret_enc = :enc, secret_last4 = :last4, updated_by = :by, updated_at = now() WHERE center_id = :center AND kind = 'STRIPE'")
                    .param("center", centerId).param("enc", cipher.encrypt(secretContext(centerId, STRIPE), key)).param("last4", last4(key)).param("by", staffId).update();
            changed.add("secret");
        }
        if (hook != null) {
            jdbc.sql("UPDATE center_payment_accounts SET webhook_secret_enc = :enc, webhook_secret_last4 = :last4, updated_by = :by, updated_at = now() WHERE center_id = :center AND kind = 'STRIPE'")
                    .param("center", centerId).param("enc", cipher.encrypt(webhookContext(centerId, STRIPE), hook)).param("last4", last4(hook)).param("by", staffId).update();
            changed.add("webhookSecret");
        }
        recordSet(centerId, staffId, STRIPE, null, changed);
        return view(centerId, STRIPE);
    }

    @Transactional
    void remove(UUID centerId, UUID staffId, String kind) {
        guard(centerId, kind);
        int removed = jdbc.sql("DELETE FROM center_payment_accounts WHERE center_id = :center AND kind = :kind").param("center", centerId).param("kind", kind).update();
        if (removed > 0) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("kind", kind);
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "payment.gateway_remove", "center_payment_account", centerId.toString(), payload);
        }
    }

    private GatewayView view(UUID centerId, String kind) {
        return views(centerId).stream().filter(v -> v.kind().equals(kind)).findFirst().orElseThrow();
    }

    /** Hạn mức đổi, rồi khoá tư vấn và chặn khi còn đơn chờ. Khoá cùng khoá với {@link CenterGatewayPayments#register}: không có đơn chèn lọt giữa lúc kiểm và đổi. */
    private void guard(UUID centerId, String kind) {
        limiter.check("center-gateway:" + centerId, settings.getInt("payment.center_gateway_changes_per_hour"), Duration.ofHours(1));
        CenterGatewayPayments.lock(jdbc, centerId, kind);
        if (hasPendingPayments(centerId, kind)) {
            throw new ApiException(HttpStatus.CONFLICT, "GATEWAY_HAS_PENDING_ORDERS",
                    "Còn đơn đang chờ thanh toán qua cổng này. Đợi các đơn đó trả xong hay hết hạn rồi hãy đổi hoặc gỡ khoá.");
        }
    }

    /**
     * Còn đơn của cổng này trả được không: đơn PENDING chưa quá hạn thanh toán cộng {@code payment.center_gateway_key_lock_grace_minutes} (khách còn trả trên link cũ,
     * PayPal duyệt được hàng giờ). Đơn quá mốc đó không chặn nữa.
     */
    boolean hasPendingPayments(UUID centerId, String kind) {
        return Boolean.TRUE.equals(jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM center_gateway_payments
                                        WHERE center_id = :center AND provider = :kind AND status = 'PENDING'
                                          AND expires_at > now() - make_interval(mins => :grace))""")
                .param("center", centerId).param("kind", kind)
                .param("grace", settings.getInt("payment.center_gateway_key_lock_grace_minutes")).query(Boolean.class).single());
    }

    private void recordSet(UUID centerId, UUID staffId, String kind, String publicId, List<String> changed) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kind", kind);
        if (publicId != null) {
            payload.put("publicId", publicId);
        }
        payload.put("changed", changed);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "payment.gateway_set", "center_payment_account", centerId.toString(), payload);
    }

    private static String requireSecret(String value, String code, String message) {
        String trimmed = value == null ? "" : value.trim();
        if (!SECRET.matcher(trimmed).matches()) {
            throw invalid(code, message);
        }
        return trimmed;
    }

    private static String last4(String secret) {
        return secret.substring(secret.length() - 4);
    }

    private static ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
