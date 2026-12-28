package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.payment.CourseOrderSettlement;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tự xác nhận chuyển khoản VietQR qua SePay hay Casso (Nhóm 11, K11). Trung tâm đặt kết nối (nhà cung cấp và khoá xác thực do chính họ chọn), dán địa chỉ webhook của Moov và khoá đó
 * vào dịch vụ; mỗi giao dịch tiền vào dịch vụ báo về đây.
 *
 * <ul>
 *   <li>Trung tâm tìm từ MÃ KẾT NỐI trong đường dẫn (uuid ngẫu nhiên), rồi mới kiểm khoá bằng khoá của CHÍNH trung tâm đó, so thời gian không đổi. KHÔNG BAO GIỜ thử khoá của trung tâm khác.
 *       Kết nối không có và khoá sai ra cùng một kết quả.</li>
 *   <li>Khoá bí mật mã hoá AES-GCM (AAD gồm id trung tâm), không bao giờ ra API, log hay {@code audit_log}; màn quản trị chỉ có "đã đặt" và 4 ký tự cuối.</li>
 *   <li>Mỗi giao dịch xử lý MỘT lần (khoá duy nhất theo mã giao dịch của dịch vụ): webhook gửi lại không chốt đơn lần hai. Cả việc ghi sự kiện và chốt đơn nằm CÙNG transaction:
 *       chốt lỗi (thiếu credit...) thì sự kiện cũng rollback, dịch vụ gọi lại sau.</li>
 *   <li>Chỉ tự chốt khi: là tiền vào, thấy mã đơn của chính trung tâm này, tài khoản nhận khớp tài khoản đã chụp trong đơn (nếu dịch vụ gửi số tài khoản) và số tiền BẰNG số tiền đơn.
 *       Còn lại ghi sự kiện (AMOUNT_MISMATCH, WRONG_ACCOUNT, NO_ORDER) cho người bán xem tay. Chốt đi qua {@link CourseOrderSettlement#markPaid}, cùng đường với cổng.</li>
 *   <li>Đơn có mã giảm giá mà lượt đã hết giữ và mã không còn chỗ thì không tự chốt (PROMO_LIMIT): người bán quyết bằng "Đã nhận tiền".
 *       Trừ đơn người bán đã huỷ (không xác nhận tay được): chốt như đơn không mã.</li>
 * </ul>
 */
@Service
public class BankFeedService {

    private static final Logger log = LoggerFactory.getLogger(BankFeedService.class);
    static final String SEPAY = "SEPAY";
    static final String CASSO = "CASSO";
    /** Khoá do trung tâm đặt: đủ dài để không đoán được, ký tự in được (header HTTP). */
    private static final Pattern SECRET = Pattern.compile("[\\x21-\\x7E]{20,128}");
    private static final int MAX_CONTENT = 140;
    /** Kết quả cần người bán xem tay: chỉ các dòng này giữ nội dung chuyển khoản. */
    private static final java.util.Set<String> PROBLEMS = java.util.Set.of("AMOUNT_MISMATCH", "WRONG_ACCOUNT", "NO_ORDER", "PROMO_LIMIT");
    /** Lượt giữ lại lúc khớp tiền chỉ cần sống tới hết transaction chốt đơn, nơi nó thành "đã trả". */
    private static final Duration PROMO_HOLD = Duration.ofMinutes(10);
    private static final long PURGE_LOCK = 0x4b31315f50524745L;

    /** Trạng thái kết nối cho màn quản trị. Không có khoá. */
    public record FeedView(boolean connected, String provider, String last4, String webhookUrl, Instant lastEventAt) {
    }

    public record EventView(long id, String provider, long amountVnd, String content, String outcome, String orderRef, Instant receivedAt) {
    }

    private final JdbcClient jdbc;
    private final PiiCipher cipher;
    private final AuditLog audit;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AppUrls urls;
    private final CourseOrderSettlement settlement;
    private final TransactionTemplate tx;

    BankFeedService(JdbcClient jdbc, PiiCipher cipher, AuditLog audit, RateLimiter limiter, PlatformSettings settings, AppUrls urls, CourseOrderSettlement settlement,
                    PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.audit = audit;
        this.limiter = limiter;
        this.settings = settings;
        this.urls = urls;
        this.settlement = settlement;
        this.tx = new TransactionTemplate(txManager);
    }

    static String secretContext(UUID centerId) {
        return "center_bank_feeds.secret:" + centerId;
    }

    // ── Quản trị (OWNER) ──────────────────────────────────────────────────────

    public FeedView get(UUID centerId) {
        return jdbc.sql("""
                        SELECT f.id, f.provider, f.secret_last4,
                               (SELECT max(e.received_at) FROM bank_feed_events e WHERE e.center_id = f.center_id) AS last_event
                          FROM center_bank_feeds f WHERE f.center_id = :center""")
                .param("center", centerId)
                .query((rs, i) -> new FeedView(true, rs.getString("provider"), rs.getString("secret_last4"), webhookUrl(rs.getObject("id", UUID.class)),
                        rs.getTimestamp("last_event") == null ? null : rs.getTimestamp("last_event").toInstant()))
                .optional().orElse(new FeedView(false, null, null, null, null));
    }

    /** Đặt hay đổi kết nối. Địa chỉ webhook GIỮ NGUYÊN khi đổi nhà cung cấp hay khoá (trung tâm không phải cấu hình lại bên dịch vụ nếu chỉ đổi khoá ở đó). */
    @Transactional
    public FeedView set(UUID centerId, UUID staffId, String provider, String secret) {
        String kind = provider == null ? "" : provider.trim().toUpperCase(Locale.ROOT);
        if (!SEPAY.equals(kind) && !CASSO.equals(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_FEED_PROVIDER_INVALID", "Chọn SePay hoặc Casso.");
        }
        String key = secret == null ? "" : secret.trim();
        if (!SECRET.matcher(key).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_FEED_SECRET_INVALID", "Khoá xác thực dài 20 đến 128 ký tự, chỉ gồm chữ, số và ký hiệu (không khoảng trắng).");
        }
        limiter.check("bank-feed:" + centerId, settings.getInt("payment.bank_feed_changes_per_hour"), Duration.ofHours(1));
        jdbc.sql("""
                        INSERT INTO center_bank_feeds (center_id, provider, secret_enc, secret_last4, updated_by)
                        VALUES (:center, :provider, :enc, :last4, :by)
                        ON CONFLICT (center_id) DO UPDATE
                           SET provider = EXCLUDED.provider, secret_enc = EXCLUDED.secret_enc, secret_last4 = EXCLUDED.secret_last4,
                               updated_by = EXCLUDED.updated_by, updated_at = now()""")
                .param("center", centerId).param("provider", kind).param("enc", cipher.encrypt(secretContext(centerId), key))
                .param("last4", key.substring(key.length() - 4)).param("by", staffId).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", kind);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "payment.bank_feed_set", "center_bank_feed", centerId.toString(), payload);
        return get(centerId);
    }

    @Transactional
    public void remove(UUID centerId, UUID staffId) {
        limiter.check("bank-feed:" + centerId, settings.getInt("payment.bank_feed_changes_per_hour"), Duration.ofHours(1));
        if (jdbc.sql("DELETE FROM center_bank_feeds WHERE center_id = :center").param("center", centerId).update() > 0) {
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "payment.bank_feed_remove", "center_bank_feed", centerId.toString(), Map.of());
        }
    }

    /** Sự kiện gần đây của trung tâm, mới nhất trước. {@code problemsOnly}: chỉ giao dịch lệch cần người bán xem tay. */
    public List<EventView> events(UUID centerId, boolean problemsOnly, int limit) {
        return jdbc.sql("""
                        SELECT id, provider, amount_vnd, content, outcome, order_ref, received_at FROM bank_feed_events
                         WHERE center_id = :center AND (NOT :problems OR outcome IN ('AMOUNT_MISMATCH', 'WRONG_ACCOUNT', 'NO_ORDER', 'PROMO_LIMIT'))
                         ORDER BY id DESC LIMIT :limit""")
                .param("center", centerId).param("problems", problemsOnly).param("limit", Math.min(Math.max(limit, 1), 100))
                .query((rs, i) -> new EventView(rs.getLong("id"), rs.getString("provider"), rs.getLong("amount_vnd"), rs.getString("content"), rs.getString("outcome"),
                        rs.getString("order_ref"), rs.getTimestamp("received_at").toInstant()))
                .list();
    }

    private String webhookUrl(UUID feedId) {
        return urls.platform("/api/public/payments/bank-feed/" + feedId);
    }

    // ── Webhook ───────────────────────────────────────────────────────────────

    /** Kết quả xác thực: có trung tâm hay không. Không phân biệt "không có kết nối" với "khoá sai". */
    public enum Auth {OK, DENIED}

    private record Feed(UUID centerId, String provider, byte[] secretEnc) {
    }

    /**
     * Xử lý một lần gọi webhook.
     *
     * @param authorization giá trị header {@code Authorization} (SePay: {@code Apikey <khoá>})
     * @param secureToken   giá trị header {@code secure-token} (Casso)
     * @return {@link Auth#DENIED} nếu kết nối không có hay khoá sai; {@link Auth#OK} nếu đã xử lý (kể cả giao dịch trùng hay bị bỏ qua)
     * @throws RuntimeException khi chốt đơn lỗi (thiếu credit, trung tâm bị khoá...): sự kiện rollback, dịch vụ gọi lại sau
     */
    public Auth receive(UUID feedId, String authorization, String secureToken, JsonNode body) {
        Optional<Feed> found = jdbc.sql("SELECT center_id, provider, secret_enc FROM center_bank_feeds WHERE id = :id").param("id", feedId)
                .query((rs, i) -> new Feed(rs.getObject("center_id", UUID.class), rs.getString("provider"), rs.getBytes("secret_enc"))).optional();
        if (found.isEmpty()) {
            return Auth.DENIED;
        }
        Feed feed = found.get();
        String secret;
        try {
            secret = cipher.decrypt(secretContext(feed.centerId()), feed.secretEnc());
        } catch (RuntimeException e) {
            log.warn("Không giải mã được khoá kết nối ngân hàng của một trung tâm (sai khoá mã hoá sau khi khôi phục DB?)");
            return Auth.DENIED;
        }
        String presented = SEPAY.equals(feed.provider()) ? apiKey(authorization) : secureToken;
        if (presented == null || !MessageDigest.isEqual(presented.getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8))) {
            return Auth.DENIED;
        }
        List<BankFeedParser.Tx> txs = SEPAY.equals(feed.provider()) ? BankFeedParser.sepay(body) : BankFeedParser.casso(body);
        for (BankFeedParser.Tx t : txs) {
            tx.executeWithoutResult(status -> process(feed, t));
        }
        return Auth.OK;
    }

    private static String apiKey(String authorization) {
        if (authorization == null || authorization.length() < 8 || !authorization.regionMatches(true, 0, "Apikey ", 0, 7)) {
            return null;
        }
        return authorization.substring(7).trim();
    }

    private void process(Feed feed, BankFeedParser.Tx t) {
        // Chiếm giao dịch trước: webhook gửi lặp hay hai lần song song chỉ một lần qua được (lần sau chờ lần đầu xong rồi gặp xung đột).
        // Nội dung (có thể có tên người chuyển) CHỈ giữ ở dòng lệch cần người bán xem tay: {@link #outcome} điền nó, các kết quả khác để trống.
        int inserted = jdbc.sql("""
                        INSERT INTO bank_feed_events (center_id, provider, external_id, amount_vnd, content, outcome)
                        VALUES (:center, :provider, :ext, :amount, '', 'IGNORED')
                        ON CONFLICT (center_id, provider, external_id) DO NOTHING""")
                .param("center", feed.centerId()).param("provider", feed.provider()).param("ext", t.id()).param("amount", t.amountVnd()).update();
        if (inserted == 0) {
            return;
        }
        if (!t.incoming()) {
            outcome(feed, t, "IGNORED", null, null);
            return;
        }
        Optional<String> ref = BankFeedParser.orderRef(t.content());
        if (ref.isEmpty()) {
            outcome(feed, t, "NO_ORDER", null, null);
            return;
        }
        Optional<CourseOrderSettlement.BankTransferOrder> order = settlement.findBankTransfer(feed.centerId(), ref.get());
        if (order.isEmpty()) {
            outcome(feed, t, "NO_ORDER", ref.get(), null);
            return;
        }
        CourseOrderSettlement.BankTransferOrder o = order.get();
        if ("PAID".equals(o.status())) {
            outcome(feed, t, "ALREADY_PAID", ref.get(), o.orderId());
        } else if (t.accountNumber() != null && o.accountNumber() != null && !t.accountNumber().equals(o.accountNumber())) {
            outcome(feed, t, "WRONG_ACCOUNT", ref.get(), o.orderId());
        } else if (!"VND".equals(o.currency()) || o.amountMinor() % 100 != 0 || t.amountVnd() != o.amountMinor() / 100) {
            // So bằng chia (không nhân 100): số tiền khổng lồ từ ngoài không tràn long rồi vô tình khớp.
            outcome(feed, t, "AMOUNT_MISMATCH", ref.get(), o.orderId());
        } else if (!o.sellerCancelled() && !settlement.reclaimPromo(o.orderId(), Instant.now().plus(PROMO_HOLD))) {
            // Đơn người bán đã huỷ thì không xét lượt: để PROMO_LIMIT thì không ai giao được (xác nhận tay từ chối đơn người bán huỷ).
            outcome(feed, t, "PROMO_LIMIT", ref.get(), o.orderId());
        } else {
            // Ném lỗi thì cả transaction (kể cả dòng sự kiện vừa chiếm) rollback và dịch vụ gọi lại: tiền đã về thì không được mất mã.
            settlement.markPaid(o.orderId(), feed.centerId(), o.currency(), o.amountMinor(), "BANK_FEED");
            outcome(feed, t, "MATCHED", ref.get(), o.orderId());
        }
    }

    private void outcome(Feed feed, BankFeedParser.Tx t, String outcome, String ref, UUID orderId) {
        String content = PROBLEMS.contains(outcome) ? (t.content().length() > MAX_CONTENT ? t.content().substring(0, MAX_CONTENT) : t.content()) : "";
        jdbc.sql("UPDATE bank_feed_events SET outcome = :outcome, order_ref = :ref, order_id = :order, content = :content WHERE center_id = :center AND provider = :provider AND external_id = :ext")
                .param("outcome", outcome).param("ref", ref).param("order", orderId).param("content", content).param("center", feed.centerId()).param("provider", feed.provider()).param("ext", t.id()).update();
    }

    /** Dọn sự kiện cũ (giữ {@code payment.bank_feed_events_keep_days} ngày). @return số dòng đã xoá */
    int purge() {
        // Một instance chạy mỗi lượt (khoá tư vấn theo transaction, quy tắc job của AGENTS.md).
        Integer deleted = tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", PURGE_LOCK).query(Boolean.class).single())) {
                return 0;
            }
            return jdbc.sql("DELETE FROM bank_feed_events WHERE received_at < now() - make_interval(days => :keep)")
                    .param("keep", settings.getInt("payment.bank_feed_events_keep_days")).update();
        });
        return deleted == null ? 0 : deleted;
    }
}
