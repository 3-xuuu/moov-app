package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.payment.internal.PaymentGateway.Kind;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.promo.PromoCodes;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.beans.factory.annotation.Autowired;
import com.moovpark.moovapp.payment.CourseOrderSettlement;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Nạp credit qua VNPAY (B8, plan mục 4.10 "Nạp credit"): tạo đơn, và CHỐT kết quả thanh toán ({@link #settle}) cho cả IPN
 * lẫn đối soát.
 *
 * <p>Quy tắc về tiền (AGENTS.md, quy tắc 4):</p>
 * <ul>
 *   <li>Credit chỉ được cộng ở MỘT chỗ: {@link #settle}, trong cùng transaction với việc khoá dòng đơn và đổi sang PAID.
 *       Dòng sổ {@code TOPUP} khoá {@code topup:<orderId>} (UNIQUE) là lớp chặn thứ hai nếu có lỗi lập trình.</li>
 *   <li>Số tiền cổng báo phải BẰNG {@code amount_minor}. Lệch thì không cộng gì. Đơn có mã giảm giá ({@link PromoCodes}) thì đó là số ĐÃ giảm;
 *       số code nhận được không đổi.</li>
 *   <li>Giá, gói nạp đọc từ {@code platform_settings} và chụp vào đơn lúc tạo.</li>
 *   <li>Thanh toán thành công được nhận từ mọi trạng thái trừ PAID (xem V19): tiền đã thu thì phải cộng credit.</li>
 *   <li>PayPal thì TA là người thu tiền (capture), nên đơn có mã giảm giá phải giữ lại được lượt mã trước mỗi lần capture ({@link #captureHeld}).</li>
 * </ul>
 */
@Service
class TopupService {

    private static final Logger log = LoggerFactory.getLogger(TopupService.class);

    /** Số phút link thanh toán của Moov (nạp credit, Kim cương, khoá học) còn trả được; chụp vào đơn lúc tạo nên đổi setting không đụng đơn cũ. */
    static final String CHECKOUT_MINUTES = "payment.checkout_minutes";
    /** Đơn không ai trả: sau hạn thanh toán cộng chừng này, nếu VNPAY nói không có giao dịch thì đóng (EXPIRED). */
    private static final Duration EXPIRE_GRACE = Duration.ofMinutes(30);
    /** Hỏi mãi mà VNPAY không trả lời rõ thì sau chừng này bỏ đơn (EXPIRED); IPN thành công đến trễ vẫn cộng được. */
    private static final Duration GIVE_UP_AFTER = Duration.ofDays(2);
    /** {@code failure_code} của đơn PayPal bị từ chối capture vì mã giảm giá đã hết lượt: đóng hẳn, không bao giờ capture nữa. */
    static final String PROMO_REFUSED_CODE = "PROMO";
    /** Lượt mã giữ lại trước khi capture: đủ cho lời gọi PayPal và việc chốt đơn. */
    static final Duration CAPTURE_HOLD = Duration.ofMinutes(10);
    /** Khoảng số tiền VNPAY nhận mỗi giao dịch (VND). */
    static final long MIN_AMOUNT_VND = 5_000L;
    static final long MAX_AMOUNT_VND = 500_000_000L;

    enum Outcome {
        /** Vừa cộng credit. */
        CONFIRMED,
        /** Đơn đã PAID từ trước (IPN gọi lặp). */
        ALREADY_PAID,
        NOT_FOUND,
        /** Cổng báo thành công nhưng số tiền lệch với đơn: không cộng. */
        AMOUNT_MISMATCH,
        /** Cổng báo thất bại hay khách huỷ: đã ghi nhận. */
        RECORDED,
        /** Dữ liệu không tin được. */
        INVALID,
        /** Chưa có gì để đổi (hỏi chưa ra kết quả). */
        UNCHANGED
    }

    /** @param amountMinor số tiền theo đơn vị nhỏ nhất của {@code currency} (VND x 100, hoặc cent USD); {@code amountVnd} là 0 với đơn không phải VND */
    /**
     * @param invoice      trạng thái hoá đơn, chỉ có ở các API đọc đơn (null ở phản hồi tạo đơn)
     * @param promoRefused PayPal không thu vì mã giảm giá đã hết lượt: đơn này đóng hẳn, không phải "đang xác nhận"
     */
    record OrderView(UUID id, int credits, long amountVnd, String currency, long amountMinor, String promoCode, long discountMinor, String status,
                     Instant createdAt, Instant expiresAt, Instant paidAt, InvoiceRequests.InvoiceSummary invoice, boolean promoRefused) {
    }

    /** @param paymentUrl null nếu đơn không còn chờ thanh toán (lần gửi lặp sau khi đã trả hay hết hạn) */
    record Created(OrderView order, String paymentUrl, boolean created) {
    }

    /**
     * @param provider  cổng của trung tâm này (VNPAY hoặc PAYPAL), theo nước thanh toán
     * @param currency  tiền của cổng đó (VND hoặc USD)
     * @param unitPrice giá một credit: đồng (VND) hoặc cent (USD). Form hiện giá theo đây, không theo {@code vndPerCredit}
     * @param invoice   có nhận yêu cầu xuất hoá đơn cho đơn nạp không
     */
    record Options(List<Integer> packages, int vndPerCredit, boolean available, String provider, String currency, int unitPrice,
                   InvoiceRequests.InvoiceOptions invoice) {
    }

    /** Loại đơn (V46): trung tâm nạp credit hay phụ huynh nạp AI Credit cho một em. */
    static final String CENTER_CREDIT = "CENTER_CREDIT";
    static final String STUDENT_AI = "STUDENT_AI";
    /** V96: vỏ thanh toán của một đơn mua khoá (module shop). Không cộng credit. */
    static final String COURSE = "COURSE";

    private record Row(UUID id, UUID centerId, int credits, long amountVnd, String provider, String currency, long amountMinor,
                       String providerRef, String status, Instant createdAt, Instant expiresAt,
                       Instant paidAt, String failureCode, String kind, UUID studentId, Integer centerSharePercent, UUID payLinkId,
                       String checkoutUrl, UUID courseOrderId, String promoCode, long discountMinor) {
    }

    /** {@code failure_code} của đơn mà cổng báo thành công nhưng số tiền lệch (không phải mã của cổng). */
    private static final String AMOUNT_MISMATCH_CODE = "AMOUNT";

    private static final String COLUMNS = "id, center_id, credits, amount_vnd, provider, currency, amount_minor, provider_ref, status, created_at, expires_at, paid_at, failure_code, kind, student_id, center_share_percent, pay_link_id, checkout_url, course_order_id, promo_code, discount_minor";

    private final JdbcClient jdbc;
    private final PaymentGateway gateway;
    private final PaypalGateway paypal;
    private final CenterStatusGuard centerStatus;
    private final CreditLedger ledger;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final AppUrls urls;
    private final AiWallets aiWallets;
    /** Cài đặt ở module shop (K1b): chốt đơn mua khoá khi cổng báo đã trả. */
    private final CourseOrderSettlement courseSettlement;
    private final PromoCodes promos;
    private final InvoiceRequests invoices;
    private final StaffNotices notices;

    TopupService(JdbcClient jdbc, PaymentGateway gateway, PaypalGateway paypal, CenterStatusGuard centerStatus, CreditLedger ledger,
                 PlatformSettings settings, RateLimiter limiter, AuditLog audit, AppUrls urls, AiWallets aiWallets,
                 CourseOrderSettlement courseSettlement, PromoCodes promos, InvoiceRequests invoices, StaffNotices notices) {
        this.promos = promos;
        this.invoices = invoices;
        this.notices = notices;
        this.courseSettlement = courseSettlement;
        this.paypal = paypal;
        this.aiWallets = aiWallets;
        this.jdbc = jdbc;
        this.gateway = gateway;
        this.centerStatus = centerStatus;
        this.ledger = ledger;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.urls = urls;
    }

    /** Chính bean này qua proxy: để các luồng PayPal gọi {@link #settle} có transaction (xem capturePaypal). */
    @Autowired
    @Lazy
    private TopupService self;

    Options options(CenterAccess.Context context) {
        String provider = providerOf(context);
        boolean vnpay = "VNPAY".equals(provider);
        return new Options(packages(), settings.getInt("topup.vnd_per_credit"), configured(provider), provider, vnpay ? "VND" : "USD",
                settings.getInt(vnpay ? "topup.vnd_per_credit" : "topup.usd_cents_per_credit"),
                invoices.options(context.centerId(), InvoiceRequests.SELLER_MOOV));
    }

    // ── Tạo đơn ───────────────────────────────────────────────────────────────

    /**
     * Một transaction ngắn: khoá dòng {@code centers} (đòi ACTIVE), tra {@code requestId}, chèn đơn PENDING. Dựng link là phép tính cục bộ, không
     * gọi mạng. {@code requestId} do giao diện sinh mỗi lần mở form: gửi lặp thì trả đơn cũ, không tạo đơn thứ hai.
     *
     * @param promoCode mã giảm giá của Moov, null hay trống là không dùng; hạn mức dò mã do người gọi đếm ({@link PromoCodes#checkLimit})
     * @param invoice   yêu cầu xuất hoá đơn, null là không; gửi lặp thì bỏ qua (lượt đầu đã ghi)
     */
    @Transactional
    Created create(CenterAccess.Context context, int credits, String promoCode, UUID requestId, InvoiceDetails invoice, String clientIp) {
        // Khoá dòng centers TRƯỚC khi tra requestId: hai request song song cùng requestId (bấm đúp, mạng lỗi gửi lại) đi lần
        // lượt, bên sau thấy đơn của bên trước và trả đơn đó, thay vì cùng vượt qua bước tra rồi một bên nổ UNIQUE (500).
        centerStatus.lockActive(context.centerId());
        // Nước thanh toán đọc LẠI sau khi có khoá: `context` đã nạp trước lúc chờ khoá, mà đổi nước (BrandingService) cũng giữ khoá này.
        // Dùng giá trị cũ thì đơn VNPAY/VND có thể được chèn cho trung tâm vừa đổi sang PayPal.
        String country = jdbc.sql("SELECT billing_country FROM centers WHERE id = :id").param("id", context.centerId()).query(String.class).single();
        String provider = providerOf(country);
        Optional<Row> existing = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE center_id = :center AND request_id = :request")
                .param("center", context.centerId()).param("request", requestId).query(TopupService::mapRow).optional();
        if (existing.isPresent() && !CENTER_CREDIT.equals(existing.get().kind())) {
            // requestId này đã là của một đơn nạp AI (V46, cùng không gian UNIQUE theo trung tâm): không trả đơn của học sinh ra cho chủ trung tâm.
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
        }
        if (existing.isPresent()) {
            return replay(existing.get(), credits, PromoCodes.normalize(promoCode));
        }
        // Chỉ đơn MỚI cần cổng của nước hiện tại đã cấu hình; gửi lặp đơn cũ (của cổng khác sau khi đổi nước) vẫn trả đơn đó.
        if (!configured(provider)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_CONFIGURED", "Nạp code chưa được bật.");
        }
        Price price = price(provider, credits);
        InvoiceDetails details = invoice == null ? null : invoices.check(context.centerId(), InvoiceRequests.SELLER_MOOV, invoice);
        limiter.check("topup-create:" + context.centerId(), settings.getInt("topup.orders_per_hour"), Duration.ofHours(1));

        UUID id = UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(settings.getInt(CHECKOUT_MINUTES)));
        // Sau khoá dòng centers: thứ tự khoá là trung tâm rồi mới tới mã.
        PromoCodes.Applied promo = PromoCodes.normalize(promoCode) == null ? null
                : promos.reserve(promoUse(context.centerId(), promoCode, price), PromoCodes.ORDER_TOPUP, id, expiresAt);
        long amountMinor = promo == null ? price.listMinor() : promo.payableMinor();
        long amountVnd = "VND".equals(price.currency()) ? amountMinor / 100 : 0L;
        Row row = jdbc.sql("""
                        INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, provider, currency, amount_minor, provider_ref, created_by, expires_at,
                                                  promo_code, discount_minor)
                        VALUES (:id, :center, :request, :credits, :amount, :provider, :currency, :minor, :providerRef, :staff, :expires, :promoCode, :discount)
                        RETURNING """ + " " + COLUMNS)
                .param("id", id).param("center", context.centerId()).param("request", requestId).param("credits", credits)
                .param("amount", amountVnd).param("provider", provider).param("currency", price.currency())
                .param("minor", amountMinor).param("providerRef", id.toString().replace("-", ""))
                .param("staff", context.staffId()).param("expires", expiresAt.atOffset(java.time.ZoneOffset.UTC))
                .param("promoCode", promo == null ? null : promo.code()).param("discount", promo == null ? 0L : promo.discountMinor())
                .query(TopupService::mapRow).single();

        if (details != null) {
            invoices.save(invoiceOrder(row.id(), context.centerId(), CENTER_CREDIT, credits, row.currency(), amountMinor, row.discountMinor(), row.status(),
                    null, context.locale()), details);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("credits", credits);
        payload.put("amountVnd", amountVnd);
        payload.put("provider", provider);
        payload.put("currency", row.currency());
        payload.put("amountMinor", amountMinor);
        if (promo != null) {
            payload.put("promoCode", promo.code());
            payload.put("discountMinor", promo.discountMinor());
        }
        audit.record(AuditLog.ACTOR_STAFF, context.staffId(), context.centerId(), "credit.topup_create", "topup_order", id.toString(), payload);
        return new Created(view(row, null), null, true);
    }

    /** Báo giá một mức nạp kèm mã giảm giá, chưa tạo đơn. Mức nạp và giá tính như {@link #create}. */
    @Transactional(readOnly = true)
    PromoCodes.PromoQuote promoQuote(CenterAccess.Context context, int credits, String code) {
        Price price = price(providerOf(context), credits);
        return promos.quote(promoUse(context.centerId(), code, price)).quoteIn(price.currency());
    }

    private static PromoCodes.Use promoUse(UUID centerId, String code, Price price) {
        return new PromoCodes.Use(PromoCodes.CENTER_CREDIT, null, centerId, code, price.currency(), price.listMinor(), centerId.toString());
    }

    /** Giá TRƯỚC giảm của một mức nạp theo cổng. */
    private record Price(String currency, long listMinor) {
    }

    private Price price(String provider, int credits) {
        if (!packages().contains(credits)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PACKAGE", "Mức nạp này không có trong danh sách.");
        }
        boolean vnpay = "VNPAY".equals(provider);
        long amountVnd = vnpay ? (long) credits * settings.getInt("topup.vnd_per_credit") : 0L;
        long amountMinor = vnpay ? amountVnd * 100L : (long) credits * settings.getInt("topup.usd_cents_per_credit");
        if ((vnpay && (amountVnd < MIN_AMOUNT_VND || amountVnd > MAX_AMOUNT_VND)) || amountMinor <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_AMOUNT", "Số tiền ngoài khoảng cổng thanh toán nhận.");
        }
        return new Price(vnpay ? "VND" : "USD", amountMinor);
    }

    private Created replay(Row existing, int credits, String promoCode) {
        if (existing.credits() != credits || !Objects.equals(existing.promoCode(), promoCode)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
        }
        return new Created(view(existing, null), null, false);
    }

    /**
     * Đơn còn đưa link cho khách được: đang chờ; riêng VNPAY thì cả đơn vừa hỏng hoặc bị khách huỷ mà link chưa hết hạn (VNPAY cho trả lại trên CÙNG link,
     * và đơn đó vẫn giữ lượt mã giảm giá của khách). PayPal bị từ chối thì link đó chết hẳn. Đơn lệch số tiền thì không: phải có người xem.
     */
    static boolean payable(String provider, String status, String failureCode, Instant expiresAt) {
        return expiresAt.isAfter(Instant.now()) && ("PENDING".equals(status)
                || ("VNPAY".equals(provider) && ("FAILED".equals(status) || "CANCELLED".equals(status)) && !AMOUNT_MISMATCH_CODE.equals(failureCode)));
    }

    /** Gọi SAU transaction tạo đơn: PayPal là HTTP ra ngoài, không được giữ khoá DB trong lúc chờ. */
    String paymentUrl(CenterAccess.Context context, UUID orderId, String clientIp) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id")
                .param("id", orderId).query(TopupService::mapRow).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND", "Không tìm thấy đơn nạp."));
        if (!payable(row.provider(), row.status(), row.failureCode(), row.expiresAt())) {
            return null;
        }
        PaymentGateway.Checkout checkout = new PaymentGateway.Checkout(row.id().toString().replace("-", ""), row.currency(), row.amountMinor(),
                "Moov App code " + row.credits(), clientIp, context.locale(),
                "PAYPAL".equals(row.provider()) ? urls.platform("/api/public/payments/paypal/return/" + row.id()) : urls.platform("/payments/topup/" + row.id()),
                row.createdAt(), row.expiresAt());
        if ("VNPAY".equals(row.provider())) {
            return gateway.checkoutUrl(checkout);
        }
        if (row.checkoutUrl() != null) {
            return row.checkoutUrl();
        }
        PaypalGateway.Checkout paypalCheckout = paypal.create(checkout);
        jdbc.sql("UPDATE topup_orders SET provider_ref = :ref, checkout_url = :url WHERE id = :id AND provider = 'PAYPAL' AND checkout_url IS NULL")
                .param("ref", paypalCheckout.providerRef()).param("url", paypalCheckout.approvalUrl()).param("id", row.id()).update();
        return jdbc.sql("SELECT checkout_url FROM topup_orders WHERE id = :id").param("id", row.id()).query(String.class).single();
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    PageResponse<OrderView> list(UUID centerId, Paging paging) {
        // Chỉ đơn nạp credit của trung tâm: đơn nạp AI của học sinh (V46) không phải của màn Ví.
        long total = jdbc.sql("SELECT count(*) FROM topup_orders WHERE center_id = :center AND kind = 'CENTER_CREDIT'").param("center", centerId).query(Long.class).single();
        List<Row> rows = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE center_id = :center AND kind = 'CENTER_CREDIT' ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query(TopupService::mapRow).list();
        return new PageResponse<>(views(rows), paging.page(), paging.size(), total);
    }

    /** Đơn của trung tâm khác trả 404 như không tồn tại. */
    @Transactional(readOnly = true)
    OrderView get(UUID centerId, UUID orderId) {
        return views(List.of(jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id AND center_id = :center AND kind = 'CENTER_CREDIT'")
                .param("id", orderId).param("center", centerId).query(TopupService::mapRow).optional()
                .orElseThrow(TopupService::topupNotFound))).getFirst();
    }

    /**
     * Trung tâm xin (hay sửa) hoá đơn cho đơn nạp của mình. Khoá dòng đơn như khi chốt tiền, để tiền về cùng lúc không làm người bán lỡ yêu cầu.
     *
     * @throws ApiException 404 {@code TOPUP_NOT_FOUND}; và các lỗi của {@link InvoiceRequests#save}
     */
    @Transactional
    InvoiceRequests.InvoiceSummary saveInvoice(CenterAccess.Context context, UUID orderId, InvoiceDetails details) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id AND center_id = :center AND kind = 'CENTER_CREDIT' FOR UPDATE")
                .param("id", orderId).param("center", context.centerId()).query(TopupService::mapRow).optional().orElseThrow(TopupService::topupNotFound);
        InvoiceRequests.InvoiceOrder order = invoiceOrder(row.id(), row.centerId(), row.kind(), row.credits(), row.currency(), row.amountMinor(),
                row.discountMinor(), row.status(), row.paidAt(), context.locale());
        invoices.save(order, details);
        return invoices.summary(InvoiceRequests.SELLER_MOOV, InvoiceRequests.ORDER_TOPUP, List.of(order.state())).get(orderId);
    }

    /**
     * Đơn {@code topup_orders} như module hoá đơn cần (nạp code và Kim cương, Moov là người bán). Đơn đã huỷ, thất bại hay quá hạn thì không xin được
     * nữa; tiền về trễ đưa nó về PAID và lại xin được.
     */
    static InvoiceRequests.InvoiceOrder invoiceOrder(UUID id, UUID centerId, String kind, int credits, String currency, long amountMinor,
                                                     long discountMinor, String status, Instant paidAt, String locale) {
        String description = "Nạp " + credits + (STUDENT_AI.equals(kind) ? " Kim cương" : " code") + " Moov App";
        return new InvoiceRequests.InvoiceOrder(InvoiceRequests.SELLER_MOOV, centerId, InvoiceRequests.ORDER_TOPUP, id, id.toString().replace("-", ""),
                description, currency, amountMinor, discountMinor, locale, paidAt, !("PENDING".equals(status) || "PAID".equals(status)));
    }

    private static ApiException topupNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND", "Không tìm thấy đơn nạp.");
    }

    private List<OrderView> views(List<Row> rows) {
        Map<UUID, InvoiceRequests.InvoiceSummary> summaries = invoices.summary(InvoiceRequests.SELLER_MOOV, InvoiceRequests.ORDER_TOPUP, rows.stream()
                .map(row -> invoiceOrder(row.id(), row.centerId(), row.kind(), row.credits(), row.currency(), row.amountMinor(), row.discountMinor(),
                        row.status(), row.paidAt(), null).state())
                .toList());
        return rows.stream().map(row -> view(row, summaries.get(row.id()))).toList();
    }

    /** Cho trang kết quả ở trang Moov: slug trung tâm và trạng thái. Id đơn là uuid ngẫu nhiên nên không đoán được. */
    @Transactional(readOnly = true)
    Optional<ReturnInfo> returnInfo(UUID orderId) {
        return jdbc.sql("SELECT c.slug, o.status, o.failure_code FROM topup_orders o JOIN centers c ON c.id = o.center_id WHERE o.id = :id AND o.kind = 'CENTER_CREDIT'")
                .param("id", orderId).query((rs, i) -> new ReturnInfo(rs.getString("slug"), rs.getString("status"), PROMO_REFUSED_CODE.equals(rs.getString("failure_code")))).optional();
    }

    /** Chỉ đơn nạp credit: đơn mua khoá có đường riêng ({@link #courseReturn}) vì trang kết quả của nó nằm ở host trung tâm. */
    record ReturnInfo(String centerSlug, String status, boolean promoRefused) {
    }

    /** Đơn cổng của một đơn mua khoá: id đơn mua và slug trung tâm, để đưa khách về trang cảm ơn trên host trung tâm. Rỗng nếu không phải đơn COURSE. */
    @Transactional(readOnly = true)
    Optional<CourseReturn> courseReturn(UUID orderId) {
        return jdbc.sql("SELECT c.slug, o.course_order_id FROM topup_orders o JOIN centers c ON c.id = o.center_id WHERE o.id = :id AND o.kind = 'COURSE'")
                .param("id", orderId).query((rs, i) -> new CourseReturn(rs.getString("slug"), rs.getObject("course_order_id", UUID.class))).optional();
    }

    record CourseReturn(String centerSlug, UUID courseOrderId) {
    }

    /** Đơn nạp Kim cương của học sinh (không phải nạp credit của trung tâm): PayPal đưa khách về đúng trang kết quả. */
    @Transactional(readOnly = true)
    boolean isStudentAi(UUID orderId) {
        return jdbc.sql("SELECT count(*) FROM topup_orders WHERE id = :id AND kind = 'STUDENT_AI'").param("id", orderId).query(Long.class).single() > 0;
    }

    // ── Chốt kết quả ──────────────────────────────────────────────────────────

    /**
     * Chốt kết quả cổng báo (IPN hoặc đối soát) cho đơn {@code orderRef} (mã gửi cổng, uuid có hoặc không gạch), trong MỘT
     * transaction. Khoá dòng đơn trước (FOR UPDATE): hai
     * IPN trùng hay IPN chạy chồng đối soát đi lần lượt, bên sau thấy đơn đã PAID. Không có lời gọi mạng trong đây.
     */
    @Transactional
    Outcome settle(String orderRef, PaymentGateway.Result result, String source) {
        if (result.kind() == Kind.INVALID) {
            return Outcome.INVALID;
        }
        Optional<UUID> id = parseRef(orderRef);
        Optional<Row> locked = id.flatMap(i -> jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id FOR UPDATE")
                .param("id", i).query(TopupService::mapRow).optional());
        if (locked.isEmpty()) {
            return Outcome.NOT_FOUND;
        }
        Row order = locked.get();
        return switch (result.kind()) {
            case SUCCESS -> confirm(order, result, source);
            case FAILED, CANCELLED -> {
                if ("PENDING".equals(order.status())) {
                    markUnpaid(order.id(), result.kind() == Kind.CANCELLED ? "CANCELLED" : "FAILED", result.code());
                    // PayPal từ chối thì link chết, khách phải tạo đơn khác: nhả lượt để đơn mới dùng được mã ngay. Nhả an toàn vì mọi lần capture đều giành
                    // lại lượt trước. Đơn mua khoá không nhả ở đây: lượt thuộc đơn mua, đơn mua còn đăng ký được đơn cổng mới.
                    if ("PAYPAL".equals(order.provider()) && !COURSE.equals(order.kind())) {
                        promos.release(PromoCodes.ORDER_TOPUP, order.id());
                    }
                }
                yield Outcome.RECORDED;
            }
            case NOT_FOUND -> {
                // VNPAY không biết giao dịch này: khách chưa từng trả. Quá hạn thanh toán một lúc thì đóng đơn.
                if ("PENDING".equals(order.status()) && order.expiresAt().plus(EXPIRE_GRACE).isBefore(Instant.now())) {
                    markUnpaid(order.id(), "EXPIRED", null);
                    yield Outcome.RECORDED;
                }
                yield Outcome.UNCHANGED;
            }
            default -> {
                if ("PENDING".equals(order.status()) && order.createdAt().plus(GIVE_UP_AFTER).isBefore(Instant.now())) {
                    markUnpaid(order.id(), "EXPIRED", null);
                }
                yield Outcome.UNCHANGED;
            }
        };
    }

    private Outcome confirm(Row order, PaymentGateway.Result result, String source) {
        long expectedMinor = order.amountMinor();
        if (result.amountMinor() == null || result.amountMinor() != expectedMinor) {
            // Chữ ký đúng mà số tiền lệch: không cộng gì. Đánh dấu đơn FAILED/AMOUNT (không để PENDING: job đối soát sẽ hỏi lại
            // mãi cùng một kết quả lệch) và ghi nhật ký MỘT lần để người vận hành xem; mỗi IPN vẫn có trong payment_ipn_log.
            // Thanh toán đúng số tiền về sau vẫn được cộng (xem confirm: nhận từ mọi trạng thái trừ PAID).
            if (!"PAID".equals(order.status()) && !AMOUNT_MISMATCH_CODE.equals(order.failureCode())) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("source", source);
                payload.put("expectedMinor", expectedMinor);
                payload.put("gatewayMinor", result.amountMinor());
                audit.record(AuditLog.ACTOR_SYSTEM, null, order.centerId(), "payment.amount_mismatch", "topup_order",
                        order.id().toString(), payload);
                log.warn("Đơn nạp {} báo thành công nhưng lệch số tiền", order.id());
                // Đơn ở cổng của Moov (nạp credit, Kim cương, khoá học): tiền về tài khoản Moov nên Moov phải xem. Dòng đơn đã khoá ở settle.
                Map<String, Object> notice = new LinkedHashMap<>();
                notice.put("topupId", order.id());
                notice.put("centerId", order.centerId());
                notice.put("orderKind", order.kind());
                notice.put("currency", order.currency());
                notice.put("expectedMinor", expectedMinor);
                notice.put("gatewayMinor", result.amountMinor());
                notices.toMoovAdmins(StaffInbox.Kind.PAYMENT_MISMATCH, notice, "mismatch:" + order.id());
            }
            if (!"PAID".equals(order.status())) {
                jdbc.sql("UPDATE topup_orders SET status = 'FAILED', failure_code = :code WHERE id = :id AND status <> 'PAID'")
                        .param("code", AMOUNT_MISMATCH_CODE).param("id", order.id()).update();
            }
            return Outcome.AMOUNT_MISMATCH;
        }
        if ("PAID".equals(order.status())) {
            return Outcome.ALREADY_PAID;
        }
        jdbc.sql("""
                        UPDATE topup_orders SET status = 'PAID', paid_at = now(), transaction_no = :txn, failure_code = NULL
                         WHERE id = :id AND status <> 'PAID'""")
                .param("txn", truncate(result.transactionNo(), 40)).param("id", order.id()).update();
        // Đơn không có mã (và đơn cổng COURSE: mã thuộc đơn mua khoá) thì không làm gì.
        promos.confirm(PromoCodes.ORDER_TOPUP, order.id());
        invoices.orderPaid(InvoiceRequests.ORDER_TOPUP, order.id());
        if (STUDENT_AI.equals(order.kind())) {
            // Duy nhất chỗ rẽ nhánh theo loại đơn (V46): cộng AI credit cho em và phần chia cho trung tâm, cùng transaction với việc chuyển đơn sang PAID.
            return confirmAi(order, source);
        }
        if (COURSE.equals(order.kind())) {
            // Đơn mua khoá (V96): không cộng credit; cửa hàng tạo mã và gửi email trong cùng transaction. Lỗi của cửa hàng rollback cả việc
            // chốt này, đơn cổng còn PENDING và IPN hay đối soát chạy lại: tiền đã thu không bao giờ mất mã.
            return confirmCourse(order, source);
        }
        int balanceAfter = ledger.creditTopup(order.centerId(), order.id(), order.credits());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", source);
        payload.put("credits", order.credits());
        payload.put("amountVnd", order.amountVnd());
        payload.put("provider", order.provider());
        payload.put("currency", order.currency());
        payload.put("amountMinor", order.amountMinor());
        payload.put("balanceAfter", balanceAfter);
        payload.put("wasStatus", order.status());
        audit.record(AuditLog.ACTOR_SYSTEM, null, order.centerId(), "credit.topup", "topup_order", order.id().toString(), payload);
        notices.quietly(() -> announceTopup(order, balanceAfter));
        return Outcome.CONFIRMED;
    }

    /** Chuông cho chủ trung tâm, và cho Moov admin nếu đơn lớn. Sau {@code creditTopup} nên dòng centers đã bị khoá sẵn. */
    private void announceTopup(Row order, int balanceAfter) {
        notices.toOwner(order.centerId(), StaffInbox.Kind.TOPUP_PAID, Map.of("topupId", order.id(), "credits", order.credits(),
                "currency", order.currency(), "amountMinor", order.amountMinor(), "balanceAfter", balanceAfter), "topup:" + order.id());
        // Ngưỡng tính bằng đồng; đơn USD (PayPal) không có amount_vnd nên quy theo giá một credit đang đặt.
        long vnd = "VND".equals(order.currency()) ? order.amountVnd() : (long) order.credits() * settings.getInt("topup.vnd_per_credit");
        if (vnd >= settings.getInt("notice.moov_topup_vnd")) {
            notices.toMoovAdmins(StaffInbox.Kind.TOPUP_LARGE, Map.of("topupId", order.id(), "centerId", order.centerId(), "credits", order.credits(),
                    "currency", order.currency(), "amountMinor", order.amountMinor()), "topup:" + order.id());
        }
    }

    /**
     * Đơn nạp AI đã thanh toán (V46, plan GĐ2 B17): cộng AI credit vào ví của em ({@code ai-topup:<đơn>}), rồi đóng link trả tiền nếu có. Moov giữ 100% tiền
     * (C1, chủ dự án chốt 30/11): không còn phần chia cho trung tâm, kể cả với đơn tạo trước khi bỏ chia (cột {@code center_share_percent} của đơn cũ giữ nguyên
     * làm lịch sử). Gọi trong transaction của {@link #settle} (dòng đơn đã khoá, đã PAID), nên IPN lặp hay đối soát chạy chồng không tới được lần thứ hai; khoá
     * sổ là lớp chặn thứ hai.
     */
    private Outcome confirmAi(Row order, String source) {
        int balanceAfter = aiWallets.purchase(order.studentId(), order.centerId(), order.credits(), order.currency(), order.amountMinor(), order.id());
        if (order.payLinkId() != null) {
            jdbc.sql("UPDATE ai_pay_links SET paid_at = now() WHERE id = :id AND paid_at IS NULL").param("id", order.payLinkId()).update();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", source);
        payload.put("credits", order.credits());
        payload.put("amountVnd", order.amountVnd());
        payload.put("provider", order.provider());
        payload.put("currency", order.currency());
        payload.put("amountMinor", order.amountMinor());
        payload.put("balanceAfter", balanceAfter);
        payload.put("wasStatus", order.status());
        audit.record(AuditLog.ACTOR_SYSTEM, null, order.centerId(), "ai.topup", "topup_order", order.id().toString(), payload);
        return Outcome.CONFIRMED;
    }

    private Outcome confirmCourse(Row order, String source) {
        courseSettlement.markPaid(order.courseOrderId(), order.centerId(), order.currency(), order.amountMinor(), source);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", source);
        payload.put("provider", order.provider());
        payload.put("currency", order.currency());
        payload.put("amountMinor", order.amountMinor());
        payload.put("wasStatus", order.status());
        audit.record(AuditLog.ACTOR_SYSTEM, null, order.centerId(), "shop.payment", "topup_order", order.id().toString(), payload);
        return Outcome.CONFIRMED;
    }

    private void markUnpaid(UUID id, String status, String code) {
        jdbc.sql("UPDATE topup_orders SET status = :status, failure_code = :code WHERE id = :id AND status = 'PENDING'")
                .param("status", status).param("code", truncate(code, 8)).param("id", id).update();
    }

    // ── Đối soát: chọn đơn ───────────────────────────────────────────────────

    /** Đơn cần đối soát, đã nhận (đánh dấu {@code last_checked_at}) để hai instance không hỏi trùng. */
    record Pending(UUID id, Instant createdAt, String provider, String providerRef) {
        /** Test và code B8 cũ: VNPAY dùng UUID không gạch làm mã cổng. */
        Pending(UUID id, Instant createdAt) {
            this(id, createdAt, "VNPAY", id.toString().replace("-", ""));
        }
    }

    @Transactional
    List<Pending> claimForReconcile(int limit) {
        // Chỉ nhận đơn của cổng đang chạy: nhận rồi bỏ qua vẫn đóng dấu last_checked_at, mà đơn FAILED hay CANCELLED chỉ được hỏi lại một lần.
        List<String> providers = Stream.of("VNPAY", "PAYPAL").filter(this::providerConfigured).toList();
        if (providers.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        UPDATE topup_orders SET last_checked_at = now()
                         WHERE id IN (SELECT id FROM topup_orders
                                       WHERE provider IN (:providers)
                                         AND ((status = 'PENDING' AND created_at < now() - interval '5 minutes'
                                              AND (last_checked_at IS NULL OR last_checked_at < now() - interval '10 minutes'))
                                          -- Đơn FAILED hay CANCELLED: khách còn trả lại được trên cùng link tới hết hạn thanh toán,
                                          -- và IPN thành công có thể bị lỡ. Hỏi lại ĐÚNG MỘT LẦN sau hạn (không hỏi mãi).
                                          OR (status IN ('FAILED', 'CANCELLED') AND expires_at < now() - interval '5 minutes'
                                              AND created_at > now() - interval '2 days'
                                              AND (last_checked_at IS NULL OR last_checked_at < expires_at)))
                                       ORDER BY created_at LIMIT :limit
                                       FOR UPDATE SKIP LOCKED)
                        RETURNING id, created_at, provider, provider_ref""")
                .param("limit", limit).param("providers", providers)
                .query((rs, i) -> new Pending(rs.getObject("id", UUID.class), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getString("provider"), rs.getString("provider_ref")))
                .list();
    }

    @Transactional(readOnly = true)
    Optional<OrderView> find(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id").param("id", orderId)
                .query(TopupService::mapRow).optional().map(row -> view(row, null));
    }

    /**
     * Khách quay lại từ PayPal. Lời gọi capture là HTTP ra ngoài nên chạy NGOÀI transaction; chốt kết quả qua {@code self.settle} để
     * proxy {@code @Transactional} áp dụng (gọi {@code settle} thẳng từ đây là self-invocation: không có transaction, không có khoá dòng
     * FOR UPDATE, nên webhook và lần quay lại chạy chồng có thể cộng credit hai lần).
     */
    Outcome capturePaypal(UUID orderId, String paypalOrderId) {
        Row order = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id AND provider = 'PAYPAL'")
                .param("id", orderId).query(TopupService::mapRow).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND", "Không tìm thấy đơn nạp."));
        if (!paypalOrderId.equals(order.providerRef())) {
            return Outcome.INVALID;
        }
        PaymentGateway.Result result = captureHeld(paypalOrderId);
        if (result.kind() == Kind.INCONCLUSIVE) {
            // Capture lặp (làm mới trang, nút Back) bị PayPal từ chối 422 ORDER_ALREADY_CAPTURED: hỏi lại trạng thái thật thay vì chốt
            // một kết quả "chưa rõ" (nhánh mặc định của settle có thể đóng đơn cũ thành EXPIRED dù PayPal đã thu tiền).
            result = paypalState(paypalOrderId);
        }
        return self.settle(order.id().toString().replace("-", ""), result, "PAYPAL_RETURN");
    }

    /**
     * Chỗ DUY NHẤT capture đơn PayPal của cổng Moov. Lượt mã giảm giá được giữ lại trong transaction ngắn riêng trước đã; không giữ được thì không
     * capture: PayPal đã thu rồi (lần capture trước chưa chốt được) thì chốt là đã trả, chưa thu thì đóng đơn. Gọi NGOÀI transaction (HTTP ra ngoài).
     */
    private PaymentGateway.Result captureHeld(String paypalOrderId) {
        CaptureHold hold = self.holdForCapture(paypalOrderId);
        if (hold.step() == CaptureStep.CAPTURE) {
            PaymentGateway.Result captured = paypal.capture(paypalOrderId);
            hold.captured(captured);
            return captured;
        }
        PaymentGateway.Result state = paypal.query(paypalOrderId);
        if (hold.step() == CaptureStep.CLOSED || state.kind() == Kind.SUCCESS || !PaypalGateway.uncharged(state)) {
            return state;
        }
        self.closeRefused(paypalOrderId);
        return new PaymentGateway.Result(Kind.CANCELLED, state.orderRef(), null, null, PROMO_REFUSED_CODE);
    }

    /** Trước một lần capture: được capture; mã hết lượt (hỏi, chưa thu thì đóng đơn); hay đơn đã hỏng hoặc huỷ (chỉ hỏi). */
    enum CaptureStep {
        CAPTURE, NO_ROOM, CLOSED
    }

    /** @param declined bỏ phần giữ lượt của đúng lần capture này ({@code PromoCodes.captureDeclined}) */
    record CaptureHold(CaptureStep step, Runnable declined) {
        static CaptureHold of(CaptureStep step) {
            return new CaptureHold(step, () -> { });
        }

        /** Giữ lượt cho một lần capture. {@code capture} nhận hạn giữ, trả false khi mã hết chỗ. */
        static CaptureHold take(PromoCodes promos, String orderKind, UUID orderId, Predicate<Instant> capture) {
            Instant until = Instant.now().plus(CAPTURE_HOLD);
            if (!capture.test(until)) {
                return of(CaptureStep.NO_ROOM);
            }
            return new CaptureHold(CaptureStep.CAPTURE, () -> promos.captureDeclined(orderKind, orderId, until));
        }

        /** Gọi với kết quả capture: PayPal chắc chắn không thu tiền thì bỏ phần giữ của lần này; chưa rõ thì để nó tự hết hạn. */
        void captured(PaymentGateway.Result result) {
            if (result.kind() == Kind.DECLINED || result.kind() == Kind.FAILED || result.kind() == Kind.CANCELLED) {
                declined.run();
            }
        }
    }

    /** Khoá đơn rồi giữ lại lượt mã. Đơn cổng của đơn mua khoá thì lượt thuộc đơn mua ({@link CourseOrderSettlement#reclaimPromo}). */
    @Transactional
    CaptureHold holdForCapture(String paypalOrderId) {
        Optional<Row> found = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE provider = 'PAYPAL' AND provider_ref = :ref FOR UPDATE")
                .param("ref", paypalOrderId).query(TopupService::mapRow).optional();
        if (found.isEmpty()) {
            return CaptureHold.of(CaptureStep.CAPTURE);
        }
        Row order = found.get();
        if (PROMO_REFUSED_CODE.equals(order.failureCode())) {
            return CaptureHold.of(CaptureStep.NO_ROOM);
        }
        // Đơn đã hỏng hay huỷ thì lượt đã trả (hay do đơn mua quản): không giành lại, không capture, không đổi đơn; tiền đã thu từ trước vẫn chốt.
        if ("FAILED".equals(order.status()) || "CANCELLED".equals(order.status())) {
            return CaptureHold.of(CaptureStep.CLOSED);
        }
        if (COURSE.equals(order.kind())) {
            return CaptureHold.take(promos, PromoCodes.ORDER_COURSE, order.courseOrderId(), until -> courseSettlement.capturePromo(order.courseOrderId(), until));
        }
        return CaptureHold.take(promos, PromoCodes.ORDER_TOPUP, order.id(), until -> promos.capture(PromoCodes.ORDER_TOPUP, order.id(), until));
    }

    @Transactional
    void closeRefused(String paypalOrderId) {
        jdbc.sql("UPDATE topup_orders SET status = 'EXPIRED', failure_code = :code WHERE provider = 'PAYPAL' AND provider_ref = :ref AND status <> 'PAID'")
                .param("code", PROMO_REFUSED_CODE).param("ref", paypalOrderId).update();
        log.info("Không capture một đơn PayPal: mã giảm giá đã hết lượt");
    }

    /** Đơn PayPal này có phải của moov-app (nạp credit, Kim cương, mua khoá qua cổng Moov) không. */
    boolean ownsPaypalOrder(String paypalOrderId) {
        return paypalOrderRef(paypalOrderId).isPresent();
    }

    private Optional<String> paypalOrderRef(String paypalOrderId) {
        return jdbc.sql("SELECT id FROM topup_orders WHERE provider = 'PAYPAL' AND provider_ref = :ref").param("ref", paypalOrderId)
                .query(UUID.class).optional().map(id -> id.toString().replace("-", ""));
    }

    Outcome settlePaypalWebhook(String paypalOrderId) {
        // App PayPal live dùng CHUNG với moovpark và Talent: PayPal gửi sự kiện của MỌI đơn trong app tới mọi webhook đã đăng ký. Đơn không phải
        // của ta thì bỏ qua NGAY, không hỏi và nhất là không capture (capture đơn đã duyệt của hệ thống khác là thu tiền hộ mà họ không biết).
        Optional<String> ours = paypalOrderRef(paypalOrderId);
        if (ours.isEmpty()) {
            return Outcome.NOT_FOUND;
        }
        PaymentGateway.Result result = paypalState(paypalOrderId);
        // `orderRef` chỉ có khi PayPal trả đơn đủ thông tin (SUCCESS); kết quả chưa rõ hay không tìm thấy thì không có: dùng đơn của ta đã tìm theo
        // mã đơn PayPal, như đối soát, để đơn bỏ dở vẫn được chốt (hết hạn, huỷ) thay vì kẹt PENDING tới lượt đối soát sau.
        String ref = result.orderRef();
        if (ref == null || ref.isBlank()) {
            ref = ours.get();
        }
        return self.settle(ref, result, "PAYPAL_WEBHOOK");
    }

    /**
     * Trạng thái thật của đơn PayPal. Đơn đã được khách duyệt (APPROVED) nhưng chưa capture (khách đóng tab trước khi quay lại) thì
     * capture luôn: webhook và đối soát chỉ hỏi trạng thái, nên không có chỗ nào khác capture đơn này và nó sẽ hết hạn không thu được tiền.
     * Capture lặp an toàn: PayPal từ chối lần hai, ta hỏi lại và thấy COMPLETED, {@code settle} thấy đơn đã PAID.
     */
    PaymentGateway.Result paypalState(String paypalOrderId) {
        PaymentGateway.Result state = paypal.query(paypalOrderId);
        if (state.kind() == Kind.INCONCLUSIVE && "APPROVED".equals(state.code())) {
            PaymentGateway.Result captured = captureHeld(paypalOrderId);
            return captured.kind() != Kind.INCONCLUSIVE ? captured : paypal.query(paypalOrderId);
        }
        return state;
    }

    /** Cổng của loại thanh toán này đã cấu hình chưa. Job đối soát bỏ qua đơn của cổng chưa cấu hình (xem TopupReconciler). */
    boolean providerConfigured(String provider) {
        return configured(provider);
    }

    PaymentGateway.Result reconcile(Pending pending) {
        return "PAYPAL".equals(pending.provider()) ? paypalState(pending.providerRef()) : gateway.query(pending.providerRef(), pending.createdAt());
    }

    PaymentGateway.Result reconcile(UUID orderId) {
        Row order = jdbc.sql("SELECT " + COLUMNS + " FROM topup_orders WHERE id = :id")
                .param("id", orderId).query(TopupService::mapRow).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND", "Không tìm thấy đơn nạp."));
        if (!configured(order.provider())) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_CONFIGURED", "Nạp code chưa được bật.");
        }
        return "PAYPAL".equals(order.provider()) ? paypalState(order.providerRef()) : gateway.query(order.providerRef(), order.createdAt());
    }

    boolean paypalConfigured() {
        return paypal.configured();
    }

    private String providerOf(CenterAccess.Context context) {
        return providerOf(context.billingCountry());
    }

    private static String providerOf(String billingCountry) {
        return "VN".equals(billingCountry) ? "VNPAY" : "PAYPAL";
    }

    private boolean configured(String provider) {
        return "VNPAY".equals(provider) ? gateway.configured() : paypal.configured();
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    /** Mã đơn gửi cổng là uuid không gạch (32 ký tự); nhận cả dạng có gạch. */
    private static Optional<UUID> parseRef(String ref) {
        if (ref == null) {
            return Optional.empty();
        }
        try {
            String s = ref.trim();
            if (s.length() == 32) {
                s = s.substring(0, 8) + "-" + s.substring(8, 12) + "-" + s.substring(12, 16) + "-" + s.substring(16, 20) + "-" + s.substring(20);
            }
            return Optional.of(UUID.fromString(s));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private List<Integer> packages() {
        List<Integer> result = new ArrayList<>();
        JsonNode node = settings.get("topup.packages");
        node.forEach(item -> result.add(item.intValue()));
        return result;
    }

    private static String truncate(String value, int max) {
        return value == null ? null : value.length() > max ? value.substring(0, max) : value;
    }

    private static OrderView view(Row row, InvoiceRequests.InvoiceSummary invoice) {
        return new OrderView(row.id(), row.credits(), row.amountVnd(), row.currency(), row.amountMinor(), row.promoCode(), row.discountMinor(), row.status(),
                row.createdAt(), row.expiresAt(), row.paidAt(), invoice, PROMO_REFUSED_CODE.equals(row.failureCode()));
    }

    private static Row mapRow(ResultSet rs, int i) throws SQLException {
        OffsetDateTime paid = rs.getObject("paid_at", OffsetDateTime.class);
        return new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getInt("credits"), rs.getLong("amount_vnd"),
                rs.getString("provider"), rs.getString("currency"), rs.getLong("amount_minor"), rs.getString("provider_ref"),
                rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant(), paid == null ? null : paid.toInstant(),
                rs.getString("failure_code"), rs.getString("kind"), rs.getObject("student_id", UUID.class), (Integer) rs.getObject("center_share_percent"),
                rs.getObject("pay_link_id", UUID.class), rs.getString("checkout_url"), rs.getObject("course_order_id", UUID.class),
                rs.getString("promo_code"), rs.getLong("discount_minor"));
    }
}
