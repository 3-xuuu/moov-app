package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.promo.PromoCodes;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.text.UiTexts;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.StudentMailAddresses;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Nạp AI Credit cho học sinh (V46, plan GĐ2 B17): đơn {@code STUDENT_AI} trên cùng bảng {@code topup_orders} và cùng đường VNPAY (IPN, đối soát) với nạp credit
 * của trung tâm; chỉ {@code TopupService.confirm} rẽ nhánh khi chốt. Hai đường vào:
 * <ol>
 *   <li><b>Link trả tiền</b>: em chọn gói ở app, api tạo link (token lưu băm, sống {@code ai.pay_link_hours} giờ), gửi tới email tài khoản và trả về để app hiện
 *       QR. Phụ huynh mở trang công khai, mỗi lần bấm "Trả tiền" tạo MỘT đơn VNPAY mới (link VNPAY chỉ sống 15 phút). Trang công khai không lộ dữ liệu của em.</li>
 *   <li><b>Phụ huynh mua ngay</b> trong chế độ phụ huynh (V4-04), sau {@code ParentMode}.</li>
 * </ol>
 * Tạo đơn khoá dòng VÍ của em, KHÔNG khoá dòng {@code centers}: khoá {@code centers} sẽ bắt mọi học sinh của trung tâm xếp hàng. Giá và tỉ lệ chia được chụp
 * vào đơn lúc tạo (đổi setting sau không đổi đơn cũ).
 */
@Service
class AiOrderService {

    /** Link thanh toán VNPAY sống 15 phút, như đơn nạp credit. */

    /**
     * @param provider VNPAY (trung tâm ở Việt Nam, VND) hay PAYPAL (nước khác, USD)
     * @param amountVnd số VND của đơn VNPAY; 0 với đơn PayPal
     * @param amountMinor số tiền theo đơn vị nhỏ nhất của {@code currency} (VND x 100, hoặc cent USD)
     * @param invoice     trạng thái hoá đơn, chỉ có ở danh sách đơn (null ở phản hồi tạo đơn)
     */
    record AiOrder(UUID id, int credits, long amountVnd, String provider, String currency, long amountMinor, String promoCode, long discountMinor, String status,
                   Instant createdAt, Instant expiresAt, Instant paidAt, InvoiceRequests.InvoiceSummary invoice) {

        AiOrder withInvoice(InvoiceRequests.InvoiceSummary value) {
            return new AiOrder(id, credits, amountVnd, provider, currency, amountMinor, promoCode, discountMinor, status, createdAt, expiresAt, paidAt, value);
        }
    }

    /** @param paymentUrl null nếu đơn không còn chờ thanh toán (gửi lặp sau khi đã trả hay hết hạn) */
    record AiOrderCreated(AiOrder order, String paymentUrl, boolean created) {
    }

    /** @param url link đầy đủ để hiện QR; có token nên chỉ trả cho học sinh vừa tạo */
    record PayLinkCreated(String url, Instant expiresAt, int credits, long amountVnd, String currency, long amountMinor, boolean emailed) {
    }

    /** Trang trả tiền công khai: gói và tên trung tâm, KHÔNG có dữ liệu nào của em. */
    record PayLinkInfo(int credits, long amountVnd, String currency, long amountMinor, String centerName, Instant expiresAt) {
    }

    /** Giá của một gói theo cổng của trung tâm: VNPAY trả VND, PayPal trả USD. */
    private record Price(String provider, String currency, long amountMinor, long amountVnd) {
    }

    /** Đơn vừa tạo hay đơn cũ trả lại; {@code payable} là còn chờ thanh toán (đáng có link). */
    private record Placed(AiOrder order, boolean created, boolean payable) {
    }

    /**
     * Thông tin đơn cho trang kết quả thanh toán (công khai, mã đơn là UUID không đoán được) và cũng là "biên nhận" của phụ huynh: số Kim cương, số tiền thật đã
     * thanh toán (`currency` VND hay USD, `amountMinor` = VND x 100 hay cent USD), cổng thanh toán và thời điểm. Không có thông tin nào về em.
     * `paidAt` chỉ có khi đơn đã PAID.
     * `promoRefused`: PayPal không thu vì mã giảm giá đã hết lượt, đơn đóng hẳn.
     */
    record AiReturnInfo(String status, int credits, String centerSlug, String provider, String currency, long amountMinor, Instant createdAt, Instant paidAt, boolean promoRefused) {
    }

    private final JdbcClient jdbc;
    private final PaymentGateway gateway;
    private final AiWallets wallets;
    private final CenterLookup centers;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final AppUrls urls;
    private final EmailOutbox outbox;
    private final StudentMailAddresses mail;
    private final StudentEnrollments enrollments;
    private final PaypalGateway paypal;
    private final TransactionTemplate tx;
    private final PromoCodes promos;
    private final InvoiceRequests invoices;

    AiOrderService(JdbcClient jdbc, PaymentGateway gateway, AiWallets wallets, CenterLookup centers, PlatformSettings settings, RateLimiter limiter, AuditLog audit,
                   AppUrls urls, EmailOutbox outbox, StudentMailAddresses mail, StudentEnrollments enrollments, PaypalGateway paypal, TransactionTemplate tx, PromoCodes promos,
                   InvoiceRequests invoices) {
        this.promos = promos;
        this.invoices = invoices;
        this.paypal = paypal;
        this.tx = tx;
        this.enrollments = enrollments;
        this.jdbc = jdbc;
        this.gateway = gateway;
        this.wallets = wallets;
        this.centers = centers;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.urls = urls;
        this.outbox = outbox;
        this.mail = mail;
    }

    // ── Phụ huynh mua ngay ────────────────────────────────────────────────────

    /**
     * Tạo đơn nạp {@code credits} AI Credit theo giá gói hiện hành. {@code requestId} do giao diện sinh mỗi lần mở form: gửi lặp thì trả đơn cũ, không tạo đơn thứ
     * hai (UNIQUE theo trung tâm).
     *
     * Cổng: phụ huynh chọn {@code provider} (VNPAY trả VND, PAYPAL trả USD); không chọn thì theo nước của trung tâm (VN trả VNPAY, nước khác trả PayPal). PayPal là lời gọi HTTP ra ngoài nên chạy SAU transaction tạo đơn (không giữ khoá ví
     * trong lúc chờ PayPal).
     *
     * @throws ApiException 400 {@code INVALID_PACK}, {@code PACK_NOT_AVAILABLE}, 409 {@code IDEMPOTENCY_KEY_REUSED}, 409 {@code CENTER_NOT_ACTIVE}, 503 {@code PAYMENT_NOT_CONFIGURED}, 429
     */
    AiOrderCreated buyNow(UUID studentId, UUID centerId, int credits, UUID requestId, String provider, String promoCode, InvoiceDetails invoice, String locale,
                          String clientIp) {
        AiWallets.Pack pack = wallets.requirePack(credits);
        // Đếm lượt thử mã trước transaction tạo đơn: mã sai làm đơn rollback vẫn bị đếm.
        if (PromoCodes.normalize(promoCode) != null) {
            promos.checkLimit("student", studentId.toString());
        }
        Placed placed = tx.execute(status -> createOrder(studentId, centerId, pack.credits(), pack.vnd(), pack.usdCents(), null, requestId, provider, promoCode,
                invoice, locale));
        return finish(placed, locale, clientIp);
    }

    /** Báo giá một gói Kim cương kèm mã giảm giá của Moov, chưa tạo đơn. Cổng và giá tính như {@link #buyNow}. */
    @Transactional(readOnly = true)
    PromoCodes.PromoQuote promoQuote(UUID studentId, UUID centerId, int credits, String providerChoice, String code) {
        AiWallets.Pack pack = wallets.requirePack(credits);
        String provider = providerChoice != null ? providerChoice : providerOf(centerId);
        requireGateway(provider);
        activeCenter(centerId);
        requireProfile(studentId, centerId);
        Price price = price(provider, pack.vnd(), pack.usdCents());
        return promos.quote(promoUse(studentId, code, price)).quoteIn(price.currency());
    }

    private static PromoCodes.Use promoUse(UUID studentId, String code, Price price) {
        return new PromoCodes.Use(PromoCodes.STUDENT_AI, null, null, code, price.currency(), price.amountMinor(), studentId.toString());
    }

    @Transactional(readOnly = true)
    PageResponse<AiOrder> ordersOf(UUID studentId, Paging paging) {
        // Ví Kim cương là MỘT ví chung mọi trung tâm (V114): phụ huynh thấy đơn nạp của em ở mọi trung tâm.
        long total = jdbc.sql("SELECT count(*) FROM topup_orders WHERE student_id = :student AND kind = 'STUDENT_AI'")
                .param("student", studentId).query(Long.class).single();
        List<AiOrder> items = jdbc.sql("""
                        SELECT id, credits, amount_vnd, provider, currency, amount_minor, promo_code, discount_minor, status, created_at, expires_at, paid_at FROM topup_orders
                         WHERE student_id = :student AND kind = 'STUDENT_AI'
                         ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("student", studentId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> order(rs)).list();
        Map<UUID, InvoiceRequests.InvoiceSummary> summaries = invoices.summary(InvoiceRequests.SELLER_MOOV, InvoiceRequests.ORDER_TOPUP, items.stream()
                .map(o -> new InvoiceRequests.InvoiceOrderState(o.id(), null, o.paidAt(), !("PENDING".equals(o.status()) || "PAID".equals(o.status()))))
                .toList());
        return new PageResponse<>(items.stream().map(o -> o.withInvoice(summaries.get(o.id()))).toList(), paging.page(), paging.size(), total);
    }

    /** @throws ApiException 404 {@code TOPUP_NOT_FOUND} nếu không phải đơn Kim cương của em này */
    void requireOrder(UUID studentId, UUID orderId) {
        if (!jdbc.sql("SELECT EXISTS (SELECT 1 FROM topup_orders WHERE id = :id AND student_id = :student AND kind = 'STUDENT_AI')")
                .param("id", orderId).param("student", studentId).query(Boolean.class).single()) {
            throw orderNotFound();
        }
    }

    /**
     * Phụ huynh xin (hay sửa) hoá đơn cho một đơn Kim cương của con. Khoá dòng đơn như khi chốt tiền, để tiền về cùng lúc không làm người bán lỡ yêu cầu.
     *
     * @throws ApiException 404 {@code TOPUP_NOT_FOUND}; và các lỗi của {@link InvoiceRequests#save}
     */
    @Transactional
    InvoiceRequests.InvoiceSummary saveInvoice(UUID studentId, UUID orderId, InvoiceDetails details) {
        InvoiceRequests.InvoiceOrder order = jdbc.sql("""
                        SELECT id, center_id, credits, currency, amount_minor, discount_minor, status, paid_at FROM topup_orders
                         WHERE id = :id AND student_id = :student AND kind = 'STUDENT_AI' FOR UPDATE""")
                .param("id", orderId).param("student", studentId)
                .query((rs, i) -> TopupService.invoiceOrder(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), TopupService.STUDENT_AI,
                        rs.getInt("credits"), rs.getString("currency"), rs.getLong("amount_minor"), rs.getLong("discount_minor"), rs.getString("status"),
                        rs.getObject("paid_at", OffsetDateTime.class) == null ? null : rs.getObject("paid_at", OffsetDateTime.class).toInstant(), null))
                .optional().orElseThrow(AiOrderService::orderNotFound);
        invoices.save(order, details);
        return invoices.summary(InvoiceRequests.SELLER_MOOV, InvoiceRequests.ORDER_TOPUP, List.of(order.state())).get(orderId);
    }

    private static ApiException orderNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND", "Không tìm thấy đơn nạp.");
    }

    // ── Link trả tiền ─────────────────────────────────────────────────────────

    /**
     * Em chọn gói ở app: tạo link, gửi tới email tài khoản (nếu có) và trả về để app hiện QR. Dùng chung hạn mức {@code ai.orders_per_hour} với việc tạo đơn.
     *
     * @throws ApiException 400 {@code INVALID_PACK}, {@code PACK_NOT_AVAILABLE}, 409 {@code CENTER_NOT_ACTIVE}, 503 {@code PAYMENT_NOT_CONFIGURED}, 429
     */
    @Transactional
    PayLinkCreated createLink(UUID studentId, UUID centerId, int credits, String locale) {
        // Cùng các điều kiện với tạo đơn: nếu không, phụ huynh nhận thư thật với link mà bấm vào chỉ ra lỗi 503 (cổng chưa bật) hay 409.
        String provider = providerOf(centerId);
        requireGateway(provider);
        AiWallets.Pack pack = wallets.requirePack(credits);
        Price price = price(provider, pack.vnd(), pack.usdCents());
        CenterLookup.Brand center = activeCenter(centerId);
        requireProfile(studentId, centerId);
        wallets.lock(studentId);
        limiter.check("ai-order:" + studentId, settings.getInt("ai.orders_per_hour"), Duration.ofHours(1));
        String token = TokenCodec.newRawToken();
        Instant expiresAt = Instant.now().plus(Duration.ofHours(settings.getInt("ai.pay_link_hours")));
        jdbc.sql("""
                        INSERT INTO ai_pay_links (student_id, center_id, token_hash, credits, amount_vnd, amount_usd_cents, expires_at)
                        VALUES (:student, :center, :hash, :credits, :amount, :usd, :expires)""")
                .param("student", studentId).param("center", centerId).param("hash", TokenCodec.hash(token)).param("credits", pack.credits())
                .param("amount", pack.vnd()).param("usd", pack.usdCents()).param("expires", expiresAt.atOffset(ZoneOffset.UTC)).update();
        String url = urls.platform("/pay/ai/" + token);
        boolean emailed = false;
        StudentMailAddresses.Recipient to = mail.forEmail(List.of(studentId)).get(studentId);
        if (to != null) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("payUrl", url);
            params.put("credits", pack.credits());
            params.put("amountVnd", pack.vnd());
            params.put("price", priceText(price, to.locale()));
            params.put("centerName", center.name());
            params.put("hours", settings.getInt("ai.pay_link_hours"));
            outbox.enqueue(to.email(), EmailOutbox.AI_PAY_LINK_TEMPLATE, UiLanguages.normalize(to.locale()), EmailOutbox.branded(params, center.hideMoovBadge()));
            emailed = true;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("credits", pack.credits());
        payload.put("amountVnd", pack.vnd());
        payload.put("currency", price.currency());
        payload.put("amountMinor", price.amountMinor());
        payload.put("emailed", emailed);
        audit.record(AuditLog.ACTOR_STUDENT, studentId, centerId, "ai.pay_link_create", "student", studentId.toString(), payload);
        return new PayLinkCreated(url, expiresAt, pack.credits(), price.amountVnd(), price.currency(), price.amountMinor(), emailed);
    }

    private record Link(UUID id, UUID studentId, UUID centerId, int credits, long amountVnd, Long amountUsdCents, Instant expiresAt, Instant paidAt) {
    }

    /** Link theo token: 404 nếu không có, 410 nếu hết hạn. Token ngẫu nhiên 256 bit nên phân biệt hai trường hợp không giúp ai dò được. */
    private Link requireLink(String token) {
        Link link = jdbc.sql("SELECT id, student_id, center_id, credits, amount_vnd, amount_usd_cents, expires_at, paid_at FROM ai_pay_links WHERE token_hash = :hash")
                .param("hash", TokenCodec.hash(token))
                .query((rs, i) -> new Link(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getInt("credits"),
                        rs.getLong("amount_vnd"), (Long) rs.getObject("amount_usd_cents"), rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("paid_at", OffsetDateTime.class) == null ? null : rs.getObject("paid_at", OffsetDateTime.class).toInstant()))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LINK_NOT_FOUND", "Link trả tiền không đúng."));
        if (!link.expiresAt().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.GONE, "LINK_EXPIRED", "Link trả tiền đã hết hạn, hãy xin con tạo link mới.");
        }
        return link;
    }

    @Transactional(readOnly = true)
    PayLinkInfo linkInfo(String token) {
        Link link = requireLink(token);
        CenterLookup.Brand center = centers.brands(List.of(link.centerId())).get(link.centerId());
        Price price = price(providerOf(link.centerId()), link.amountVnd(), usdOf(link));
        return new PayLinkInfo(link.credits(), price.amountVnd(), price.currency(), price.amountMinor(), center == null ? "" : center.name(), link.expiresAt());
    }

    /**
     * Bấm "Trả tiền" tạo một đơn VNPAY cho link (link VNPAY chỉ sống 15 phút): đơn trước còn PENDING và chưa hết hạn thì DÙNG LẠI nó (không có hai đơn cùng thanh toán được), hết hạn mới tạo đơn mới. Link đã có đơn được thanh toán thì không tạo thêm. Giá là giá CHỤP lúc
     * tạo link (Moov đổi giá sau đó không đổi gói đã báo).
     *
     * @throws ApiException 404 {@code LINK_NOT_FOUND}, 410 {@code LINK_EXPIRED}, 409 {@code LINK_USED}, 400 {@code PACK_NOT_AVAILABLE}, 503 {@code PAYMENT_NOT_CONFIGURED}
     */
    AiOrderCreated checkout(String token, String locale, String clientIp) {
        Placed placed = tx.execute(status -> {
            Link link = requireLink(token);
            if (link.paidAt() != null) {
                throw new ApiException(HttpStatus.CONFLICT, "LINK_USED", "Link này đã được thanh toán.");
            }
            limiter.check("ai-checkout:link:" + link.id(), settings.getInt("ai.checkouts_per_hour"), Duration.ofHours(1));
            return createOrder(link.studentId(), link.centerId(), link.credits(), link.amountVnd(), usdOf(link), link.id(), UUID.randomUUID(), null, null, null, null);
        });
        return finish(placed, locale, clientIp);
    }

    @Transactional(readOnly = true)
    Optional<AiReturnInfo> returnInfo(UUID orderId) {
        return jdbc.sql("""
                SELECT o.status, o.credits, c.slug, o.provider, o.currency, o.amount_minor, o.created_at, o.paid_at, o.failure_code
                FROM topup_orders o JOIN centers c ON c.id = o.center_id WHERE o.id = :id AND o.kind = 'STUDENT_AI'""")
                .param("id", orderId).query((rs, i) -> new AiReturnInfo(rs.getString("status"), rs.getInt("credits"), rs.getString("slug"), rs.getString("provider"), rs.getString("currency"),
                        rs.getLong("amount_minor"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("paid_at", OffsetDateTime.class) == null ? null : rs.getObject("paid_at", OffsetDateTime.class).toInstant(),
                        TopupService.PROMO_REFUSED_CODE.equals(rs.getString("failure_code")))).optional();
    }

    // ── Tạo đơn ───────────────────────────────────────────────────────────────

    /** Chạy trong transaction của người gọi (khoá ví tới hết transaction). Dựng link thanh toán là việc của {@link #finish}, SAU transaction. */
    private Placed createOrder(UUID studentId, UUID centerId, int credits, long amountVnd, Long amountUsdCents, UUID payLinkId, UUID requestId, String providerChoice,
                               String promoCode, InvoiceDetails invoice, String locale) {
        String provider = providerChoice != null ? providerChoice : providerOf(centerId);
        requireGateway(provider);
        activeCenter(centerId);
        requireProfile(studentId, centerId);
        // Khoá dòng ví TRƯỚC khi tra requestId: hai request song song cùng requestId đi lần lượt, bên sau thấy đơn của bên trước (như nạp credit của trung tâm).
        wallets.lock(studentId);
        record Existing(UUID id, String kind, UUID studentId, int credits, String provider, String promoCode, String failureCode) {
        }
        // KHÔNG lọc theo kind: UNIQUE (center_id, request_id) dùng chung với đơn nạp credit của trung tâm, nên requestId của đơn kia cũng phải ra 409 chứ không phải 500.
        Optional<Existing> existing = jdbc.sql("SELECT id, kind, student_id, credits, provider, promo_code, failure_code FROM topup_orders WHERE center_id = :center AND request_id = :request")
                .param("center", centerId).param("request", requestId)
                .query((rs, i) -> new Existing(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getObject("student_id", UUID.class), rs.getInt("credits"), rs.getString("provider"), rs.getString("promo_code"), rs.getString("failure_code"))).optional();
        if (existing.isPresent()) {
            // requestId của người khác hay đơn nạp credit của trung tâm cùng khoá: không trả đơn đó ra.
            if (!"STUDENT_AI".equals(existing.get().kind()) || !studentId.equals(existing.get().studentId()) || existing.get().credits() != credits
                    || (providerChoice != null && !providerChoice.equals(existing.get().provider()))
                    || !Objects.equals(existing.get().promoCode(), PromoCodes.normalize(promoCode))) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
            }
            AiOrder order = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id").param("id", existing.get().id()).query((rs, i) -> order(rs)).single();
            // Khách lùi ra ở VNPAY rồi quay lại: đưa lại đúng link cũ (xem TopupService.payable).
            return new Placed(order, false, TopupService.payable(order.provider(), order.status(), existing.get().failureCode(), order.expiresAt()));
        }
        if (payLinkId != null) {
            // Bấm "Trả tiền" hai lần (hay mở hai tab) khi đơn trước còn sống: dùng lại đơn đó, không tạo đơn thứ hai cùng thanh toán được (trả hai lần cho một gói).
            // Ví đã khoá ở trên nên hai request song song đi lần lượt.
            Optional<AiOrder> open = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE pay_link_id = :link AND status = 'PENDING' AND expires_at > now() ORDER BY created_at DESC LIMIT 1")
                    .param("link", payLinkId).query((rs, i) -> order(rs)).optional();
            if (open.isPresent()) {
                return new Placed(open.get(), false, true);
            }
        }
        // Giá chụp theo cổng của nước trung tâm lúc tạo đơn; gói chưa có giá USD thì không bán ở nước ngoài.
        Price price = price(provider, amountVnd, amountUsdCents);
        InvoiceDetails details = invoice == null ? null : invoices.check(centerId, InvoiceRequests.SELLER_MOOV, invoice);
        limiter.check("ai-order:" + studentId, settings.getInt("ai.orders_per_hour"), Duration.ofHours(1));
        UUID id = UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(settings.getInt(TopupService.CHECKOUT_MINUTES)));
        // Sau khoá dòng ví: thứ tự khoá là ví rồi mới tới mã.
        PromoCodes.Applied promo = PromoCodes.normalize(promoCode) == null ? null
                : promos.reserve(promoUse(studentId, promoCode, price), PromoCodes.ORDER_TOPUP, id, expiresAt);
        long amountMinor = promo == null ? price.amountMinor() : promo.payableMinor();
        long payableVnd = "VND".equals(price.currency()) ? amountMinor / 100 : 0L;
        AiOrder order = jdbc.sql("""
                        INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, provider, currency, amount_minor, provider_ref, kind, student_id, center_share_percent,
                                                  pay_link_id, expires_at, promo_code, discount_minor)
                        VALUES (:id, :center, :request, :credits, :amountVnd, :provider, :currency, :minor, :ref, 'STUDENT_AI', :student, 0, :link, :expires,
                                :promoCode, :discount)
                        RETURNING """ + " " + COLUMNS)
                .param("id", id).param("center", centerId).param("request", requestId).param("credits", credits).param("amountVnd", payableVnd)
                .param("provider", price.provider()).param("currency", price.currency()).param("minor", amountMinor).param("ref", id.toString().replace("-", ""))
                .param("promoCode", promo == null ? null : promo.code()).param("discount", promo == null ? 0L : promo.discountMinor())
                .param("student", studentId).param("link", payLinkId).param("expires", expiresAt.atOffset(ZoneOffset.UTC))
                .query((rs, i) -> order(rs)).single();
        if (details != null) {
            invoices.save(TopupService.invoiceOrder(id, centerId, TopupService.STUDENT_AI, credits, price.currency(), amountMinor, order.discountMinor(),
                    order.status(), null, locale), details);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("credits", credits);
        payload.put("amountVnd", payableVnd);
        payload.put("provider", price.provider());
        payload.put("currency", price.currency());
        payload.put("amountMinor", amountMinor);
        payload.put("viaLink", payLinkId != null);
        if (promo != null) {
            payload.put("promoCode", promo.code());
            payload.put("discountMinor", promo.discountMinor());
        }
        audit.record(AuditLog.ACTOR_STUDENT, studentId, centerId, "ai.topup_create", "topup_order", id.toString(), payload);
        return new Placed(order, true, true);
    }

    private static final String COLUMNS = "id, credits, amount_vnd, provider, currency, amount_minor, promo_code, discount_minor, status, created_at, expires_at, paid_at";

    /** Dựng link thanh toán cho đơn còn chờ trả, NGOÀI transaction (PayPal là HTTP ra ngoài). */
    private AiOrderCreated finish(Placed placed, String locale, String clientIp) {
        return new AiOrderCreated(placed.order(), placed.payable() ? checkoutUrl(placed.order(), locale, clientIp) : null, placed.created());
    }

    private String checkoutUrl(AiOrder order, String locale, String clientIp) {
        String ref = order.id().toString().replace("-", "");
        String description = "Nap " + order.credits() + " Kim cuong Moov App";
        if ("VNPAY".equals(order.provider())) {
            return gateway.checkoutUrl(new PaymentGateway.Checkout(ref, order.amountVnd(), description, clientIp, locale, urls.platform("/payments/ai/" + order.id()),
                    order.createdAt(), order.expiresAt()));
        }
        // PayPal: một đơn PayPal cho mỗi đơn của ta (link duyệt lưu ở checkout_url), như nạp credit của trung tâm.
        Optional<String> saved = jdbc.sql("SELECT checkout_url FROM topup_orders WHERE id = :id").param("id", order.id()).query(String.class).optional();
        if (saved.isPresent()) {
            return saved.get();
        }
        PaypalGateway.Checkout created;
        try {
            created = paypal.create(new PaymentGateway.Checkout(ref, "USD", order.amountMinor(), description, clientIp, locale,
                    urls.platform("/api/public/payments/paypal/return/" + order.id()), order.createdAt(), order.expiresAt()));
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_UNAVAILABLE", "Không tạo được thanh toán PayPal, hãy thử lại sau ít phút.");
        }
        jdbc.sql("UPDATE topup_orders SET provider_ref = :ref, checkout_url = :url WHERE id = :id AND provider = 'PAYPAL' AND checkout_url IS NULL")
                .param("ref", created.providerRef()).param("url", created.approvalUrl()).param("id", order.id()).update();
        return jdbc.sql("SELECT checkout_url FROM topup_orders WHERE id = :id").param("id", order.id()).query(String.class).single();
    }

    /** VN trả VNPAY (VND), nước khác trả PayPal (USD): cùng luật với nạp credit của trung tâm. */
    private String providerOf(UUID centerId) {
        return "VN".equals(centers.billingCountry(centerId).orElse(null)) ? "VNPAY" : "PAYPAL";
    }

    /** Giá USD đã chụp vào link; link tạo trước V81 chưa có thì lấy giá hiện hành của gói (nếu gói có), để link còn hạn không chết ở trung tâm nước ngoài. */
    private Long usdOf(Link link) {
        if (link.amountUsdCents() != null) {
            return link.amountUsdCents();
        }
        return wallets.packs().stream().filter(pack -> pack.credits() == link.credits()).map(AiWallets.Pack::usdCents).findFirst().orElse(null);
    }

    private static Price price(String provider, long vnd, Long usdCents) {
        if ("VNPAY".equals(provider)) {
            return new Price(provider, "VND", vnd * 100L, vnd);
        }
        if (usdCents == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PACK_NOT_AVAILABLE", "Gói Kim cương này chưa bán ở nước của trung tâm.");
        }
        return new Price(provider, "USD", usdCents, 0L);
    }

    /** Giá để ghi vào email: "79000 đồng" / "79000 VND" / "$3.49". */
    private static String priceText(Price price, String lang) {
        if ("USD".equals(price.currency())) {
            return String.format(java.util.Locale.ROOT, "$%d.%02d", price.amountMinor() / 100, price.amountMinor() % 100);
        }
        return UiTexts.of(lang).get("money.vnd", "amount", price.amountVnd());
    }

    private void requireGateway(String provider) {
        boolean configured = "VNPAY".equals(provider) ? gateway.configured() : paypal.configured();
        if (!configured) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_CONFIGURED", "Nạp Kim cương chưa được bật.");
        }
    }

    /**
     * Em phải có khoá ở trung tâm này (như bảng xếp hạng, biệt danh): đổi Host sang trung tâm em chưa vào thì không tạo link hay đơn. Ví Kim cương là ví CHUNG
     * (V114) nên tiền không mất nơi nào, nhưng cổng thanh toán, tiền tệ, thương hiệu và Điều khoản của đơn là của trung tâm ở Host: không để người ngoài tạo đơn
     * qua trung tâm tuỳ ý (và đơn ghi nhận mua ở trung tâm nào).
     */
    private void requireProfile(UUID studentId, UUID centerId) {
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
    }

    /** Trung tâm còn hoạt động (không khoá dòng {@code centers}, xem Javadoc lớp). */
    private CenterLookup.Brand activeCenter(UUID centerId) {
        CenterLookup.Brand center = centers.brands(List.of(centerId)).get(centerId);
        if (center == null || !"ACTIVE".equals(center.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "CENTER_NOT_ACTIVE", "Trung tâm tạm ngừng hoạt động nên chưa nạp Kim cương được.");
        }
        return center;
    }

    private static AiOrder order(java.sql.ResultSet rs) throws java.sql.SQLException {
        OffsetDateTime paid = rs.getObject("paid_at", OffsetDateTime.class);
        return new AiOrder(rs.getObject("id", UUID.class), rs.getInt("credits"), rs.getLong("amount_vnd"), rs.getString("provider"), rs.getString("currency"), rs.getLong("amount_minor"),
                rs.getString("promo_code"), rs.getLong("discount_minor"), rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getObject("expires_at", OffsetDateTime.class).toInstant(), paid == null ? null : paid.toInstant(), null);
    }
}
