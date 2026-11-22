package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.StudentMailAddresses;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private static final Duration PAYMENT_WINDOW = TopupService.PAYMENT_WINDOW;

    record AiOrder(UUID id, int credits, long amountVnd, String status, Instant createdAt, Instant expiresAt, Instant paidAt) {
    }

    /** @param paymentUrl null nếu đơn không còn chờ thanh toán (gửi lặp sau khi đã trả hay hết hạn) */
    record AiOrderCreated(AiOrder order, String paymentUrl, boolean created) {
    }

    /** @param url link đầy đủ để hiện QR; có token nên chỉ trả cho học sinh vừa tạo */
    record PayLinkCreated(String url, Instant expiresAt, int credits, long amountVnd, boolean emailed) {
    }

    /** Trang trả tiền công khai: gói và tên trung tâm, KHÔNG có dữ liệu nào của em. */
    record PayLinkInfo(int credits, long amountVnd, String centerName, Instant expiresAt) {
    }

    record AiReturnInfo(String status, int credits, String centerSlug) {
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

    AiOrderService(JdbcClient jdbc, PaymentGateway gateway, AiWallets wallets, CenterLookup centers, PlatformSettings settings, RateLimiter limiter, AuditLog audit,
                   AppUrls urls, EmailOutbox outbox, StudentMailAddresses mail, StudentEnrollments enrollments) {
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
     * @throws ApiException 400 {@code INVALID_PACK}, 409 {@code IDEMPOTENCY_KEY_REUSED}, 409 {@code CENTER_NOT_ACTIVE}, 503 {@code PAYMENT_NOT_CONFIGURED}, 429
     */
    @Transactional
    AiOrderCreated buyNow(UUID studentId, UUID centerId, int credits, UUID requestId, String locale, String clientIp) {
        AiWallets.Pack pack = wallets.requirePack(credits);
        return createOrder(studentId, centerId, pack.credits(), pack.vnd(), null, requestId, locale, clientIp);
    }

    @Transactional(readOnly = true)
    PageResponse<AiOrder> ordersOf(UUID studentId, UUID centerId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM topup_orders WHERE student_id = :student AND center_id = :center AND kind = 'STUDENT_AI'")
                .param("student", studentId).param("center", centerId).query(Long.class).single();
        List<AiOrder> items = jdbc.sql("""
                        SELECT id, credits, amount_vnd, status, created_at, expires_at, paid_at FROM topup_orders
                         WHERE student_id = :student AND center_id = :center AND kind = 'STUDENT_AI'
                         ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("student", studentId).param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> order(rs)).list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    // ── Link trả tiền ─────────────────────────────────────────────────────────

    /**
     * Em chọn gói ở app: tạo link, gửi tới email tài khoản (nếu có) và trả về để app hiện QR. Dùng chung hạn mức {@code ai.orders_per_hour} với việc tạo đơn.
     *
     * @throws ApiException 400 {@code INVALID_PACK}, 409 {@code CENTER_NOT_ACTIVE}, 429
     */
    @Transactional
    PayLinkCreated createLink(UUID studentId, UUID centerId, int credits, String locale) {
        // Cùng các điều kiện với tạo đơn: nếu không, phụ huynh nhận thư thật với link mà bấm vào chỉ ra lỗi 503 (cổng chưa bật) hay 409.
        requireGateway();
        AiWallets.Pack pack = wallets.requirePack(credits);
        CenterLookup.Brand center = activeCenter(centerId);
        requireProfile(studentId, centerId);
        wallets.lock(studentId, centerId);
        limiter.check("ai-order:" + studentId, settings.getInt("ai.orders_per_hour"), Duration.ofHours(1));
        String token = TokenCodec.newRawToken();
        Instant expiresAt = Instant.now().plus(Duration.ofHours(settings.getInt("ai.pay_link_hours")));
        jdbc.sql("""
                        INSERT INTO ai_pay_links (student_id, center_id, token_hash, credits, amount_vnd, expires_at)
                        VALUES (:student, :center, :hash, :credits, :amount, :expires)""")
                .param("student", studentId).param("center", centerId).param("hash", TokenCodec.hash(token)).param("credits", pack.credits())
                .param("amount", pack.vnd()).param("expires", expiresAt.atOffset(ZoneOffset.UTC)).update();
        String url = urls.platform("/pay/ai/" + token);
        boolean emailed = false;
        StudentMailAddresses.Recipient to = mail.forEmail(List.of(studentId)).get(studentId);
        if (to != null) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("payUrl", url);
            params.put("credits", pack.credits());
            params.put("amountVnd", pack.vnd());
            params.put("centerName", center.name());
            params.put("hours", settings.getInt("ai.pay_link_hours"));
            outbox.enqueue(to.email(), EmailOutbox.AI_PAY_LINK_TEMPLATE, "en".equals(to.locale()) ? "en" : "vi", params);
            emailed = true;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("credits", pack.credits());
        payload.put("amountVnd", pack.vnd());
        payload.put("emailed", emailed);
        audit.record(AuditLog.ACTOR_STUDENT, studentId, centerId, "ai.pay_link_create", "student", studentId.toString(), payload);
        return new PayLinkCreated(url, expiresAt, pack.credits(), pack.vnd(), emailed);
    }

    private record Link(UUID id, UUID studentId, UUID centerId, int credits, long amountVnd, Instant expiresAt, Instant paidAt) {
    }

    /** Link theo token: 404 nếu không có, 410 nếu hết hạn. Token ngẫu nhiên 256 bit nên phân biệt hai trường hợp không giúp ai dò được. */
    private Link requireLink(String token) {
        Link link = jdbc.sql("SELECT id, student_id, center_id, credits, amount_vnd, expires_at, paid_at FROM ai_pay_links WHERE token_hash = :hash")
                .param("hash", TokenCodec.hash(token))
                .query((rs, i) -> new Link(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getInt("credits"),
                        rs.getLong("amount_vnd"), rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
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
        return new PayLinkInfo(link.credits(), link.amountVnd(), center == null ? "" : center.name(), link.expiresAt());
    }

    /**
     * Bấm "Trả tiền" tạo một đơn VNPAY cho link (link VNPAY chỉ sống 15 phút): đơn trước còn PENDING và chưa hết hạn thì DÙNG LẠI nó (không có hai đơn cùng thanh toán được), hết hạn mới tạo đơn mới. Link đã có đơn được thanh toán thì không tạo thêm. Giá là giá CHỤP lúc
     * tạo link (Moov đổi giá sau đó không đổi gói đã báo).
     *
     * @throws ApiException 404 {@code LINK_NOT_FOUND}, 410 {@code LINK_EXPIRED}, 409 {@code LINK_USED}
     */
    @Transactional
    AiOrderCreated checkout(String token, String locale, String clientIp) {
        Link link = requireLink(token);
        if (link.paidAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "LINK_USED", "Link này đã được thanh toán.");
        }
        limiter.check("ai-checkout:link:" + link.id(), settings.getInt("ai.checkouts_per_hour"), Duration.ofHours(1));
        return createOrder(link.studentId(), link.centerId(), link.credits(), link.amountVnd(), link.id(), UUID.randomUUID(), locale, clientIp);
    }

    @Transactional(readOnly = true)
    Optional<AiReturnInfo> returnInfo(UUID orderId) {
        return jdbc.sql("SELECT o.status, o.credits, c.slug FROM topup_orders o JOIN centers c ON c.id = o.center_id WHERE o.id = :id AND o.kind = 'STUDENT_AI'")
                .param("id", orderId).query((rs, i) -> new AiReturnInfo(rs.getString("status"), rs.getInt("credits"), rs.getString("slug"))).optional();
    }

    // ── Tạo đơn ───────────────────────────────────────────────────────────────

    private AiOrderCreated createOrder(UUID studentId, UUID centerId, int credits, long amountVnd, UUID payLinkId, UUID requestId, String locale, String clientIp) {
        requireGateway();
        activeCenter(centerId);
        requireProfile(studentId, centerId);
        // Khoá dòng ví TRƯỚC khi tra requestId: hai request song song cùng requestId đi lần lượt, bên sau thấy đơn của bên trước (như nạp credit của trung tâm).
        wallets.lock(studentId, centerId);
        record Existing(UUID id, String kind, UUID studentId, int credits, String status, Instant expiresAt) {
        }
        // KHÔNG lọc theo kind: UNIQUE (center_id, request_id) dùng chung với đơn nạp credit của trung tâm, nên requestId của đơn kia cũng phải ra 409 chứ không phải 500.
        Optional<Existing> existing = jdbc.sql("SELECT id, kind, student_id, credits, status, expires_at FROM topup_orders WHERE center_id = :center AND request_id = :request")
                .param("center", centerId).param("request", requestId)
                .query((rs, i) -> new Existing(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getObject("student_id", UUID.class), rs.getInt("credits"), rs.getString("status"),
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant())).optional();
        if (existing.isPresent()) {
            // requestId của người khác hay đơn nạp credit của trung tâm cùng khoá: không trả đơn đó ra.
            if (!"STUDENT_AI".equals(existing.get().kind()) || !studentId.equals(existing.get().studentId()) || existing.get().credits() != credits) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
            }
            AiOrder order = jdbc.sql("SELECT id, credits, amount_vnd, status, created_at, expires_at, paid_at FROM topup_orders WHERE id = :id").param("id", existing.get().id())
                    .query((rs, i) -> order(rs)).single();
            boolean payable = "PENDING".equals(order.status()) && order.expiresAt().isAfter(Instant.now());
            return new AiOrderCreated(order, payable ? checkoutUrl(order, locale, clientIp) : null, false);
        }
        if (payLinkId != null) {
            // Bấm "Trả tiền" hai lần (hay mở hai tab) khi đơn trước còn sống: dùng lại đơn đó, không tạo đơn thứ hai cùng thanh toán được (trả hai lần cho một gói).
            // Ví đã khoá ở trên nên hai request song song đi lần lượt.
            Optional<AiOrder> open = jdbc.sql("""
                            SELECT id, credits, amount_vnd, status, created_at, expires_at, paid_at FROM topup_orders
                             WHERE pay_link_id = :link AND status = 'PENDING' AND expires_at > now() ORDER BY created_at DESC LIMIT 1""")
                    .param("link", payLinkId).query((rs, i) -> order(rs)).optional();
            if (open.isPresent()) {
                return new AiOrderCreated(open.get(), checkoutUrl(open.get(), locale, clientIp), false);
            }
        }
        limiter.check("ai-order:" + studentId, settings.getInt("ai.orders_per_hour"), Duration.ofHours(1));
        UUID id = UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(PAYMENT_WINDOW);
        int percent = settings.getInt("ai.center_share_percent");
        AiOrder order = jdbc.sql("""
                        INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, kind, student_id, center_share_percent, pay_link_id, expires_at)
                        VALUES (:id, :center, :request, :credits, :amount, 'STUDENT_AI', :student, :percent, :link, :expires)
                        RETURNING id, credits, amount_vnd, status, created_at, expires_at, paid_at""")
                .param("id", id).param("center", centerId).param("request", requestId).param("credits", credits).param("amount", amountVnd)
                .param("student", studentId).param("percent", percent).param("link", payLinkId).param("expires", expiresAt.atOffset(ZoneOffset.UTC))
                .query((rs, i) -> order(rs)).single();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("credits", credits);
        payload.put("amountVnd", amountVnd);
        payload.put("centerSharePercent", percent);
        payload.put("viaLink", payLinkId != null);
        audit.record(AuditLog.ACTOR_STUDENT, studentId, centerId, "ai.topup_create", "topup_order", id.toString(), payload);
        return new AiOrderCreated(order, checkoutUrl(order, locale, clientIp), true);
    }

    private String checkoutUrl(AiOrder order, String locale, String clientIp) {
        return gateway.checkoutUrl(new PaymentGateway.Checkout(order.id().toString().replace("-", ""), order.amountVnd(), "Nap " + order.credits() + " AI credit Moov App",
                clientIp, locale, urls.platform("/payments/ai/" + order.id()), order.createdAt(), order.expiresAt()));
    }

    private void requireGateway() {
        if (!gateway.configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_CONFIGURED", "Nạp AI Credit chưa được bật.");
        }
    }

    /**
     * Em phải có khoá ở trung tâm này (như bảng xếp hạng, biệt danh): đổi Host sang trung tâm em chưa vào thì không tạo ví, link hay đơn, nếu không phụ huynh
     * trả tiền thật vào một ví em không dùng được và 20% chảy vào doanh thu của một trung tâm lạ.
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
            throw new ApiException(HttpStatus.CONFLICT, "CENTER_NOT_ACTIVE", "Trung tâm tạm ngừng hoạt động nên chưa nạp AI Credit được.");
        }
        return center;
    }

    private static AiOrder order(java.sql.ResultSet rs) throws java.sql.SQLException {
        OffsetDateTime paid = rs.getObject("paid_at", OffsetDateTime.class);
        return new AiOrder(rs.getObject("id", UUID.class), rs.getInt("credits"), rs.getLong("amount_vnd"), rs.getString("status"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getObject("expires_at", OffsetDateTime.class).toInstant(), paid == null ? null : paid.toInstant());
    }
}
