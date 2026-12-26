package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.ListeningMedia;
import com.moovpark.moovapp.content.ListeningScripts;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Âm thanh của bài nghe do AI đọc, trung tâm trả bằng gói Giọng đọc AI (cùng giá {@code read_aloud.chars_per_credit} và cùng ký tự dư, V177). Chỉ nơi này ghi {@code listening_audio_orders}.
 *
 * <p>Ba bước: transaction giữ tiền (khoá dòng trung tâm), gọi máy đọc và lưu file NGOÀI transaction, transaction chốt (cộng phần làm tròn) hay hoàn. Phần làm tròn chỉ cộng khi đơn xong, như
 * {@link ReadAloudOrders}. Cùng lời băng cùng ngôn ngữ mà file còn thì dùng lại, không gọi AI, không tính tiền.</p>
 */
@Service
class ListeningAudioService {

    private static final Logger log = LoggerFactory.getLogger(ListeningAudioService.class);
    static final int SPEED_PERCENT = 85;
    static final int PAUSE_MS = 700;
    /** Một lượt đọc dài nhất khoảng hai lần 65 giây: quá mốc này là api đã chết giữa chừng. */
    private static final int STALE_MINUTES = 10;
    private static final Duration HOUR = Duration.ofHours(1);

    /** @param centerCredits số dư code, chỉ chủ trung tâm thấy (null với giáo viên) */
    record ListeningAudioQuote(boolean available, int charsPerCredit, long leftoverChars, int credits, Integer centerCredits, boolean canPay) {
    }

    /** @param reused file đã có sẵn cho đúng lời băng này: không tính tiền */
    record ListeningAudioResult(UUID mediaId, String url, String scriptHash, int chars, int creditsUsed, long leftoverChars, boolean reused) {
    }

    private record Order(UUID id, String language, String scriptHash, String status, int chars, int credits, UUID mediaId) {
    }

    /** Đơn vừa giữ tiền ({@code orderId}), hay kết quả có sẵn ({@code ready}). */
    private record Reservation(UUID orderId, int credits, int rounding, ListeningAudioResult ready) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final AiGateway gateway;
    private final ReadAloudOrders orders;
    private final CreditLedger ledger;
    private final CreditQuery credits;
    private final CenterStatusGuard centerStatus;
    private final ListeningMedia media;

    ListeningAudioService(JdbcClient jdbc, TransactionTemplate tx, PlatformSettings settings, RateLimiter limiter, AuditLog audit, AiGateway gateway, ReadAloudOrders orders, CreditLedger ledger,
                          CreditQuery credits, CenterStatusGuard centerStatus, ListeningMedia media) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.gateway = gateway;
        this.orders = orders;
        this.ledger = ledger;
        this.credits = credits;
        this.centerStatus = centerStatus;
        this.media = media;
    }

    private boolean available() {
        return settings.getBoolean("ai.enabled") && settings.getBoolean("read_aloud.enabled") && gateway.canSynthesize();
    }

    /** Giá của {@code chars} ký tự lúc này. */
    ListeningAudioQuote quote(UUID centerId, int chars, boolean owner) {
        if (chars < 0 || chars > ListeningScripts.MAX_CHARS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Lời băng tối đa " + ListeningScripts.MAX_CHARS + " ký tự.");
        }
        refundStale(centerId);
        long leftover = orders.leftover(centerId);
        ReadAloudOrders.Price price = ReadAloudOrders.Price.of(chars, leftover, settings.getInt("read_aloud.chars_per_credit"));
        Optional<CreditQuery.Issuing> wallet = credits.issuing(centerId);
        return new ListeningAudioQuote(available() && wallet.isPresent(), price.charsPerCredit(), leftover, price.credits(),
                owner ? wallet.map(CreditQuery.Issuing::balance).orElse(null) : null,
                price.credits() == 0 || owner && wallet.map(w -> w.balance() >= price.credits()).orElse(false));
    }

    /**
     * Đọc lời băng thành một file trong thư viện của trung tâm. Gửi lại cùng {@code requestId} không tính tiền lần hai.
     *
     * @param acceptedCredits số code người bấm đã thấy và đồng ý trả
     * @throws ApiException 400 {@code INVALID_REQUEST}; 402 {@code READ_ALOUD_NEEDS_PAYMENT}, 403 {@code OWNER_REQUIRED} (kèm {@code credits}, {@code leftoverChars}); 409 {@code INSUFFICIENT_CREDIT},
     *                      {@code QUOTA_EXCEEDED}, {@code LISTENING_AUDIO_IN_PROGRESS}, {@code IDEMPOTENCY_KEY_REUSED}, {@code CENTER_NOT_ACTIVE}, {@code READ_ALOUD_NOT_APPLICABLE};
     *                      429 {@code RATE_LIMITED}; 502 {@code AI_FAILED} (đã hoàn); 503 {@code READ_ALOUD_OFF}
     */
    ListeningAudioResult create(UUID centerId, UUID staffId, boolean owner, UUID requestId, String language, List<ListeningScripts.Line> raw, int acceptedCredits) {
        List<ListeningScripts.Line> lines = raw.stream().map(line -> new ListeningScripts.Line(line.voice(), ListeningScripts.normalize(line.text()))).toList();
        int chars = ListeningScripts.chars(lines);
        if (chars > ListeningScripts.MAX_CHARS || lines.stream().anyMatch(line -> line.text().isEmpty())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Lời băng không được có dòng trống, tối đa " + ListeningScripts.MAX_CHARS + " ký tự.");
        }
        String hash = ListeningScripts.hash(lines);
        refundStale(centerId);
        Reservation reserved = tx.execute(status -> reserve(centerId, staffId, owner, requestId, language, hash, chars, acceptedCredits));
        if (reserved.ready() != null) {
            return reserved.ready();
        }
        UUID mediaId;
        try {
            AiGateway.SpeechAudio audio = gateway.synthesizeLines(reserved.orderId(), lines, language, SPEED_PERCENT, PAUSE_MS);
            mediaId = media.save(centerId, staffId, audio.bytes());
        } catch (AiGatewayException e) {
            refund(reserved.orderId());
            log.warn("Không tạo được âm thanh bài nghe của đơn {}: {}", reserved.orderId(), e.code());
            throw failed();
        } catch (ApiException e) {
            refund(reserved.orderId());
            // Máy đọc trả thứ không phải audio cũng là lỗi AI; hết dung lượng thì giữ nguyên mã.
            throw "MEDIA_UNSUPPORTED".equals(e.code()) || "MEDIA_EMPTY".equals(e.code()) ? failed() : e;
        } catch (RuntimeException e) {
            refund(reserved.orderId());
            throw e;
        }
        tx.executeWithoutResult(status -> {
            int updated = jdbc.sql("UPDATE listening_audio_orders SET status = 'DONE', media_id = :media, settled_at = now() WHERE id = :id AND status = 'PENDING'")
                    .param("media", mediaId).param("id", reserved.orderId()).update();
            if (updated == 1) {
                orders.returnLeftover(centerId, reserved.rounding());
            }
        });
        return new ListeningAudioResult(mediaId, media.url(centerId, mediaId).orElse(null), hash, chars, reserved.credits(), orders.leftover(centerId), false);
    }

    private static ApiException failed() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "Chưa tạo được âm thanh, bạn không bị tính tiền. Hãy thử lại.");
    }

    private Reservation reserve(UUID centerId, UUID staffId, boolean owner, UUID requestId, String language, String hash, int chars, int acceptedCredits) {
        // Khoá dòng trung tâm trước mọi lần đọc: hai lần bấm cùng lúc đi lần lượt, không cùng tiêu một phần ký tự dư (cùng khoá với đơn Giọng đọc AI).
        centerStatus.lockActive(centerId);
        Optional<Order> same = find("request_id = :request", Map.of("center", centerId, "request", requestId));
        if (same.isPresent()) {
            Order order = same.get();
            if (!order.scriptHash().equals(hash) || !order.language().equals(language)) {
                throw reusedKey();
            }
            if ("PENDING".equals(order.status())) {
                throw inProgress();
            }
            String url = order.mediaId() == null ? null : media.url(centerId, order.mediaId()).orElse(null);
            if (url == null) {
                throw reusedKey();
            }
            return ready(new ListeningAudioResult(order.mediaId(), url, hash, order.chars(), order.credits(), orders.leftover(centerId), false));
        }
        Map<String, Object> key = Map.of("center", centerId, "language", language, "hash", hash);
        Optional<Order> done = find("language = :language AND script_hash = :hash AND status = 'DONE' AND media_id IS NOT NULL", key);
        if (done.isPresent()) {
            Optional<String> url = media.url(centerId, done.get().mediaId());
            if (url.isPresent()) {
                return ready(new ListeningAudioResult(done.get().mediaId(), url.get(), hash, chars, 0, orders.leftover(centerId), true));
            }
        }
        if (find("language = :language AND script_hash = :hash AND status = 'PENDING'", key).isPresent()) {
            throw inProgress();
        }
        if (!available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "READ_ALOUD_OFF", "Giọng đọc AI đang tắt.");
        }
        if (credits.issuing(centerId).isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_NOT_APPLICABLE", "Trung tâm kho Moov chưa dùng được Giọng đọc AI trả bằng code.");
        }
        long leftover = orders.leftover(centerId);
        ReadAloudOrders.Price price = ReadAloudOrders.Price.of(chars, leftover, settings.getInt("read_aloud.chars_per_credit"));
        if (price.credits() > 0) {
            Map<String, Object> details = Map.of("credits", price.credits(), "leftoverChars", leftover);
            if (!owner) {
                throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_REQUIRED", "Ký tự dư không đủ: chỉ chủ trung tâm trả thêm code được.", details);
            }
            if (acceptedCredits < price.credits()) {
                throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "READ_ALOUD_NEEDS_PAYMENT", "Cần trả thêm " + price.credits() + " code, xác nhận rồi tạo lại.", details);
            }
        }
        media.requireRoom(centerId);
        limiter.check("listening-audio:" + centerId, settings.getInt("listening.audio_requests_per_hour"), HOUR);
        UUID orderId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO listening_audio_orders (id, center_id, request_id, created_by, language, script_hash, chars, chars_per_credit, credits, leftover_used)
                        VALUES (:id, :center, :request, :staff, :language, :hash, :chars, :rate, :credits, :used)""")
                .param("id", orderId).param("center", centerId).param("request", requestId).param("staff", staffId).param("language", language).param("hash", hash)
                .param("chars", chars).param("rate", price.charsPerCredit()).param("credits", price.credits()).param("used", price.leftoverUsed()).update();
        orders.useLeftover(centerId, price.leftoverUsed());
        if (price.credits() > 0) {
            ledger.chargeListeningAudio(centerId, orderId, price.credits(), staffId);
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "listening.audio_create", "listening_audio_order", orderId.toString(), Map.of("chars", chars, "credits", price.credits()));
        return new Reservation(orderId, price.credits(), (int) ((long) price.credits() * price.charsPerCredit() - (chars - price.leftoverUsed())), null);
    }

    private static Reservation ready(ListeningAudioResult result) {
        return new Reservation(null, 0, 0, result);
    }

    private static ApiException inProgress() {
        return new ApiException(HttpStatus.CONFLICT, "LISTENING_AUDIO_IN_PROGRESS", "Đang tạo âm thanh cho lời băng này, đợi một chút.");
    }

    private static ApiException reusedKey() {
        return new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
    }

    private Optional<Order> find(String where, Map<String, Object> params) {
        var query = jdbc.sql("SELECT id, language, script_hash, status, chars, credits, media_id FROM listening_audio_orders WHERE center_id = :center AND " + where
                + " ORDER BY created_at DESC LIMIT 1");
        params.forEach(query::param);
        return query.query((rs, i) -> new Order(rs.getObject("id", UUID.class), rs.getString("language"), rs.getString("script_hash"), rs.getString("status"), rs.getInt("chars"),
                rs.getInt("credits"), rs.getObject("media_id", UUID.class))).optional();
    }

    /** Hoàn đơn còn PENDING: trả ký tự dư và code, bỏ {@code request_id} để gửi lại cùng mã được. Gọi lặp không hoàn hai lần. */
    private void refund(UUID orderId) {
        tx.executeWithoutResult(status -> {
            record Paid(UUID centerId, int credits, int used) {
            }
            jdbc.sql("""
                            UPDATE listening_audio_orders SET status = 'REFUNDED', request_id = NULL, settled_at = now() WHERE id = :id AND status = 'PENDING'
                            RETURNING center_id, credits, leftover_used""")
                    .param("id", orderId)
                    .query((rs, i) -> new Paid(rs.getObject("center_id", UUID.class), rs.getInt("credits"), rs.getInt("leftover_used"))).optional()
                    .ifPresent(paid -> {
                        orders.returnLeftover(paid.centerId(), paid.used());
                        if (paid.credits() > 0) {
                            ledger.refundListeningAudio(paid.centerId(), orderId, paid.credits());
                        }
                    });
        });
    }

    /** Hoàn các đơn bị bỏ dở (api chết giữa chừng), của một trung tâm hay mọi trung tâm ({@code null}). */
    void refundStale(UUID centerId) {
        jdbc.sql("""
                        SELECT id FROM listening_audio_orders
                         WHERE status = 'PENDING' AND created_at < now() - make_interval(mins => :minutes) AND (CAST(:center AS uuid) IS NULL OR center_id = :center)
                         ORDER BY created_at LIMIT 100""")
                .param("minutes", STALE_MINUTES).param("center", centerId).query(UUID.class).list()
                .forEach(this::refund);
    }
}
