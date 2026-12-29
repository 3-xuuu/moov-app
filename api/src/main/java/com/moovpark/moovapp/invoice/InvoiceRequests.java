package com.moovpark.moovapp.invoice;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.IsoCountries;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.staff.StaffMembers;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Yêu cầu xuất hoá đơn của người mua. {@code payment} và {@code shop} gọi vào đây; module này không gọi ngược, nên đơn hàng được truyền vào
 * ({@link InvoiceOrder}).
 *
 * <p>Người gọi {@link #save} phải đang giữ khoá dòng đơn (hay vừa chèn đơn trong cùng transaction): không thì tiền về đúng lúc người mua gửi sẽ
 * làm {@link #orderPaid} không thấy yêu cầu, và người bán không bao giờ thấy nó.</p>
 */
@Service
public class InvoiceRequests {

    /** Người xuất hoá đơn: Moov (nạp code, Kim cương) hay trung tâm (mua khoá). */
    public static final String SELLER_MOOV = "MOOV";
    public static final String SELLER_CENTER = "CENTER";

    /** Bảng đơn: {@code topup_orders} hay {@code course_orders}. TOPUP luôn do Moov bán, COURSE luôn do trung tâm bán. */
    public static final String ORDER_TOPUP = "TOPUP";
    public static final String ORDER_COURSE = "COURSE";

    /** AAD của {@code invoice_requests.details_enc}. */
    public static final String DETAILS_CONTEXT = "invoice_requests.details";

    static final String REQUESTED_TEMPLATE = "invoice-requested";

    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final Pattern VN_TAX_CODE = Pattern.compile("^(\\d{10}(-\\d{3})?|\\d{12})$");
    private static final Pattern TAX_CODE = Pattern.compile("^[A-Za-z0-9 ./-]{4,32}$");

    /**
     * Đơn hàng mà người mua xin hoá đơn.
     *
     * @param amountMinor số THỰC TRẢ (đã trừ mã giảm giá)
     * @param locale      ngôn ngữ thư khi người mua không gửi
     * @param paidAt      null nếu chưa trả
     * @param closed      đơn đã huỷ, thất bại, hay không bao giờ có hoá đơn (học thử)
     */
    public record InvoiceOrder(String seller, UUID centerId, String orderKind, UUID orderId, String orderRef, String description, String currency,
                               long amountMinor, long discountMinor, String locale, Instant paidAt, boolean closed) {

        public InvoiceOrderState state() {
            return new InvoiceOrderState(orderId, centerId, paidAt, closed);
        }
    }

    /** Phần của đơn đủ để nói người mua còn gửi được yêu cầu không. {@code centerId} chỉ cần khi người bán là trung tâm. */
    public record InvoiceOrderState(UUID orderId, UUID centerId, Instant paidAt, boolean closed) {
    }

    /**
     * Phần trả cho người mua ở các API đọc đơn: KHÔNG có thông tin đã điền.
     *
     * @param status     REQUESTED, ISSUED, REJECTED; null khi chưa xin
     * @param canRequest còn gửi (hay gửi lại) được không
     */
    public record InvoiceSummary(String status, String invoiceNo, String invoiceUrl, String rejectReason, boolean canRequest) {
    }

    /**
     * Web hỏi TRƯỚC khi có đơn: có hiện phần hoá đơn không.
     *
     * @param windowDays số ngày sau khi trả tiền còn xin được hoá đơn
     */
    public record InvoiceOptions(boolean available, int windowDays) {
    }

    private record Stored(UUID orderId, String status, String invoiceNo, String invoiceUrl, String rejectReason) {
    }

    private record Notice(String seller, UUID centerId, String orderRef) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final PiiCipher cipher;
    private final ObjectMapper json;
    private final EmailOutbox outbox;
    private final StaffMembers staff;
    private final CenterLookup centers;
    private final AppUrls urls;

    InvoiceRequests(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter, PiiCipher cipher, ObjectMapper json, EmailOutbox outbox,
                    StaffMembers staff, CenterLookup centers, AppUrls urls) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
        this.cipher = cipher;
        this.json = json;
        this.outbox = outbox;
        this.staff = staff;
        this.centers = centers;
        this.urls = urls;
    }

    /** Công tắc chung, và với đơn mua khoá là công tắc của trung tâm. */
    public boolean available(UUID centerId, String seller) {
        if (!settings.getBoolean("invoice.enabled")) {
            return false;
        }
        return !SELLER_CENTER.equals(seller)
                || jdbc.sql("SELECT enabled FROM invoice_center_settings WHERE center_id = :center").param("center", centerId)
                .query(Boolean.class).optional().orElse(true);
    }

    public InvoiceOptions options(UUID centerId, String seller) {
        return new InvoiceOptions(available(centerId, seller), settings.getInt("invoice.request_window_days"));
    }

    /**
     * Kiểm TRƯỚC khi tạo đơn kèm yêu cầu: mã số thuế sai thì không có đơn nào và không giữ lượt mã giảm giá.
     *
     * @return thông tin đã chuẩn hoá
     * @throws ApiException 409 {@code INVOICE_NOT_AVAILABLE}; 400 {@code INVOICE_DETAILS_INVALID}, {@code INVOICE_TAX_CODE_INVALID}
     */
    public InvoiceDetails check(UUID centerId, String seller, InvoiceDetails details) {
        if (!available(centerId, seller)) {
            throw notAvailable();
        }
        return normalize(details);
    }

    /** Hạn mức gửi lại theo đơn, đếm sau khi đã biết đơn là của người gửi. Chạy ngoài transaction: lượt sai cũng bị đếm. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void checkSaveLimit(UUID orderId) {
        limiter.check("invoice-save:" + orderId, settings.getInt("invoice.saves_per_hour"), Duration.ofHours(1));
    }

    /**
     * Ghi hay ghi đè yêu cầu của một đơn, cả lúc tạo đơn lẫn sau khi trả tiền. Đang bị từ chối thì quay về chờ xuất.
     *
     * @throws ApiException 409 {@code INVOICE_NOT_AVAILABLE}, {@code INVOICE_ALREADY_ISSUED}, {@code INVOICE_WINDOW_CLOSED}; 400 như {@link #check}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void save(InvoiceOrder order, InvoiceDetails input) {
        if (order.closed()) {
            throw notAvailable();
        }
        InvoiceDetails details = check(order.centerId(), order.seller(), input);
        record Previous(String status, boolean paid) {
        }
        Optional<Previous> previous = jdbc.sql("SELECT status, paid_at IS NOT NULL AS paid FROM invoice_requests WHERE order_kind = :kind AND order_id = :order FOR UPDATE")
                .param("kind", order.orderKind()).param("order", order.orderId())
                .query((rs, i) -> new Previous(rs.getString("status"), rs.getBoolean("paid"))).optional();
        if (previous.isPresent() && "ISSUED".equals(previous.get().status())) {
            throw alreadyIssued();
        }
        if (windowClosed(order.paidAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVOICE_WINDOW_CLOSED", "Đã quá hạn xin hoá đơn cho đơn này.");
        }
        byte[] encrypted = cipher.encrypt(DETAILS_CONTEXT, toJson(new InvoiceBuyer(details.name(), details.taxCode(), details.address(), details.email(), details.note())));
        int saved = jdbc.sql("""
                        INSERT INTO invoice_requests (seller, center_id, order_kind, order_id, order_ref, description, currency, amount_minor, discount_minor,
                                                      buyer_type, country, locale, details_enc, paid_at)
                        VALUES (:seller, :center, :kind, :order, :ref, :description, :currency, :amount, :discount,
                                :buyerType, :country, COALESCE(CAST(:locale AS varchar), :orderLocale), :details, CAST(:paidAt AS timestamptz))
                        ON CONFLICT (order_kind, order_id) DO UPDATE
                           SET buyer_type = excluded.buyer_type, country = excluded.country,
                               locale = COALESCE(CAST(:locale AS varchar), invoice_requests.locale), details_enc = excluded.details_enc,
                               status = 'REQUESTED', reject_reason = NULL, handled_by = NULL, handled_at = NULL, updated_at = now(),
                               details_version = invoice_requests.details_version + 1
                         WHERE invoice_requests.status <> 'ISSUED'""")
                .param("seller", order.seller()).param("center", order.centerId()).param("kind", order.orderKind()).param("order", order.orderId())
                .param("ref", order.orderRef()).param("description", order.description()).param("currency", order.currency())
                .param("amount", order.amountMinor()).param("discount", order.discountMinor()).param("buyerType", details.buyerType())
                .param("country", details.country()).param("locale", details.locale()).param("orderLocale", UiLanguages.normalize(order.locale()))
                .param("details", encrypted)
                .param("paidAt", order.paidAt() == null ? null : OffsetDateTime.ofInstant(order.paidAt(), ZoneOffset.UTC))
                .update();
        if (saved == 0) {
            throw alreadyIssued();
        }
        // Người bán được báo khi có việc MỚI cho họ: yêu cầu đầu tiên của đơn đã trả, hay gửi lại sau khi bị từ chối. Sửa yêu cầu đang chờ thì không.
        if (order.paidAt() != null && (previous.isEmpty() || !previous.get().paid() || "REJECTED".equals(previous.get().status()))) {
            notifySeller(new Notice(order.seller(), order.centerId(), order.orderRef()));
        }
    }

    /**
     * Người mua rút yêu cầu của một đơn CHƯA trả; không có thì thôi. Không bao giờ xoá yêu cầu của đơn đã trả hay hoá đơn đã xuất. Người gọi phải đang
     * giữ khoá dòng đơn như ở {@link #save}, không thì tiền về cùng lúc làm người bán thấy một yêu cầu vừa bị rút.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void withdraw(String orderKind, UUID orderId) {
        jdbc.sql("DELETE FROM invoice_requests WHERE order_kind = :kind AND order_id = :order AND paid_at IS NULL AND status <> 'ISSUED'")
                .param("kind", orderKind).param("order", orderId).update();
    }

    /**
     * Tiền đã về: người bán bắt đầu thấy yêu cầu. Không ném lỗi nghiệp vụ (chốt tiền không được hỏng vì hoá đơn), gọi lặp không gửi thư hai lần,
     * đơn không xin hoá đơn thì không làm gì.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void orderPaid(String orderKind, UUID orderId) {
        jdbc.sql("""
                        UPDATE invoice_requests SET paid_at = now(), updated_at = now()
                         WHERE order_kind = :kind AND order_id = :order AND paid_at IS NULL
                        RETURNING seller, center_id, order_ref""")
                .param("kind", orderKind).param("order", orderId)
                .query((rs, i) -> new Notice(rs.getString("seller"), rs.getObject("center_id", UUID.class), rs.getString("order_ref")))
                .optional().ifPresent(this::notifySeller);
    }

    /** Trạng thái hoá đơn của cả một trang đơn cùng loại (một câu SELECT cho yêu cầu); mọi đơn truyền vào đều có trong kết quả. */
    @Transactional(readOnly = true)
    public Map<UUID, InvoiceSummary> summary(String seller, String orderKind, Collection<InvoiceOrderState> orders) {
        if (orders.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Stored> stored = jdbc.sql("""
                        SELECT order_id, status, invoice_no, invoice_url, reject_reason FROM invoice_requests
                         WHERE order_kind = :kind AND order_id IN (:orders)""")
                .param("kind", orderKind).param("orders", orders.stream().map(InvoiceOrderState::orderId).toList())
                .query((rs, i) -> new Stored(rs.getObject("order_id", UUID.class), rs.getString("status"), rs.getString("invoice_no"),
                        rs.getString("invoice_url"), rs.getString("reject_reason")))
                .list().stream().collect(Collectors.toMap(Stored::orderId, Function.identity()));
        Map<UUID, Boolean> open = new HashMap<>();
        Map<UUID, InvoiceSummary> result = new HashMap<>();
        for (InvoiceOrderState order : orders) {
            Stored row = stored.get(order.orderId());
            boolean canRequest = !order.closed() && !windowClosed(order.paidAt()) && (row == null || !"ISSUED".equals(row.status()))
                    && open.computeIfAbsent(order.centerId(), center -> available(center, seller));
            result.put(order.orderId(), row == null ? new InvoiceSummary(null, null, null, null, canRequest)
                    : new InvoiceSummary(row.status(), row.invoiceNo(), row.invoiceUrl(), row.rejectReason(), canRequest));
        }
        return result;
    }

    /** Thư báo người bán: chỉ mã đơn và link tới màn quản trị, không có gì của người mua. */
    private void notifySeller(Notice notice) {
        if (SELLER_MOOV.equals(notice.seller())) {
            String to = settings.get("invoice.moov_notify_email").asText().trim();
            if (!to.isEmpty()) {
                outbox.enqueue(to, REQUESTED_TEMPLATE, UiLanguages.VI,
                        Map.of("orderRef", notice.orderRef(), "adminUrl", urls.platform("/moov-admin/invoices")));
            }
            return;
        }
        StaffMembers.OwnerContact owner = staff.ownerContacts(List.of(notice.centerId())).get(notice.centerId());
        CenterLookup.CenterRef center = centers.findById(notice.centerId()).orElse(null);
        if (owner != null && center != null) {
            outbox.enqueue(owner.email(), REQUESTED_TEMPLATE, UiLanguages.normalize(owner.locale()),
                    Map.of("orderRef", notice.orderRef(), "adminUrl", urls.center(center.slug(), "/admin/shop/invoices")));
        }
    }

    private boolean windowClosed(Instant paidAt) {
        return paidAt != null && Instant.now().isAfter(paidAt.plus(Duration.ofDays(settings.getInt("invoice.request_window_days"))));
    }

    private static InvoiceDetails normalize(InvoiceDetails in) {
        boolean company = "COMPANY".equals(in.buyerType());
        if (!company && !"PERSONAL".equals(in.buyerType())) {
            throw invalid("buyerType");
        }
        String country = in.country() == null ? null : in.country().trim().toUpperCase(Locale.ROOT);
        if (!IsoCountries.valid(country)) {
            throw invalid("country");
        }
        String name = text(in.name(), "name", 200, true);
        String taxCode = text(in.taxCode(), "taxCode", 32, company);
        if (taxCode != null && !("VN".equals(country) ? VN_TAX_CODE : TAX_CODE).matcher(taxCode).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVOICE_TAX_CODE_INVALID", "Mã số thuế chưa đúng.", Map.of("field", "taxCode"));
        }
        String address = text(in.address(), "address", 300, company);
        String email = text(in.email(), "email", 254, true).toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) {
            throw invalid("email");
        }
        String note = text(in.note(), "note", 500, false);
        String locale = in.locale() == null || in.locale().isBlank() ? null : UiLanguages.normalize(in.locale());
        return new InvoiceDetails(in.buyerType(), country, locale, name, taxCode, address, email, note);
    }

    private static String text(String value, String field, int max, boolean required) {
        String text = value == null ? "" : value.strip();
        if (text.length() > max || (required && text.isEmpty())) {
            throw invalid(field);
        }
        return text.isEmpty() ? null : text;
    }

    private String toJson(InvoiceBuyer buyer) {
        try {
            return json.writeValueAsString(buyer);
        } catch (JsonProcessingException e) {
            // Không nối e vào: thông báo của Jackson có thể mang giá trị.
            throw new IllegalStateException("Không ghi được thông tin hoá đơn");
        }
    }

    private static ApiException invalid(String field) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVOICE_DETAILS_INVALID", "Thông tin xuất hoá đơn chưa hợp lệ.", Map.of("field", field));
    }

    private static ApiException notAvailable() {
        return new ApiException(HttpStatus.CONFLICT, "INVOICE_NOT_AVAILABLE", "Đơn này không nhận yêu cầu xuất hoá đơn.");
    }

    private static ApiException alreadyIssued() {
        return new ApiException(HttpStatus.CONFLICT, "INVOICE_ALREADY_ISSUED", "Hoá đơn đã được xuất.");
    }
}
