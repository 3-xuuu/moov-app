package com.moovpark.moovapp.invoice.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.invoice.InvoiceBuyer;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Phía người bán: xem, xuất, từ chối yêu cầu hoá đơn của đơn ĐÃ TRẢ. Mọi câu đọc đi qua {@link #OWNED}: Moov chỉ thấy dòng MOOV, trung tâm chỉ
 * thấy dòng CENTER của chính mình ({@code centerId} từ host).
 */
@Service
class InvoiceDesk {

    private static final Set<String> STATUSES = Set.of("REQUESTED", "ISSUED", "REJECTED");
    /** Số hoá đơn đi vào thư gửi từ địa chỉ của Moov: chỉ chữ, số, gạch. */
    private static final Pattern INVOICE_NO = Pattern.compile("^[A-Za-z0-9/-]{1,32}$");
    private static final int MAX_URL = 500;
    private static final int MAX_REASON = 200;

    private static final String COLUMNS = "id, center_id, order_kind, order_id, order_ref, description, currency, amount_minor, discount_minor, buyer_type,"
            + " country, locale, details_enc, details_version, status, paid_at, created_at, invoice_no, invoice_url, reject_reason, handled_at";
    /** Người bán MOOV thì :center bị bỏ qua; CENTER mà :center null thì không khớp dòng nào. */
    private static final String OWNED = " seller = :seller AND (:seller = 'MOOV' OR center_id = CAST(:center AS uuid)) AND paid_at IS NOT NULL";

    /** @param buyerNotified chỉ có ở phản hồi xuất và từ chối: false là đã ghi nhưng KHÔNG gửi thư cho người mua vì quá hạn mức; không lưu */
    record InvoiceView(UUID id, String orderKind, UUID orderId, String orderRef, String description, String currency, long amountMinor, long discountMinor,
                       String buyerType, String country, String status, Instant paidAt, Instant createdAt, String invoiceNo, String invoiceUrl,
                       String rejectReason, Instant handledAt, Boolean buyerNotified) {

        InvoiceView notified(boolean sent) {
            return new InvoiceView(id, orderKind, orderId, orderRef, description, currency, amountMinor, discountMinor, buyerType, country, status, paidAt,
                    createdAt, invoiceNo, invoiceUrl, rejectReason, handledAt, sent);
        }
    }

    /** @param detailsVersion bản thông tin người mua đang xem: gửi lại khi xuất hay từ chối */
    record InvoiceDetailView(InvoiceView request, InvoiceBuyer buyer, int detailsVersion) {
    }

    private record Row(InvoiceView view, UUID centerId, String locale, byte[] detailsEnc, int detailsVersion) {
    }

    private final JdbcClient jdbc;
    private final PiiCipher cipher;
    private final ObjectMapper json;
    private final EmailOutbox outbox;
    private final CenterLookup centers;
    private final AuditLog audit;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    InvoiceDesk(JdbcClient jdbc, PiiCipher cipher, ObjectMapper json, EmailOutbox outbox, CenterLookup centers, AuditLog audit, RateLimiter limiter,
                PlatformSettings settings) {
        this.limiter = limiter;
        this.settings = settings;
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.json = json;
        this.outbox = outbox;
        this.centers = centers;
        this.audit = audit;
    }

    /** @param status REQUESTED, ISSUED hay REJECTED; null là tất cả */
    @Transactional(readOnly = true)
    PageResponse<InvoiceView> list(String seller, UUID centerId, String status, Paging paging) {
        if (status != null && !STATUSES.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Trạng thái yêu cầu không hợp lệ.");
        }
        String where = " WHERE" + OWNED + " AND (CAST(:status AS varchar) IS NULL OR status = :status)";
        long total = jdbc.sql("SELECT count(*) FROM invoice_requests" + where)
                .param("seller", seller).param("center", centerId).param("status", status).query(Long.class).single();
        List<InvoiceView> items = jdbc.sql("SELECT " + COLUMNS + " FROM invoice_requests" + where + " ORDER BY paid_at DESC, id LIMIT :limit OFFSET :offset")
                .param("seller", seller).param("center", centerId).param("status", status)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query(InvoiceDesk::map).list().stream().map(Row::view).toList();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    @Transactional(readOnly = true)
    InvoiceDetailView get(String seller, UUID centerId, UUID id) {
        Row row = find(seller, centerId, id, "");
        return new InvoiceDetailView(row.view(), buyer(row), row.detailsVersion());
    }

    /**
     * Ghi số hoá đơn đã xuất ở phần mềm của người bán. Gọi lại trên yêu cầu đã xuất là sửa số gõ nhầm (người mua nhận thư mới); không đổi gì thì
     * không gửi thư.
     *
     * @throws ApiException 409 {@code INVOICE_CHANGED} người mua đã sửa thông tin sau khi người bán mở yêu cầu
     */
    @Transactional
    InvoiceView issue(String seller, UUID centerId, UUID staffId, UUID id, int detailsVersion, String invoiceNo, String invoiceUrl) {
        String number = invoiceNo == null ? "" : invoiceNo.strip();
        if (!INVOICE_NO.matcher(number).matches()) {
            throw invalid("invoiceNo");
        }
        String url = httpsUrl(invoiceUrl);
        Row row = findSeen(seller, centerId, id, detailsVersion);
        InvoiceView before = row.view();
        if ("ISSUED".equals(before.status()) && number.equals(before.invoiceNo()) && Objects.equals(url, before.invoiceUrl())) {
            return before;
        }
        jdbc.sql("""
                        UPDATE invoice_requests SET status = 'ISSUED', invoice_no = :no, invoice_url = :url, reject_reason = NULL, handled_by = :by,
                               handled_at = now(), updated_at = now()
                         WHERE id = :id""")
                .param("no", number).param("url", url).param("by", staffId).param("id", id).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, row.centerId(), "invoice.issue", "invoice_request", id.toString(), Map.of("invoiceNo", number));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("invoiceNo", number);
        // Ai cũng đăng ký được trung tâm và tự bấm "Đã nhận tiền": link do trung tâm gõ mà vào thư là đường lừa đảo qua địa chỉ của Moov.
        if (InvoiceRequests.SELLER_MOOV.equals(seller) && url != null) {
            params.put("invoiceUrl", url);
        }
        boolean notified = mailBuyer(seller, row, EmailOutbox.INVOICE_ISSUED_TEMPLATE, params);
        return find(seller, centerId, id, "").view().notified(notified);
    }

    /** @throws ApiException 409 {@code INVOICE_ALREADY_ISSUED}, {@code INVOICE_CHANGED} */
    @Transactional
    InvoiceView reject(String seller, UUID centerId, UUID staffId, UUID id, int detailsVersion, String reason) {
        String text = FreeTextPolicy.accept(reason, 1, MAX_REASON);
        if (text == null) {
            throw invalid("reason");
        }
        Row row = findSeen(seller, centerId, id, detailsVersion);
        InvoiceView before = row.view();
        if ("ISSUED".equals(before.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVOICE_ALREADY_ISSUED", "Hoá đơn đã được xuất.");
        }
        if ("REJECTED".equals(before.status()) && text.equals(before.rejectReason())) {
            return before;
        }
        jdbc.sql("""
                        UPDATE invoice_requests SET status = 'REJECTED', reject_reason = :reason, handled_by = :by, handled_at = now(), updated_at = now()
                         WHERE id = :id""")
                .param("reason", text).param("by", staffId).param("id", id).update();
        // Nhật ký chỉ có id: lý do là chữ tự do, có thể nhắc tới người mua.
        audit.record(AuditLog.ACTOR_STAFF, staffId, row.centerId(), "invoice.reject", "invoice_request", id.toString(), Map.of());
        boolean notified = mailBuyer(seller, row, EmailOutbox.INVOICE_REJECTED_TEMPLATE, new LinkedHashMap<>(Map.of("reason", text)));
        return find(seller, centerId, id, "").view().notified(notified);
    }

    @Transactional(readOnly = true)
    boolean centerEnabled(UUID centerId) {
        return jdbc.sql("SELECT enabled FROM invoice_center_settings WHERE center_id = :center").param("center", centerId)
                .query(Boolean.class).optional().orElse(true);
    }

    @Transactional
    boolean setCenterEnabled(UUID centerId, UUID staffId, boolean enabled) {
        jdbc.sql("""
                        INSERT INTO invoice_center_settings (center_id, enabled) VALUES (:center, :enabled)
                        ON CONFLICT (center_id) DO UPDATE SET enabled = excluded.enabled, updated_at = now()""")
                .param("center", centerId).param("enabled", enabled).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "invoice.settings", "center", centerId.toString(), Map.of("enabled", enabled));
        return enabled;
    }

    /**
     * Thư kết quả cho người mua. Không có tên, mã số thuế hay địa chỉ của họ; tên trung tâm chỉ có khi trung tâm là người bán.
     *
     * @return false khi quá hạn mức thư: không gửi, nhưng lần xuất hay từ chối vẫn được ghi (người mua thấy ở trang đơn)
     */
    private boolean mailBuyer(String seller, Row row, String template, Map<String, Object> params) {
        params.put("orderRef", row.view().orderRef());
        String to = buyer(row).email();
        if (InvoiceRequests.SELLER_CENTER.equals(seller)) {
            params.put("centerName", centers.findById(row.centerId()).map(CenterLookup.CenterRef::name).orElse(""));
            // Địa chỉ nhận là chữ người mua gõ, và ai cũng mở được trung tâm: không chặn thì đổi số hay lý do liên tục là dội thư vào hộp của người
            // khác bằng địa chỉ của Moov. Đếm theo người nhận, chung mọi đơn và mọi trung tâm.
            if (!limiter.tryAcquire(RateLimiter.key("invoice-mail", to), settings.getInt("invoice.mails_per_recipient_per_hour"), Duration.ofHours(1))) {
                return false;
            }
        }
        outbox.enqueue(to, template, row.locale(), EmailOutbox.branded(params, centers.hidesMoovBadge(row.centerId())));
        return true;
    }

    /** Khoá yêu cầu để xử lý, chỉ khi người bán đang nhìn đúng bản thông tin hiện hành. */
    private Row findSeen(String seller, UUID centerId, UUID id, int detailsVersion) {
        Row row = find(seller, centerId, id, " FOR UPDATE");
        if (row.detailsVersion() != detailsVersion) {
            throw new ApiException(HttpStatus.CONFLICT, "INVOICE_CHANGED", "Người mua vừa sửa thông tin hoá đơn. Hãy kiểm lại rồi thao tác.");
        }
        return row;
    }

    private Row find(String seller, UUID centerId, UUID id, String lock) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM invoice_requests WHERE id = :id AND" + OWNED + lock)
                .param("id", id).param("seller", seller).param("center", centerId).query(InvoiceDesk::map).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "Không tìm thấy yêu cầu xuất hoá đơn."));
    }

    private InvoiceBuyer buyer(Row row) {
        try {
            return json.readValue(cipher.decrypt(InvoiceRequests.DETAILS_CONTEXT, row.detailsEnc()), InvoiceBuyer.class);
        } catch (JsonProcessingException e) {
            // Không nối e vào: thông báo của Jackson mang nội dung vừa giải mã.
            throw new IllegalStateException("Thông tin hoá đơn hỏng: " + row.view().id());
        }
    }

    /** Trống là không có link. Chỉ https: link hiện cho người mua bấm. */
    private static String httpsUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String url = raw.strip();
        try {
            URI uri = new URI(url);
            if (url.length() <= MAX_URL && "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null) {
                return url;
            }
        } catch (URISyntaxException e) {
            // rơi xuống lỗi chung
        }
        throw invalid("invoiceUrl");
    }

    private static ApiException invalid(String field) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVOICE_DETAILS_INVALID", "Thông tin xuất hoá đơn chưa hợp lệ.", Map.of("field", field));
    }

    private static Row map(ResultSet rs, int i) throws SQLException {
        return new Row(new InvoiceView(rs.getObject("id", UUID.class), rs.getString("order_kind"), rs.getObject("order_id", UUID.class),
                rs.getString("order_ref"), rs.getString("description"), rs.getString("currency"), rs.getLong("amount_minor"), rs.getLong("discount_minor"),
                rs.getString("buyer_type"), rs.getString("country"), rs.getString("status"), instant(rs, "paid_at"), instant(rs, "created_at"),
                rs.getString("invoice_no"), rs.getString("invoice_url"), rs.getString("reject_reason"), instant(rs, "handled_at"), null),
                rs.getObject("center_id", UUID.class), rs.getString("locale"), rs.getBytes("details_enc"), rs.getInt("details_version"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
