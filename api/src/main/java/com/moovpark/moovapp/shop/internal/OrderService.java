package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.CodeIssuing;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.payment.CourseOrderSettlement;
import com.moovpark.moovapp.payment.BankAccounts;
import com.moovpark.moovapp.payment.CenterGateways;
import com.moovpark.moovapp.payment.CoursePayments;
import com.moovpark.moovapp.payment.VietQr;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.promo.PromoCodes;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Đơn mua khoá (Nhóm 11, K1). Phụ huynh tạo đơn ở trang khoá của trung tâm; khi tiền về ({@link #settle}) hệ thống tạo MỘT mã
 * kích hoạt qua {@link CodeIssuing} và gửi qua email.
 *
 * <p>Quy tắc về tiền và mã:</p>
 * <ul>
 *   <li>Mã chỉ được tạo ở MỘT chỗ: {@link #settle}, sau khi khoá dòng đơn. Khoá chống trùng của lô mã là id đơn
 *       ({@code code_batches.request_id}), nên xác nhận hai lần (IPN gửi lặp, hai nhân viên cùng bấm) vẫn ra đúng một mã.</li>
 *   <li>Giá, tên, thời hạn và danh sách khoá chụp vào đơn lúc tạo; sửa sản phẩm sau đó không đổi đơn.</li>
 *   <li>Trước khi nhận tiền, hỏi trung tâm còn tạo được mã không (ACTIVE, không bị khoá, đủ credit nếu phải trừ):
 *       không thu tiền của một đơn mà sau đó không ra được mã.</li>
 *   <li>Mã giảm giá ({@link PromoCodes}): {@code amount_minor} là số THỰC TRẢ; lượt dùng giữ cùng transaction tạo đơn, chốt ở {@link #issue}, trả lại khi huỷ
 *       (người mua huỷ đơn VNPAY, Stripe thì giữ tới hạn link). Lượt giữ ngắn hơn đơn: tới hạn link cổng, hoặc {@code promo.transfer_hold_minutes} với
 *       chuyển khoản; hết giữ mà còn muốn thu tiền thì phải giữ lại được ({@link #reclaimPromo}).</li>
 *   <li>Email người mua mã hoá AES-GCM, tra bằng blind index; hiện cho nhân viên dạng che. Email vào hàng đợi thư cùng
 *       transaction với việc đổi sang PAID.</li>
 *   <li>EXPIRED tính lúc đọc từ {@code expires_at}, không có job. Đơn quá hạn vẫn xác nhận được: tiền đã về thì phải có mã.</li>
 * </ul>
 */
@Service
class OrderService implements CourseOrderSettlement {

    /** Bảng chữ của mã đơn: bỏ chữ dễ nhầm (như mã kích hoạt). */
    private static final String REF_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int REF_LENGTH = 6;
    private static final SecureRandom RANDOM = new SecureRandom();
    /** Email ASCII đơn giản; địa chỉ đi vào header thư nên không nhận khoảng trắng hay ký tự điều khiển. */
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final String EMAIL_CONTEXT = "course_orders.buyer_email";
    private static final Set<String> PROVIDERS = Set.of("BANK_QR", "VNPAY", "PAYPAL", "STRIPE");
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);
    private static final com.fasterxml.jackson.databind.ObjectReader COURSE_IDS = new ObjectMapper().readerForListOf(UUID.class);

    /**
     * @param country   nước người mua chọn (ISO alpha-2); chỉ cần khi gói giới hạn nước, đơn nâng cấp không xét
     * @param promoCode mã giảm giá người mua gõ, null hay trống là không dùng
     * @param invoice   yêu cầu xuất hoá đơn, null là không; gửi lặp thì bỏ qua (lượt đầu đã ghi)
     */
    record NewOrder(UUID productId, String email, String childName, String locale, String provider, boolean acceptTerms, UUID requestId, String country,
                    String promoCode, InvoiceDetails invoice) {
    }

    /**
     * Thông tin chuyển khoản của đơn BANK_QR, chụp lúc tạo đơn. {@code content} là nội dung PHẢI gõ khi chuyển (mã đơn): người bán đối chiếu với sao kê
     * bằng nó. {@code qrPayload} là chuỗi VietQR để vẽ mã QR ở máy khách; ứng dụng ngân hàng quét sẽ điền sẵn mọi thứ.
     */
    record ShopTransfer(String bankName, String accountNumber, String accountName, long amountVnd, String content, String qrPayload) {
    }

    /**
     * @param accessToken token của trình duyệt đã tạo đơn, để xem lại trạng thái và mã ở trang cảm ơn; không có ở nơi nào khác
     * @param paymentUrl  link sang cổng (VNPAY, PayPal) để khách trả tiền; null với chuyển khoản (BANK_QR) hay đơn không còn chờ trả
     * @param paymentExpiresAt hạn của link sang cổng (ngắn hơn {@code expiresAt}: gửi lại cùng {@code requestId} để lấy link mới khi nó hết hạn); null với chuyển khoản
     * @param promoHeldUntil đơn chuyển khoản có mã giảm giá còn chờ trả: mã được giữ tới lúc này; đơn khác là null
     */
    record ShopOrderCreated(UUID id, String ref, String status, String provider, String currency, long amountMinor, String promoCode, long discountMinor,
                   String productName, Instant expiresAt, String accessToken, String paymentUrl, Instant paymentExpiresAt, ShopTransfer transfer, Instant promoHeldUntil,
                   boolean created) {
    }

    /**
     * @param code          mã kích hoạt, CHỈ khi đơn đã trả, token đúng và mã còn chưa kích hoạt
     * @param transfer      chỉ đơn BANK_QR còn chờ trả và, nếu có mã giảm giá, còn đang giữ lượt
     * @param promoHeld     đơn BANK_QR có mã giảm giá còn chờ trả: lượt còn giữ không. false thì không đưa tài khoản ra, gửi lại cùng requestId để giữ lại; đơn khác là null
     * @param promoRefused  PayPal không thu vì mã đã hết lượt: đơn này không trả được nữa, phải đặt đơn khác
     */
    record ShopPublicOrder(String ref, String status, String productName, int durationMonths, String provider, String currency, long amountMinor,
                       String promoCode, long discountMinor, Instant expiresAt, String code, ShopTransfer transfer, boolean upgrade, boolean trial,
                       InvoiceRequests.InvoiceSummary invoice, Instant promoHeldUntil, Boolean promoHeld, boolean promoRefused) {
    }

    /**
     * @param buyerEmail       dạng che (ph***an@gmail.com), không bao giờ bản rõ
     * @param cancelledByBuyer đơn huỷ do chính người mua: đơn chuyển khoản vẫn xác nhận tiền được
     */
    record ShopOrderView(UUID id, String ref, String status, String provider, String currency, long amountMinor, String promoCode, long discountMinor,
                     String productName, int durationMonths,
                     String buyerEmail, String childName, Instant createdAt, Instant expiresAt, Instant paidAt, boolean codeActivated, String transferAccount, boolean upgrade, boolean trial,
                     boolean cancelledByBuyer) {
    }

    private record Row(UUID id, UUID centerId, UUID productId, UUID requestId, String ref, String status, String provider, String currency,
                       long amountMinor, String productName, int durationMonths, List<UUID> courseIds, byte[] emailEnc, String childName,
                       String locale, String tokenHash, Instant expiresAt, Instant paidAt, UUID codeId, Instant createdAt,
                       String transferBankName, String transferBankBin, String transferAccountNo, String transferAccountName, String kind, UUID studentId, String gatewayOwner,
                       String promoCode, long discountMinor, boolean cancelledByBuyer) {

        /** PENDING quá hạn thì hiện EXPIRED (AGENTS.md, quy tắc 9). */
        String displayStatus(Instant now) {
            return "PENDING".equals(status) && expiresAt.isBefore(now) ? "EXPIRED" : status;
        }
    }

    private static final String COLUMNS = "id, center_id, product_id, request_id, ref, status, provider, currency, amount_minor, product_name,"
            + " duration_months, course_ids, buyer_email_enc, child_name, locale, access_token_hash, expires_at, paid_at, code_id, created_at,"
            + " transfer_bank_name, transfer_bank_bin, transfer_account_no, transfer_account_name, kind, student_id, gateway_owner, promo_code, discount_minor, cancelled_by_buyer";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final ProductService products;
    private final CenterLookup centers;
    private final CodeIssuing codes;
    private final CreditQuery credit;
    private final EmailOutbox outbox;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final PiiCipher cipher;
    private final AuditLog audit;
    private final AppUrls urls;
    private final ObjectMapper json;
    private final CoursePayments payments;
    private final CenterGateways centerGateways;
    private final BankAccounts bankAccounts;
    private final UpgradeService upgrades;
    private final CourseCatalog catalog;
    private final StudentEnrollments enrollments;
    private final PromoCodes promos;
    private final InvoiceRequests invoices;
    private final StaffNotices notices;

    OrderService(JdbcClient jdbc, TransactionTemplate tx, ProductService products, CenterLookup centers, CodeIssuing codes, CreditQuery credit,
                 EmailOutbox outbox, PlatformSettings settings, RateLimiter limiter, PiiCipher cipher, AuditLog audit, AppUrls urls, ObjectMapper json,
                 CoursePayments payments, CenterGateways centerGateways, BankAccounts bankAccounts, UpgradeService upgrades, CourseCatalog catalog,
                 StudentEnrollments enrollments, PromoCodes promos, InvoiceRequests invoices, StaffNotices notices) {
        this.promos = promos;
        this.invoices = invoices;
        this.notices = notices;
        this.enrollments = enrollments;
        this.upgrades = upgrades;
        this.catalog = catalog;
        this.centerGateways = centerGateways;
        this.payments = payments;
        this.bankAccounts = bankAccounts;
        this.jdbc = jdbc;
        this.tx = tx;
        this.products = products;
        this.centers = centers;
        this.codes = codes;
        this.credit = credit;
        this.outbox = outbox;
        this.settings = settings;
        this.limiter = limiter;
        this.cipher = cipher;
        this.audit = audit;
        this.urls = urls;
        this.json = json;
    }

    // ── Phụ huynh ─────────────────────────────────────────────────────────────

    /**
     * Tạo đơn. Gửi lặp cùng {@code requestId} trả đơn cũ (cùng token), không tạo đơn thứ hai.
     *
     * @throws ApiException 404 {@code CENTER_NOT_FOUND}, {@code PRODUCT_NOT_FOUND}; 400 {@code TERMS_REQUIRED}, {@code INVALID_EMAIL},
     *                      {@code PROVIDER_NOT_AVAILABLE}; 409 {@code SHOP_UNAVAILABLE} (trung tâm không tạo được mã), {@code IDEMPOTENCY_KEY_REUSED};
     *                      429 {@code RATE_LIMITED}
     */
    ShopOrderCreated create(String centerSlug, NewOrder request, String clientIp) {
        return place(centerSlug, request, clientIp, null, null);
    }

    /**
     * Đơn mua đặt khi một em đang đăng nhập trên máy: như {@link #create}, nhưng từ chối gói mà em đã có (dù email nhận mã là email khác). Gói học không
     * hoàn tiền và mã của khoá đang có thì không kích hoạt được, nên phải chặn TRƯỚC khi thu tiền.
     *
     * @throws ApiException 409 {@code COURSE_ALREADY_OWNED} (xem {@link StudentEnrollments#requireNotHeld}), và các lỗi của {@link #create}
     */
    ShopOrderCreated createSignedIn(String centerSlug, UUID studentId, NewOrder request, String clientIp) {
        return place(centerSlug, request, clientIp, null, studentId);
    }

    /**
     * Đơn nâng cấp lên Combo của một em (K4a): giá là giá Combo trừ số tiền đã trả cho các gói lẻ còn hạn của em (xem {@link UpgradeService}). Chỉ trả bằng VND
     * (chuyển khoản hoặc VNPAY). Trả xong thì mã Combo được tạo và kích hoạt luôn cho em.
     *
     * @throws ApiException 409 {@code UPGRADE_NOT_AVAILABLE} (Combo này không phải nâng cấp của em), {@code UPGRADE_CHANGED} (khoản trừ đã bị đơn khác giữ)
     */
    ShopOrderCreated createUpgrade(String centerSlug, UUID studentId, NewOrder request, String clientIp) {
        return place(centerSlug, request, clientIp, studentId, null);
    }

    /**
     * Đăng ký học thử miễn phí (K4b): không thanh toán, đơn được chốt ngay trong cùng transaction (tạo mã và gửi email như một đơn đã trả). Mỗi email một lần cho
     * mỗi con và mỗi sản phẩm học thử (chỉ mục duy nhất theo email và tên con), và hạn mức theo IP chặt hơn đơn mua. Trung tâm trả credit cho mã như mọi mã bán ra (trừ trung tâm bán lẻ của Moov).
     *
     * @throws ApiException 404 {@code PRODUCT_NOT_FOUND}; 400 {@code TERMS_REQUIRED}, {@code INVALID_EMAIL}, {@code NOT_A_TRIAL}; 409 {@code TRIAL_ALREADY_USED},
     *                      {@code SHOP_UNAVAILABLE}; 429
     */
    ShopOrderCreated createTrial(String centerSlug, NewOrder request, String clientIp) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        if (!request.acceptTerms()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TERMS_REQUIRED", "Bạn cần đồng ý Điều khoản và chính sách bảo mật.");
        }
        String email = normalizeEmail(request.email());
        if (PromoCodes.normalize(request.promoCode()) != null) {
            throw promoNotApplicable();
        }
        Optional<Row> existing = findByRequest(center.id(), request.requestId());
        if (existing.isPresent()) {
            return replayTrial(existing.get(), request, email);
        }
        limiter.check(RateLimiter.key("shop-trial:ip", clientIp), settings.getInt("shop.trials_per_day_per_ip"), DAY);
        limiter.check(RateLimiter.key("shop-order:email", email), settings.getInt("shop.orders_per_day_per_email"), DAY);
        ProductService.ShopProductView product = products.findActive(center.id(), request.productId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Không tìm thấy sản phẩm."));
        if (!"TRIAL".equals(product.kind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_A_TRIAL", "Sản phẩm này không phải học thử.");
        }
        requireCountry(product, request.country());
        requireCanIssue(center, product);
        UUID id = UUID.randomUUID();
        String token = token(id);
        String childName = request.childName() == null || request.childName().isBlank() ? null : request.childName().trim();
        List<UUID> courseIds = product.courses().stream().map(ProductService.ShopCourseRef::id).toList();
        Instant expiresAt = Instant.now().plus(Duration.ofHours(settings.getInt("shop.pending_order_hours")));
        for (int attempt = 0; ; attempt++) {
            String ref = newRef();
            try {
                tx.executeWithoutResult(status -> {
                    jdbc.sql("""
                                INSERT INTO course_orders (id, center_id, product_id, request_id, ref, provider, currency, amount_minor, product_name,
                                                           duration_months, course_ids, buyer_email_enc, buyer_email_bi, child_name, locale,
                                                           access_token_hash, terms_accepted_at, expires_at, kind, ai_buddy_included, ai_buddy_daily_cap)
                                VALUES (:id, :center, :product, :request, :ref, 'FREE', 'VND', 0, :name, :months, CAST(:courses AS jsonb),
                                        :emailEnc, :emailBi, :child, :locale, :tokenHash, now(), :expires, 'TRIAL', :buddy, :buddyCap)""")
                            .param("id", id).param("center", center.id()).param("product", product.id()).param("request", request.requestId()).param("ref", ref)
                            .param("name", product.name()).param("months", product.durationMonths()).param("courses", courseIdsJson(courseIds))
                            .param("emailEnc", cipher.encrypt(EMAIL_CONTEXT, email)).param("emailBi", cipher.blindIndex(EMAIL_CONTEXT, email))
                            .param("child", childName).param("locale", locale(request.locale())).param("tokenHash", sha256(token))
                            .param("expires", OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC))
                            .param("buddy", product.aiBuddyIncluded()).param("buddyCap", product.aiBuddyIncluded() ? product.aiBuddyDailyCap() : null)
                            .update();
                    Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id FOR UPDATE").param("id", id).query(OrderService::mapRow).single();
                    issue(row, null, true);
                });
                return new ShopOrderCreated(id, ref, "PAID", "FREE", "VND", 0L, null, 0L, product.name(), expiresAt, token, null, null, null, null, true);
            } catch (DuplicateKeyException e) {
                Optional<Row> winner = findByRequest(center.id(), request.requestId());
                if (winner.isPresent()) {
                    return replayTrial(winner.get(), request, email);
                }
                if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM course_orders WHERE center_id = :center AND product_id = :product AND kind = 'TRIAL' AND status <> 'CANCELLED' AND buyer_email_bi = :bi AND lower(btrim(coalesce(child_name, ''))) = lower(btrim(:child)))")
                        .param("center", center.id()).param("product", product.id()).param("bi", cipher.blindIndex(EMAIL_CONTEXT, email))
                        .param("child", childName == null ? "" : childName).query(Boolean.class).single()) {
                    throw new ApiException(HttpStatus.CONFLICT, "TRIAL_ALREADY_USED", "Bạn đã đăng ký học thử khoá này cho bé này rồi. Hãy xem email đã nhận mã.");
                }
                if (attempt >= 5) {
                    throw e;
                }
            }
        }
    }

    private ShopOrderCreated replayTrial(Row existing, NewOrder request, String email) {
        if (!existing.productId().equals(request.productId()) || !"TRIAL".equals(existing.kind()) || !sameBuyer(existing, email)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một đơn khác.");
        }
        return new ShopOrderCreated(existing.id(), existing.ref(), existing.displayStatus(Instant.now()), "FREE", "VND", 0L, null, 0L, existing.productName(),
                existing.expiresAt(), token(existing.id()), null, null, null, null, false);
    }

    private ShopOrderCreated place(String centerSlug, NewOrder request, String clientIp, UUID upgradeStudent, UUID signedInStudent) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        if (!request.acceptTerms()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TERMS_REQUIRED", "Bạn cần đồng ý Điều khoản và chính sách không hoàn tiền.");
        }
        String email = normalizeEmail(request.email());
        if (!PROVIDERS.contains(request.provider())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROVIDER_NOT_AVAILABLE", "Cách thanh toán này chưa dùng được.");
        }
        String promoCode = PromoCodes.normalize(request.promoCode());
        // Giá nâng cấp đã trừ tiền gói lẻ nên không giảm thêm.
        if (promoCode != null && upgradeStudent != null) {
            throw promoNotApplicable();
        }
        // Gửi lặp (mạng lỗi, bấm đúp) không tốn hạn mức và không đòi sản phẩm còn bán: trả đơn đã tạo.
        Optional<Row> existing = findByRequest(center.id(), request.requestId());
        if (existing.isPresent()) {
            return replay(existing.get(), request, email, clientIp, signedInStudent);
        }
        // Kiểm trước khi ghi bất cứ gì: mã số thuế sai thì không có đơn nào và không giữ lượt mã giảm giá.
        InvoiceDetails invoice = request.invoice() == null ? null : invoices.check(center.id(), InvoiceRequests.SELLER_CENTER, request.invoice());
        limiter.check(RateLimiter.key("shop-order:ip", clientIp), settings.getInt("shop.orders_per_hour_per_ip"), HOUR);
        limiter.check(RateLimiter.key("shop-order:email", email), settings.getInt("shop.orders_per_day_per_email"), DAY);
        if (promoCode != null) {
            promos.checkLimit("ip", clientIp);
        }

        ProductService.ShopProductView product = buyableProduct(center.id(), request.productId());
        // Nâng cấp là của học sinh đã mua ở đây: không xét nước lại.
        if (upgradeStudent == null) {
            requireCountry(product, request.country());
        }
        List<UUID> courseIds = product.courses().stream().map(ProductService.ShopCourseRef::id).toList();
        if (signedInStudent != null) {
            enrollments.requireNotHeld(signedInStudent, center.id(), courseIds);
        }
        requireCanIssue(center, product);
        String provider = request.provider();
        String gatewayOwner = requireProvider(center, product, provider);
        UpgradeService.Option option = null;
        List<UUID> credited = List.of();
        if (upgradeStudent != null) {
            // Giá nâng cấp tính bằng VND: không trả được bằng cổng USD (PayPal, Stripe).
            if (usd(provider)) {
                throw providerUnavailable();
            }
            option = upgrades.options(center.id(), upgradeStudent, null).stream().filter(o -> o.productId().equals(product.id())).findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "UPGRADE_NOT_AVAILABLE", "Combo này không phải là nâng cấp của bé."));
            credited = upgrades.credit(center.id(), upgradeStudent).credited();
        }
        final List<UUID> creditedFinal = credited;
        final UpgradeService.Option optionFinal = option;
        boolean gateway = !"BANK_QR".equals(provider);
        // Chuyển khoản: chụp tài khoản nhận tiền lúc này (đổi tài khoản sau đó không đổi nơi nhận của đơn đang chờ). requireProvider đã bảo đảm có.
        BankAccounts.Account bank = gateway ? null : bankAccounts.active(center.id()).orElseThrow(OrderService::providerUnavailable);
        String currency = usd(provider) ? "USD" : "VND";
        // Giá chụp theo cổng khách chọn lúc tạo đơn; có mã giảm giá thì đây là giá TRƯỚC giảm.
        long listMinor = option != null ? option.payableVnd() * 100 : priceMinor(product, provider);

        UUID id = UUID.randomUUID();
        String token = token(id);
        String childName = request.childName() == null || request.childName().isBlank() ? null : request.childName().trim();
        Instant expiresAt = Instant.now().plus(Duration.ofHours(settings.getInt("shop.pending_order_hours")));
        // Lượt mã không giữ suốt đời đơn (đơn ảo sẽ khoá mã): tới hạn link cổng, hoặc một khoảng ngắn cho chuyển khoản.
        Instant holdUntil = gateway ? Instant.now().plus(linkLifetime(gatewayOwner, provider)) : transferHold(expiresAt);
        for (int attempt = 0; ; attempt++) {
            String ref = newRef();
            boolean saved = false;
            try {
                PromoCodes.Applied applied = tx.execute(status -> {
                    // Giữ lượt mã CÙNG transaction với câu INSERT đơn: đơn không tạo được thì lượt cũng không mất.
                    PromoCodes.Applied promo = promoCode == null ? null : promos.reserve(new PromoCodes.Use(PromoCodes.COURSE, center.id(), product.id(),
                            promoCode, currency, listMinor, cipher.blindIndex(EMAIL_CONTEXT, email)), PromoCodes.ORDER_COURSE, id, holdUntil);
                    long amountMinor = promo == null ? listMinor : promo.payableMinor();
                    if (upgradeStudent != null) {
                        // Hai lượt nâng cấp của một em đi lần lượt, và khoản trừ phải còn tự do: không có hai đơn cùng trừ một gói lẻ.
                        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "shop-upgrade:" + center.id() + ":" + upgradeStudent)
                                .query(Object.class).single();
                        if (upgrades.reserved(center.id(), creditedFinal) > 0) {
                            throw new ApiException(HttpStatus.CONFLICT, "UPGRADE_CHANGED", "Khoản trừ của bé đã được dùng cho một đơn nâng cấp khác.");
                        }
                    }
                    jdbc.sql("""
                                INSERT INTO course_orders (id, center_id, product_id, request_id, ref, provider, currency, amount_minor, product_name,
                                                           duration_months, course_ids, buyer_email_enc, buyer_email_bi, child_name, locale,
                                                           access_token_hash, terms_accepted_at, expires_at,
                                                           transfer_bank_name, transfer_bank_bin, transfer_account_no, transfer_account_name,
                                                           kind, student_id, credit_minor, credited_order_ids, gateway_owner, ai_buddy_included, ai_buddy_daily_cap,
                                                           promo_code, discount_minor)
                                VALUES (:id, :center, :product, :request, :ref, :provider, :currency, :amount, :name, :months, CAST(:courses AS jsonb),
                                        :emailEnc, :emailBi, :child, :locale, :tokenHash, now(), :expires,
                                        :bankName, :bankBin, :accountNo, :accountName,
                                        :kind, :student, :creditMinor, CAST(:credited AS jsonb), :gatewayOwner, :buddy, :buddyCap,
                                        :promoCode, :discount)""")
                        .param("id", id).param("center", center.id()).param("product", product.id()).param("request", request.requestId())
                        .param("ref", ref).param("provider", provider).param("currency", currency)
                        .param("amount", amountMinor).param("name", product.name()).param("months", product.durationMonths())
                        .param("courses", courseIdsJson(courseIds))
                        .param("emailEnc", cipher.encrypt(EMAIL_CONTEXT, email)).param("emailBi", cipher.blindIndex(EMAIL_CONTEXT, email))
                        .param("child", childName).param("locale", locale(request.locale())).param("tokenHash", sha256(token))
                        .param("expires", OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC))
                        .param("bankName", bank == null ? null : bank.bankName()).param("bankBin", bank == null ? null : bank.bin())
                        .param("accountNo", bank == null ? null : bank.accountNumber()).param("accountName", bank == null ? null : bank.accountName())
                        .param("kind", upgradeStudent == null ? "NEW" : "UPGRADE").param("student", upgradeStudent)
                        .param("creditMinor", optionFinal == null ? 0L : optionFinal.creditVnd() * 100)
                        .param("credited", optionFinal == null ? "[]" : upgrades.creditedJson(creditedFinal))
                        .param("gatewayOwner", gateway ? gatewayOwner : null)
                        .param("buddy", product.aiBuddyIncluded()).param("buddyCap", product.aiBuddyIncluded() ? product.aiBuddyDailyCap() : null)
                        .param("promoCode", promo == null ? null : promo.code()).param("discount", promo == null ? 0L : promo.discountMinor())
                        .update();
                    if (gateway) {
                        // Đơn cổng tạo cùng transaction với đơn mua: không có đơn mua cổng mà thiếu đơn cổng (hay ngược lại).
                        registerGateway(gatewayOwner, new CoursePayments.Registration(center.id(), id, provider, currency, amountMinor));
                    }
                    if (invoice != null) {
                        invoices.save(invoiceOrder(id, center.id(), ref, product.name(), currency, amountMinor, listMinor - amountMinor,
                                locale(request.locale()), null, false), invoice);
                    }
                    return promo;
                });
                saved = true;
                long amountMinor = applied == null ? listMinor : applied.payableMinor();
                // Link sang cổng dựng NGOÀI transaction (PayPal là HTTP ra ngoài). Lỗi PayPal thì đơn còn PENDING: khách gửi lại cùng requestId để lấy link.
                String paymentUrl = gateway ? checkoutUrl(gatewayOwner, id, "Moov App course " + ref, locale(request.locale()), clientIp).orElse(null) : null;
                return new ShopOrderCreated(id, ref, "PENDING", provider, currency, amountMinor, promoCode, listMinor - amountMinor, product.name(), expiresAt,
                        token, paymentUrl, gateway ? gatewayExpiresAt(gatewayOwner, id).orElse(null) : null,
                        bank == null ? null : transfer(ref, amountMinor, bank.bankName(), bank.bin(), bank.accountNumber(), bank.accountName()),
                        bank == null || applied == null ? null : holdUntil, true);
            } catch (DuplicateKeyException e) {
                // Trùng (center, request_id): hai lượt song song, trả đơn của lượt thắng. Trùng (center, ref): sinh mã khác, thử lại.
                Optional<Row> winner = findByRequest(center.id(), request.requestId());
                if (winner.isPresent()) {
                    return replay(winner.get(), request, email, clientIp, signedInStudent);
                }
                if (attempt >= 5) {
                    throw e;
                }
            } catch (ApiException e) {
                // Hai lượt song song cùng requestId: lượt kia đã giữ lượt cuối của mã trong lúc lượt này chờ khoá dòng mã. Trả đơn của lượt kia.
                // Đơn đã lưu rồi thì lỗi là của cổng thanh toán: trả nguyên lỗi, khách gửi lại để lấy link.
                Optional<Row> winner = promoCode == null || saved ? Optional.empty() : findByRequest(center.id(), request.requestId());
                if (winner.isPresent()) {
                    return replay(winner.get(), request, email, clientIp, signedInStudent);
                }
                throw e;
            }
        }
    }

    /**
     * Báo giá một gói kèm mã giảm giá, chưa tạo đơn. Chưa biết người mua (không hỏi email) nên giới hạn theo người mua chỉ xét lúc tạo đơn.
     *
     * @throws ApiException 404 {@code CENTER_NOT_FOUND}, {@code PRODUCT_NOT_FOUND}; 400 {@code PROVIDER_NOT_AVAILABLE}, {@code PRODUCT_IS_TRIAL}; và các lỗi của {@link PromoCodes#quote}
     */
    PromoCodes.PromoQuote promoQuote(String centerSlug, UUID productId, String provider, String code) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        if (!PROVIDERS.contains(provider)) {
            throw providerUnavailable();
        }
        ProductService.ShopProductView product = buyableProduct(center.id(), productId);
        requireProvider(center, product, provider);
        String currency = usd(provider) ? "USD" : "VND";
        return promos.quote(new PromoCodes.Use(PromoCodes.COURSE, center.id(), product.id(), code, currency, priceMinor(product, provider), null)).quoteIn(currency);
    }

    private ProductService.ShopProductView buyableProduct(UUID centerId, UUID productId) {
        ProductService.ShopProductView product = products.findActive(centerId, productId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Không tìm thấy sản phẩm."));
        if ("TRIAL".equals(product.kind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PRODUCT_IS_TRIAL", "Sản phẩm học thử không mua được: hãy đăng ký học thử.");
        }
        return product;
    }

    /** VND x 100 như đơn nạp credit; USD theo cent. */
    private static long priceMinor(ProductService.ShopProductView product, String provider) {
        return usd(provider) ? product.priceUsdCents() : product.priceVnd() * 100;
    }

    /** Trạng thái đơn cho trình duyệt đã tạo đơn. Token sai, đơn của trung tâm khác hay không có đều là cùng một 404. */
    ShopPublicOrder publicView(String centerSlug, UUID orderId, String token) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug).orElseThrow(OrderService::notFound);
        Row row = findOwnRow(center.id(), orderId, token);
        String code = "PAID".equals(row.status()) && row.codeId() != null ? codes.availableCode(center.id(), row.codeId()).orElse(null) : null;
        InvoiceRequests.InvoiceOrderState state = invoiceOrder(row).state();
        boolean heldTransfer = discountedTransfer(row);
        Optional<PromoCodes.Hold> hold = heldTransfer ? promos.hold(PromoCodes.ORDER_COURSE, row.id()) : Optional.empty();
        Boolean promoHeld = heldTransfer ? hold.map(PromoCodes.Hold::held).orElse(false) : null;
        return new ShopPublicOrder(row.ref(), row.displayStatus(Instant.now()), row.productName(), row.durationMonths(), row.provider(), row.currency(),
                row.amountMinor(), row.promoCode(), row.discountMinor(), row.expiresAt(), code, Boolean.FALSE.equals(promoHeld) ? null : pendingTransfer(row), "UPGRADE".equals(row.kind()),
                "TRIAL".equals(row.kind()), invoices.summary(InvoiceRequests.SELLER_CENTER, InvoiceRequests.ORDER_COURSE, List.of(state)).get(row.id()),
                hold.map(PromoCodes.Hold::until).orElse(null), promoHeld, promoRefused(row));
    }

    /**
     * Người mua xin (hay sửa) hoá đơn do trung tâm xuất. Khoá dòng đơn như khi chốt tiền, để tiền về cùng lúc không làm người bán lỡ yêu cầu.
     *
     * @throws ApiException 404 {@code ORDER_NOT_FOUND}; và các lỗi của {@link InvoiceRequests#save}
     */
    InvoiceRequests.InvoiceSummary saveInvoice(String centerSlug, UUID orderId, String token, InvoiceDetails details) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug).orElseThrow(OrderService::notFound);
        // Token sai là 404 trước khi tính hạn mức: không đốt được hạn mức của đơn không phải của mình.
        findOwnRow(center.id(), orderId, token);
        invoices.checkSaveLimit(orderId);
        return tx.execute(status -> {
            Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id AND center_id = :center FOR UPDATE")
                    .param("id", orderId).param("center", center.id()).query(OrderService::mapRow).optional().orElseThrow(OrderService::notFound);
            InvoiceRequests.InvoiceOrder order = invoiceOrder(row);
            invoices.save(order, details);
            return invoices.summary(InvoiceRequests.SELLER_CENTER, InvoiceRequests.ORDER_COURSE, List.of(order.state())).get(orderId);
        });
    }

    /** Rút yêu cầu hoá đơn đã gửi kèm một đơn còn chờ trả (người mua bỏ tích trước khi đi trả). Cùng cổng quyền và khoá dòng đơn như {@link #saveInvoice}. */
    void withdrawInvoice(String centerSlug, UUID orderId, String token) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug).orElseThrow(OrderService::notFound);
        findOwnRow(center.id(), orderId, token);
        tx.executeWithoutResult(status -> {
            Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id AND center_id = :center FOR UPDATE")
                    .param("id", orderId).param("center", center.id()).query(OrderService::mapRow).optional().orElseThrow(OrderService::notFound);
            if ("PAID".equals(row.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "ORDER_ALREADY_PAID", "Đơn đã trả tiền nên không rút được yêu cầu hoá đơn.");
            }
            if (!"PENDING".equals(row.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "INVOICE_NOT_AVAILABLE", "Đơn này không nhận yêu cầu xuất hoá đơn.");
            }
            invoices.withdraw(InvoiceRequests.ORDER_COURSE, orderId);
        });
    }

    private static InvoiceRequests.InvoiceOrder invoiceOrder(Row row) {
        // Học thử không có hoá đơn; đơn huỷ chưa thu được tiền cũng không.
        return invoiceOrder(row.id(), row.centerId(), row.ref(), row.productName(), row.currency(), row.amountMinor(), row.discountMinor(), row.locale(),
                row.paidAt(), "CANCELLED".equals(row.status()) || "TRIAL".equals(row.kind()));
    }

    private static InvoiceRequests.InvoiceOrder invoiceOrder(UUID id, UUID centerId, String ref, String description, String currency, long amountMinor,
                                                             long discountMinor, String locale, Instant paidAt, boolean closed) {
        return new InvoiceRequests.InvoiceOrder(InvoiceRequests.SELLER_CENTER, centerId, InvoiceRequests.ORDER_COURSE, id, ref, description, currency,
                amountMinor, discountMinor, locale, paidAt, closed);
    }

    /**
     * Người mua tự huỷ đơn mua mới CHƯA trả của mình, để lượt mã giảm giá đang giữ được trả lại (đơn VNPAY, Stripe giữ tới hạn link vì link còn trả
     * được). Gọi lặp không sao. Tiền về sau khi huỷ vẫn theo luật cũ: cổng và đối soát tự động vẫn phát mã, người bán vẫn xác nhận chuyển khoản được.
     * Đơn nâng cấp không huỷ được: huỷ rồi đặt đơn khác sẽ dùng khoản trừ của gói lẻ hai lần khi cả hai cùng được trả.
     *
     * @throws ApiException 404 {@code ORDER_NOT_FOUND}; 409 {@code ORDER_ALREADY_PAID}, {@code ORDER_NOT_CANCELLABLE}
     */
    ShopPublicOrder cancelByBuyer(String centerSlug, UUID orderId, String token) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug).orElseThrow(OrderService::notFound);
        findOwnRow(center.id(), orderId, token);
        tx.executeWithoutResult(status -> doCancel(center.id(), orderId, null));
        return publicView(centerSlug, orderId, token);
    }

    /** Đơn của trình duyệt đã tạo nó: token sai, đơn của trung tâm khác hay không có đều là cùng một 404. */
    private Row findOwnRow(UUID centerId, UUID orderId, String token) {
        Row row = findRow(centerId, orderId).orElseThrow(OrderService::notFound);
        if (token == null || !MessageDigest.isEqual(sha256(token).getBytes(StandardCharsets.UTF_8), row.tokenHash().getBytes(StandardCharsets.UTF_8))) {
            throw notFound();
        }
        return row;
    }

    // ── Trung tâm ─────────────────────────────────────────────────────────────

    /** @param status lọc theo trạng thái hiển thị (PENDING, PAID, EXPIRED, CANCELLED); null là tất cả; @param query mã đơn hay một phần của nó */
    PageResponse<ShopOrderView> list(UUID centerId, String status, String query, Paging paging) {
        String q = query == null ? "" : query.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        String filter = status == null ? "" : status;
        String where = " WHERE center_id = :center AND (:q = '' OR ref LIKE '%' || :q || '%') AND (CASE"
                + " WHEN status = 'PENDING' AND expires_at < now() THEN 'EXPIRED' ELSE status END = :status OR :status = '')";
        long total = jdbc.sql("SELECT count(*) FROM course_orders" + where)
                .param("center", centerId).param("q", q).param("status", filter).query(Long.class).single();
        List<Row> rows = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders" + where + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .param("center", centerId).param("q", q).param("status", filter).param("limit", paging.size()).param("offset", paging.offset())
                .query(OrderService::mapRow).list();
        return new PageResponse<>(views(rows), paging.page(), paging.size(), total);
    }

    ShopOrderView get(UUID centerId, UUID orderId) {
        return views(List.of(findRow(centerId, orderId).orElseThrow(OrderService::notFound))).getFirst();
    }

    /**
     * Người bán xác nhận đã nhận tiền (chuyển khoản VietQR) và hệ thống phát mã. Xác nhận lại đơn đã trả thì không làm gì và không
     * tạo mã thứ hai.
     *
     * @throws ApiException 404 {@code ORDER_NOT_FOUND}; 409 {@code ORDER_CANCELLED}, {@code CENTER_NOT_ACTIVE}, {@code CODE_ISSUING_BLOCKED},
     *                      {@code CREDIT_INSUFFICIENT}
     */
    ShopOrderView settle(UUID centerId, UUID orderId, UUID confirmedByStaffId) {
        tx.executeWithoutResult(status -> doSettle(centerId, orderId, confirmedByStaffId));
        return get(centerId, orderId);
    }

    /**
     * Cổng báo đơn đã trả ({@link CourseOrderSettlement}), chạy trong transaction chốt đơn cổng. Tiền đã thu là sự thật: đơn mua đã
     * bị huỷ hay quá hạn vẫn phát mã (không để IPN lỗi mãi). Thiếu credit hay trung tâm bị khoá làm ném lỗi: đơn cổng còn PENDING
     * và cổng gọi lại sau.
     */
    @Override
    public void markPaid(UUID courseOrderId, UUID centerId, String currency, long amountMinor, String source) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id FOR UPDATE")
                .param("id", courseOrderId).query(OrderService::mapRow).optional().orElseThrow(OrderService::notFound);
        if (!row.centerId().equals(centerId) || !row.currency().equals(currency) || row.amountMinor() != amountMinor) {
            // Đơn cổng không khớp đơn mua (trung tâm, tiền tệ hay số tiền): không phát mã. Chỉ xảy ra khi người gọi CoursePayments.register truyền sai.
            throw new IllegalStateException("Đơn cổng không khớp đơn mua " + courseOrderId);
        }
        issue(row, null, true);
    }

    @Override
    public java.util.Optional<BankTransferOrder> findBankTransfer(UUID centerId, String ref) {
        return jdbc.sql("SELECT id, status, currency, amount_minor, transfer_account_no, status = 'CANCELLED' AND NOT cancelled_by_buyer AS seller_cancelled FROM course_orders WHERE center_id = :center AND ref = :ref AND provider = 'BANK_QR' AND kind IN ('NEW', 'UPGRADE') FOR UPDATE")
                .param("center", centerId).param("ref", ref)
                .query((rs, i) -> new BankTransferOrder(rs.getObject("id", UUID.class), rs.getString("status"), rs.getString("currency"), rs.getLong("amount_minor"), rs.getString("transfer_account_no"), rs.getBoolean("seller_cancelled")))
                .optional();
    }

    @Override
    public boolean reclaimPromo(UUID courseOrderId, Instant heldUntil) {
        return lockedOrder(courseOrderId, () -> promos.reclaim(PromoCodes.ORDER_COURSE, courseOrderId, heldUntil));
    }

    @Override
    public boolean capturePromo(UUID courseOrderId, Instant until) {
        return lockedOrder(courseOrderId, () -> promos.capture(PromoCodes.ORDER_COURSE, courseOrderId, until));
    }

    /** Khoá đơn trước, mã sau: cùng thứ tự với chốt tiền và huỷ đơn. */
    private boolean lockedOrder(UUID courseOrderId, BooleanSupplier promo) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            jdbc.sql("SELECT id FROM course_orders WHERE id = :id FOR UPDATE").param("id", courseOrderId).query(UUID.class).optional();
            return promo.getAsBoolean();
        }));
    }

    private void doSettle(UUID centerId, UUID orderId, UUID confirmedBy) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id AND center_id = :center FOR UPDATE")
                .param("id", orderId).param("center", centerId).query(OrderService::mapRow).optional().orElseThrow(OrderService::notFound);
        if (!"BANK_QR".equals(row.provider())) {
            // Đơn qua VNPAY hay PayPal chỉ được chốt bởi cổng (IPN, đối soát), không bằng tay: bấm tay là phát mã không có tiền.
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_PAID_BY_GATEWAY", "Đơn này thanh toán qua cổng, hệ thống tự xác nhận khi cổng báo đã trả.");
        }
        issue(row, confirmedBy, false);
    }

    /** Đơn đã khoá FOR UPDATE. @param fromGateway tiền đã về qua cổng: bỏ qua việc đơn đã huỷ */
    private void issue(Row row, UUID confirmedBy, boolean fromGateway) {
        UUID centerId = row.centerId();
        UUID orderId = row.id();
        if ("PAID".equals(row.status())) {
            return;
        }
        // Người mua huỷ sau khi đã chuyển tiền thì người bán vẫn phải giao được hàng. Đơn người bán tự huỷ thì không.
        if ("CANCELLED".equals(row.status()) && !fromGateway && !row.cancelledByBuyer()) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_CANCELLED", "Đơn này đã bị huỷ.");
        }
        CenterLookup.CenterRef center = centers.findById(centerId).orElseThrow(OrderService::centerGone);
        boolean exempt = centers.shopCreditExempt(centerId);
        // Cờ AI Buddy do đơn CHỤP lúc tạo (K4c): sửa sản phẩm sau đó không đổi thứ người mua đã trả tiền.
        record Buddy(boolean included, Integer cap) {
        }
        Buddy buddy = jdbc.sql("SELECT ai_buddy_included, ai_buddy_daily_cap FROM course_orders WHERE id = :id").param("id", row.id())
                .query((rs, i) -> new Buddy(rs.getBoolean(1), (Integer) rs.getObject(2))).single();
        CodeIssuing.Request codeRequest = new CodeIssuing.Request(centerId, row.courseIds(), row.durationMonths(), row.id(),
                "Đơn " + row.ref(), "shop-order:" + row.id(), !exempt, buddy.included(), buddy.cap(), "TRIAL".equals(row.kind()));
        boolean upgrade = "UPGRADE".equals(row.kind());
        // Nâng cấp: mã tạo ra được kích hoạt luôn cho em (không cần phụ huynh nhập mã), nên không gửi email mã.
        CodeIssuing.Issued issued = upgrade ? codes.issueAndActivate(codeRequest, row.studentId()) : codes.issueOne(codeRequest);
        jdbc.sql("""
                        UPDATE course_orders SET status = 'PAID', paid_at = now(), confirmed_by = :by, batch_id = :batch, code_id = :code, updated_at = now()
                         WHERE id = :id AND status IN ('PENDING', 'CANCELLED')""")
                .param("by", confirmedBy).param("batch", issued.batchId()).param("code", issued.codeId()).param("id", row.id()).update();
        promos.confirm(PromoCodes.ORDER_COURSE, orderId);
        invoices.orderPaid(InvoiceRequests.ORDER_COURSE, orderId);
        if (!upgrade) {
            sendCode(center, row, issued.code());
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ref", row.ref());
        payload.put("amountMinor", row.amountMinor());
        payload.put("provider", row.provider());
        payload.put("creditFree", exempt);
        audit.record(confirmedBy == null ? AuditLog.ACTOR_SYSTEM : AuditLog.ACTOR_STAFF, confirmedBy, centerId, "shop.order_paid", "course_order", row.id().toString(), payload);
        // Học thử không có tiền nên không báo. Cùng transaction với PAID: rollback thì thông báo cũng mất, IPN lặp đã trả về ở đầu method.
        if (!"TRIAL".equals(row.kind())) {
            notices.toOwner(centerId, StaffInbox.Kind.ORDER_PAID, Map.of("orderId", row.id(), "ref", row.ref(), "productName", row.productName(),
                    "amountMinor", row.amountMinor(), "currency", row.currency()), "order:" + row.id());
        }
    }

    /** Huỷ đơn chưa trả (người bán). Đơn đã trả không huỷ được ở đây: huỷ mã là việc ở màn mã kích hoạt. Gọi lặp không sao. */
    ShopOrderView cancel(UUID centerId, UUID orderId, UUID staffId) {
        tx.executeWithoutResult(status -> doCancel(centerId, orderId, staffId));
        return get(centerId, orderId);
    }

    /** Trong transaction của người gọi: khoá dòng đơn, huỷ, trả lại lượt mã. @param staffId null khi người mua tự huỷ */
    private void doCancel(UUID centerId, UUID orderId, UUID staffId) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id AND center_id = :center FOR UPDATE")
                .param("id", orderId).param("center", centerId).query(OrderService::mapRow).optional().orElseThrow(OrderService::notFound);
        if ("PAID".equals(row.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_ALREADY_PAID", "Đơn đã trả tiền, không huỷ được ở đây.");
        }
        boolean byBuyer = staffId == null;
        if (byBuyer && !"NEW".equals(row.kind())) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_CANCELLABLE", "Đơn này không tự huỷ được. Hãy liên hệ trung tâm.");
        }
        if ("CANCELLED".equals(row.status())) {
            return;
        }
        jdbc.sql("UPDATE course_orders SET status = 'CANCELLED', cancelled_by_buyer = :byBuyer, updated_at = now() WHERE id = :id")
                .param("byBuyer", byBuyer).param("id", row.id()).update();
        // Người mua huỷ đơn VNPAY hay Stripe: link đã phát vẫn trả được, nên lượt giữ tới hạn link. Trả lại ngay thì huỷ rồi trả là giảm giá vô hạn.
        if (!byBuyer || !("VNPAY".equals(row.provider()) || "STRIPE".equals(row.provider()))) {
            promos.release(PromoCodes.ORDER_COURSE, row.id());
        }
        audit.record(staffId == null ? AuditLog.ACTOR_SYSTEM : AuditLog.ACTOR_STAFF, staffId, centerId, "shop.order_cancel", "course_order", row.id().toString(),
                staffId == null ? Map.of("ref", row.ref(), "byBuyer", true) : Map.of("ref", row.ref()));
    }

    /**
     * Gửi lại email mã cho đơn đã trả mà mã còn chưa kích hoạt. Tối đa 3 lần mỗi giờ mỗi đơn: nút này không thành đường gửi thư rác.
     *
     * @throws ApiException 409 {@code ORDER_NOT_PAID}, {@code CODE_NOT_SENDABLE}; 429 {@code RATE_LIMITED}
     */
    void resend(UUID centerId, UUID orderId, UUID staffId) {
        tx.executeWithoutResult(status -> {
            Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id AND center_id = :center FOR UPDATE")
                    .param("id", orderId).param("center", centerId).query(OrderService::mapRow).optional().orElseThrow(OrderService::notFound);
            if (!"PAID".equals(row.status()) || row.codeId() == null) {
                throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_PAID", "Đơn chưa trả tiền nên chưa có mã.");
            }
            String code = codes.availableCode(centerId, row.codeId())
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "CODE_NOT_SENDABLE", "Mã đã kích hoạt, đã huỷ hoặc đã hết hạn nên không gửi lại được."));
            limiter.check(RateLimiter.key("shop-resend:order", row.id().toString()), settings.getInt("shop.resends_per_hour_per_order"), HOUR);
            CenterLookup.CenterRef center = centers.findById(centerId).orElseThrow(OrderService::centerGone);
            sendCode(center, row, code);
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "shop.order_resend", "course_order", row.id().toString(), Map.of("ref", row.ref()));
        });
    }

    // ── Nội bộ ────────────────────────────────────────────────────────────────

    /** Email mã gửi qua mẫu {@code activation-code} có sẵn (B7): cùng nội dung và cùng cách giấu mã trong hàng đợi. */
    private void sendCode(CenterLookup.CenterRef center, Row row, String displayCode) {
        String email = cipher.decrypt(EMAIL_CONTEXT, row.emailEnc());
        outbox.enqueue(email, EmailOutbox.CODE_TEMPLATE, row.locale(), EmailOutbox.branded(Map.of(
                "centerName", center.name(),
                "courseTitle", catalog.joinedTitles(row.courseIds(), row.locale()),
                "code", displayCode,
                "activateUrl", urls.student(center.slug(), "/activate")), centers.hidesMoovBadge(center.id())));
    }

    /** Trung tâm phải tạo được mã khi tiền về: ACTIVE, không bị khoá tạo mã, đủ credit nếu mã này phải trừ credit. */
    /**
     * Gói chỉ bán ở vài nước (V160) thì người mua phải ở một trong số đó. Nước do người mua khai: đây là phạm vi bán của trung tâm, không
     * phải hàng rào chống người cố tình khai sai.
     */
    private static void requireCountry(ProductService.ShopProductView product, String country) {
        if (product.countries() == null) {
            return;
        }
        if (country == null || country.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COUNTRY_REQUIRED", "Hãy chọn nước của bạn.");
        }
        if (!product.countries().contains(country.trim().toUpperCase(java.util.Locale.ROOT))) {
            throw new ApiException(HttpStatus.CONFLICT, "PRODUCT_NOT_IN_COUNTRY", "Gói này chưa bán ở nước của bạn.");
        }
    }

    private void requireCanIssue(CenterLookup.CenterRef center, ProductService.ShopProductView product) {
        if (!center.active()) {
            throw unavailable();
        }
        List<UUID> courseIds = product.courses().stream().map(ProductService.ShopCourseRef::id).toList();
        // Khoá đã lưu trữ hay gỡ khỏi trung tâm thì không ra được mã: từ chối đơn (cả trung tâm miễn credit), không báo "không tìm thấy khoá".
        int cost;
        try {
            cost = codes.creditCost(center.id(), courseIds, product.durationMonths());
        } catch (ApiException e) {
            throw "COURSE_NOT_FOUND".equals(e.code()) ? unavailable() : e;
        }
        CreditQuery.Issuing issuing = credit.issuing(center.id()).orElseThrow(OrderService::unavailable);
        // Cờ khoá tạo mã chặn cả mã 0 credit (LedgerService.chargeCodeIssue), nên trung tâm miễn credit cũng phải qua bước này.
        boolean exempt = centers.shopCreditExempt(center.id());
        if (issuing.blocked() || (!exempt && issuing.balance() < cost)) {
            throw unavailable();
        }
    }

    private ShopOrderCreated replay(Row existing, NewOrder request, String email, String clientIp, UUID signedInStudent) {
        // Giá là giá đã chụp vào đơn: không kiểm mã lại, không tốn lượt nữa. Đổi mã là một đơn khác.
        if (!existing.productId().equals(request.productId()) || !existing.provider().equals(request.provider()) || !sameBuyer(existing, email)
                || !Objects.equals(existing.promoCode(), PromoCodes.normalize(request.promoCode()))) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một đơn khác.");
        }
        // Đơn chưa trả mà em đã có khoá từ nguồn khác: không đưa lại link hay tài khoản để trả tiền. Đơn nâng cấp có luật riêng.
        if (signedInStudent != null && "NEW".equals(existing.kind()) && "PENDING".equals(existing.displayStatus(Instant.now()))) {
            enrollments.requireNotHeld(signedInStudent, existing.centerId(), existing.courseIds());
        }
        // PayPal đã bị từ chối capture vì mã hết lượt thì đơn đó đóng hẳn (kể cả khi mã có chỗ lại): không bao giờ đưa lại link cũ.
        if (promoRefused(existing)) {
            throw promoUsedUp();
        }
        // Chuyển khoản: lượt còn giữ thì để nguyên hạn (gửi lặp không gia hạn, không thì một đơn chưa trả khoá mã tới hết hạn đơn). Đã hết giữ thì lấy lại
        // tốn hạn mức như một đơn mới, đếm trước và ngoài transaction.
        if (discountedTransfer(existing) && !promos.hold(PromoCodes.ORDER_COURSE, existing.id()).map(PromoCodes.Hold::held).orElse(false)) {
            limiter.check(RateLimiter.key("shop-order:ip", clientIp), settings.getInt("shop.orders_per_hour_per_ip"), HOUR);
            limiter.check(RateLimiter.key("shop-order:email", email), settings.getInt("shop.orders_per_day_per_email"), DAY);
            existing = reclaimForResend(existing.id(), transferHold(existing.expiresAt()));
        }
        String paymentUrl = null;
        Instant paymentExpiresAt = null;
        if (!"BANK_QR".equals(existing.provider()) && "PENDING".equals(existing.status()) && existing.expiresAt().isAfter(Instant.now())) {
            // Đơn cổng sống 15 phút, đơn mua sống lâu hơn: link hết hạn thì cấp đơn cổng mới (đơn cũ đóng, trả muộn vào nó vẫn được chốt).
            // Đơn đi đúng đường đã chọn lúc tạo (cổng Moov hay cổng riêng), dù sau đó trung tâm đổi cờ miễn credit.
            String owner = existing.gatewayOwner();
            // Sắp đưa link: lượt đã hết giữ thì phải giành lại được. Làm TRƯỚC khi đăng ký đơn cổng và ở transaction riêng: giữ khoá mã hay khoá đơn
            // trong lúc đăng ký sẽ ngược thứ tự khoá với lúc tạo đơn và lúc chốt tiền.
            // Giữ trọn một đời link mới: link cũ còn sống lúc này có thể hết hạn ngay trước khi đăng ký, và đơn cổng mới sống đủ lâu. Giữ dư vài phút không sao.
            if (existing.promoCode() != null) {
                // Mỗi lần như vậy giữ lượt thêm một đời link nên tính như một lượt đặt đơn theo IP, không thì một đơn chưa trả khoá mã tới hết hạn đơn.
                // Không tính theo email: người mua bấm "Tiếp tục thanh toán" vài lần không được bị chặn cả ngày.
                limiter.check(RateLimiter.key("shop-order:ip", clientIp), settings.getInt("shop.orders_per_hour_per_ip"), HOUR);
                existing = reclaimForResend(existing.id(), Instant.now().plus(linkLifetime(owner, existing.provider())));
            }
            if ("PENDING".equals(existing.displayStatus(Instant.now()))) {
                registerGateway(owner, new CoursePayments.Registration(existing.centerId(), existing.id(), existing.provider(), existing.currency(), existing.amountMinor()));
                paymentUrl = checkoutUrl(owner, existing.id(), "Moov App course " + existing.ref(), locale(request.locale()), clientIp).orElse(null);
                paymentExpiresAt = gatewayExpiresAt(owner, existing.id()).orElse(null);
            }
        }
        return new ShopOrderCreated(existing.id(), existing.ref(), existing.displayStatus(Instant.now()), existing.provider(), existing.currency(),
                existing.amountMinor(), existing.promoCode(), existing.discountMinor(), existing.productName(), existing.expiresAt(), token(existing.id()), paymentUrl, paymentExpiresAt,
                pendingTransfer(existing), discountedTransfer(existing) ? promos.hold(PromoCodes.ORDER_COURSE, existing.id()).map(PromoCodes.Hold::until).orElse(null) : null,
                false);
    }

    /**
     * Giữ lại lượt cho một lần GỬI LẶP, khác {@link #reclaimPromo} ở chỗ đơn đọc lại dưới khoá phải CÒN chờ trả và chưa hết hạn: lần đọc đầu có thể cũ
     * (đơn vừa bị huỷ hay vừa trả) và không được hồi sinh lượt của nó. Tiền đã về (báo có ngân hàng, capture) thì dùng {@link #reclaimPromo}.
     *
     * @return đơn như đọc dưới khoá: phản hồi phải dựng từ dòng này
     */
    private Row reclaimForResend(UUID orderId, Instant heldUntil) {
        return tx.execute(status -> {
            Row row = jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id FOR UPDATE").param("id", orderId).query(OrderService::mapRow).single();
            if ("PENDING".equals(row.displayStatus(Instant.now())) && !promos.reclaim(PromoCodes.ORDER_COURSE, orderId, heldUntil)) {
                throw promoUsedUp();
            }
            return row;
        });
    }

    /** Đơn chuyển khoản có mã giảm giá còn chờ trả: chỉ loại này có "lượt giữ" để nói với người mua. */
    private static boolean discountedTransfer(Row row) {
        return "BANK_QR".equals(row.provider()) && row.promoCode() != null && "PENDING".equals(row.displayStatus(Instant.now()));
    }

    private boolean promoRefused(Row row) {
        if (row.promoCode() == null || row.gatewayOwner() == null || "PAID".equals(row.status())) {
            return false;
        }
        return "CENTER".equals(row.gatewayOwner()) ? centerGateways.promoRefused(row.id()) : payments.promoRefused(row.id());
    }

    private static ApiException promoUsedUp() {
        return new ApiException(HttpStatus.CONFLICT, "PROMO_USED_UP", "Mã giảm giá đã hết lượt.");
    }

    /**
     * Gửi lặp chỉ hợp lệ khi cùng người mua: email khác mà vẫn trả đơn cũ thì mã vào email cũ trong khi phụ huynh tin là vào email mới.
     * Email đã chuẩn hoá ({@link #normalizeEmail}) ở cả hai phía.
     */
    private boolean sameBuyer(Row existing, String email) {
        return cipher.decrypt(EMAIL_CONTEXT, existing.emailEnc()).equals(email);
    }

    /**
     * Cách thanh toán của đơn: BANK_QR cần tài khoản nhận tiền. Cổng (VNPAY, PayPal, Stripe) có hai chủ: trung tâm bán lẻ của Moov ({@code shop_credit_exempt}) dùng cổng
     * CỦA MOOV (tiền về tài khoản Moov; không có Stripe); trung tâm khác dùng cổng RIÊNG của họ (K10; tiền về thẳng tài khoản của họ), và chỉ cách họ ĐÃ KẾT NỐI đủ.
     * PayPal và Stripe tính bằng USD nên cần giá USD của sản phẩm.
     *
     * @return {@code null} với BANK_QR, {@code MOOV} hay {@code CENTER} với cổng (chụp vào {@code course_orders.gateway_owner})
     */
    private String requireProvider(CenterLookup.CenterRef center, ProductService.ShopProductView product, String provider) {
        if ("BANK_QR".equals(provider)) {
            // Chưa đặt tài khoản nhận tiền thì không nhận đơn chuyển khoản (người mua không có nơi để chuyển).
            if (bankAccounts.active(center.id()).isEmpty()) {
                throw providerUnavailable();
            }
            return null;
        }
        if (usd(provider) && product.priceUsdCents() == null) {
            throw providerUnavailable();
        }
        if (centers.shopCreditExempt(center.id())) {
            if (!"STRIPE".equals(provider) && payments.available(provider)) {
                return "MOOV";
            }
            throw providerUnavailable();
        }
        if (centerGateways.connected(center.id()).contains(provider)) {
            return "CENTER";
        }
        throw providerUnavailable();
    }

    private static boolean usd(String provider) {
        return "PAYPAL".equals(provider) || "STRIPE".equals(provider);
    }

    private Duration linkLifetime(String owner, String provider) {
        return "CENTER".equals(owner) ? centerGateways.linkLifetime(provider) : payments.linkLifetime(provider);
    }

    /** Chuyển khoản: giữ lượt {@code promo.transfer_hold_minutes}, không bao giờ lâu hơn đơn. */
    private Instant transferHold(Instant orderExpiresAt) {
        Instant hold = Instant.now().plus(Duration.ofMinutes(settings.getInt("promo.transfer_hold_minutes")));
        return hold.isBefore(orderExpiresAt) ? hold : orderExpiresAt;
    }

    private void registerGateway(String owner, CoursePayments.Registration registration) {
        if ("CENTER".equals(owner)) {
            centerGateways.register(registration);
        } else {
            payments.register(registration);
        }
    }

    private Optional<String> checkoutUrl(String owner, UUID orderId, String description, String locale, String clientIp) {
        return "CENTER".equals(owner) ? centerGateways.checkoutUrl(orderId, description, locale, clientIp) : payments.checkoutUrl(orderId, description, locale, clientIp);
    }

    private Optional<Instant> gatewayExpiresAt(String owner, UUID orderId) {
        return "CENTER".equals(owner) ? centerGateways.expiresAt(orderId) : payments.expiresAt(orderId);
    }

    private Optional<Row> findByRequest(UUID centerId, UUID requestId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE center_id = :center AND request_id = :request")
                .param("center", centerId).param("request", requestId).query(OrderService::mapRow).optional();
    }

    private Optional<Row> findRow(UUID centerId, UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM course_orders WHERE id = :id AND center_id = :center")
                .param("id", orderId).param("center", centerId).query(OrderService::mapRow).optional();
    }

    private List<ShopOrderView> views(List<Row> rows) {
        Instant now = Instant.now();
        // Một câu SELECT cho cả trang: mã nào đã hết "còn dùng được" (kích hoạt, huỷ, hết hạn).
        Map<UUID, UUID> codeOwners = new java.util.HashMap<>();
        rows.stream().filter(r -> r.codeId() != null).forEach(r -> codeOwners.put(r.codeId(), r.centerId()));
        Set<UUID> unavailable = codeOwners.isEmpty() ? Set.of() : codes.unavailable(rows.getFirst().centerId(), codeOwners.keySet());
        return rows.stream().map(r -> new ShopOrderView(r.id(), r.ref(), r.displayStatus(now), r.provider(), r.currency(), r.amountMinor(), r.promoCode(),
                r.discountMinor(), r.productName(),
                r.durationMonths(), maskEmail(cipher.decrypt(EMAIL_CONTEXT, r.emailEnc())), r.childName(), r.createdAt(), r.expiresAt(), r.paidAt(),
                r.codeId() != null && unavailable.contains(r.codeId()), transferAccountLabel(r), "UPGRADE".equals(r.kind()), "TRIAL".equals(r.kind()),
                r.cancelledByBuyer())).toList();
    }

    /** Tài khoản nhận tiền đã chụp vào đơn chuyển khoản (ngân hàng và 4 số cuối): chủ trung tâm thấy đơn đang chờ trỏ tới tài khoản nào sau khi đổi tài khoản. */
    private static String transferAccountLabel(Row r) {
        String no = r.transferAccountNo();
        return no == null ? null : r.transferBankName() + " ••" + no.substring(Math.max(0, no.length() - 4));
    }

    /** Token của trình duyệt đã tạo đơn: dẫn xuất từ id đơn bằng khoá của server (gửi lặp cùng requestId ra lại đúng token); DB chỉ giữ SHA-256. */
    private String token(UUID orderId) {
        return cipher.blindIndex("course-order-token", orderId.toString()).substring(0, 32);
    }

    private String courseIdsJson(List<UUID> ids) {
        try {
            return json.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Các cách thanh toán cửa hàng của trung tâm đang nhận (theo thứ tự hiển thị), để trang mua chỉ hiện cách dùng được: chuyển khoản khi trung tâm đã đặt
     * tài khoản; VNPAY và PayPal của Moov chỉ ở trung tâm bán lẻ của Moov (tiền về tài khoản Moov) và khi cổng đã cấu hình; trung tâm khác hiện cổng riêng đã kết nối đủ (K10, kể cả Stripe). PayPal và Stripe còn cần giá USD của từng sản phẩm.
     */
    List<String> paymentMethods(CenterLookup.CenterRef center) {
        UUID centerId = center.id();
        List<String> methods = new java.util.ArrayList<>();
        // Cửa hàng đóng (trung tâm không ACTIVE, bị khoá tạo mã, hết credit): không hiện cách trả tiền nào, trang mua báo "chưa mở" thay vì để phụ huynh điền form rồi
        // gặp SHOP_UNAVAILABLE (cùng điều kiện với requireCanIssue, trừ phần phụ thuộc sản phẩm).
        CreditQuery.Issuing issuing = center.active() ? credit.issuing(centerId).orElse(null) : null;
        if (issuing == null || issuing.blocked() || (!centers.shopCreditExempt(centerId) && issuing.balance() < 1)) {
            return methods;
        }
        if (centers.shopCreditExempt(centerId)) {
            if (payments.available("VNPAY")) {
                methods.add("VNPAY");
            }
            if (payments.available("PAYPAL")) {
                methods.add("PAYPAL");
            }
        } else {
            // Trung tâm khác: cổng riêng đã kết nối đủ (VNPAY, PayPal, Stripe).
            methods.addAll(centerGateways.connected(centerId));
        }
        if (bankAccounts.active(centerId).isPresent()) {
            methods.add("BANK_QR");
        }
        return methods;
    }

    /** Nội dung chuyển khoản: tiền tố cố định cộng mã đơn, ngắn hơn trần của chuẩn VietQR. */
    static String transferContent(String ref) {
        return "MOOV" + ref;
    }

    private static ShopTransfer transfer(String ref, long amountMinor, String bankName, String bin, String accountNo, String accountName) {
        long amountVnd = amountMinor / 100;
        String content = transferContent(ref);
        return new ShopTransfer(bankName, accountNo, accountName, amountVnd, content, VietQr.payload(bin, accountNo, amountVnd, content));
    }

    /** Thông tin chuyển khoản của đơn BANK_QR còn chờ trả (chưa quá hạn); đơn khác, đơn đã trả hay hết hạn thì không có. */
    private static ShopTransfer pendingTransfer(Row row) {
        if (!"BANK_QR".equals(row.provider()) || !"PENDING".equals(row.displayStatus(Instant.now())) || row.transferAccountNo() == null) {
            return null;
        }
        return transfer(row.ref(), row.amountMinor(), row.transferBankName(), row.transferBankBin(), row.transferAccountNo(), row.transferAccountName());
    }

    private static ApiException providerUnavailable() {
        return new ApiException(HttpStatus.BAD_REQUEST, "PROVIDER_NOT_AVAILABLE", "Cách thanh toán này chưa dùng được.");
    }

    private static Row mapRow(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        try {
            List<UUID> courseIds = COURSE_IDS.readValue(rs.getString("course_ids"));
            return new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("product_id", UUID.class),
                    rs.getObject("request_id", UUID.class), rs.getString("ref"), rs.getString("status"), rs.getString("provider"),
                    rs.getString("currency"), rs.getLong("amount_minor"), rs.getString("product_name"), rs.getInt("duration_months"), courseIds,
                    rs.getBytes("buyer_email_enc"), rs.getString("child_name"), rs.getString("locale"), rs.getString("access_token_hash"),
                    rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                    rs.getObject("paid_at", OffsetDateTime.class) == null ? null : rs.getObject("paid_at", OffsetDateTime.class).toInstant(),
                    rs.getObject("code_id", UUID.class), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                    rs.getString("transfer_bank_name"), rs.getString("transfer_bank_bin"), rs.getString("transfer_account_no"), rs.getString("transfer_account_name"), rs.getString("kind"), rs.getObject("student_id", UUID.class), rs.getString("gateway_owner"),
                    rs.getString("promo_code"), rs.getLong("discount_minor"), rs.getBoolean("cancelled_by_buyer"));
        } catch (JsonProcessingException e) {
            throw new java.sql.SQLException("course_ids hỏng", e);
        }
    }

    private static String normalizeEmail(String raw) {
        String email = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "Địa chỉ email không hợp lệ.");
        }
        return email;
    }

    private static String locale(String raw) {
        return UiLanguages.normalize(raw == null ? null : raw.toLowerCase(Locale.ROOT));
    }

    private static String newRef() {
        StringBuilder sb = new StringBuilder(REF_LENGTH);
        for (int i = 0; i < REF_LENGTH; i++) {
            sb.append(REF_ALPHABET.charAt(RANDOM.nextInt(REF_ALPHABET.length())));
        }
        return sb.toString();
    }

    /** ph***an@gmail.com: hai ký tự đầu và hai ký tự cuối của phần tên, giữ nguyên tên miền. */
    static String maskEmail(String email) {
        int at = email.indexOf('@');
        String name = at < 0 ? email : email.substring(0, at);
        String domain = at < 0 ? "" : email.substring(at);
        String masked = name.length() <= 4 ? name.charAt(0) + "***" : name.substring(0, 2) + "***" + name.substring(name.length() - 2);
        return masked + domain;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException promoNotApplicable() {
        return new ApiException(HttpStatus.BAD_REQUEST, "PROMO_NOT_APPLICABLE", "Mã giảm giá không áp dụng được cho đơn này.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Không tìm thấy đơn.");
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.CONFLICT, "SHOP_UNAVAILABLE", "Trung tâm hiện chưa nhận được đơn mua. Hãy thử lại sau hoặc liên hệ trung tâm.");
    }

    private static ApiException centerGone() {
        return new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm.");
    }
}
