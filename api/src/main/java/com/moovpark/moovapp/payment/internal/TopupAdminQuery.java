package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Danh sách đơn nạp cho Moov admin (A5, màn Đơn nạp): mọi trung tâm, lọc theo trạng thái và trung tâm, để tìm đơn cần
 * đối soát tay. Ba câu SELECT cố định mỗi trang (đếm, trang, tên trung tâm qua {@link CenterLookup#brands}).
 */
@Service
class TopupAdminQuery {

    static final Set<String> STATUSES = Set.of("PENDING", "PAID", "FAILED", "CANCELLED", "EXPIRED");

    /**
     * @param failureCode   mã lỗi cổng trả về, hoặc {@code AMOUNT} khi số tiền lệch
     * @param lastCheckedAt lần job đối soát nhận đơn để hỏi VNPAY gần nhất, null nếu job chưa hỏi. Đối soát tay không ghi
     *                      mốc này (nó chỉ có trong nhật ký {@code payment.reconcile}): mốc này điều khiển lịch hỏi lại của job
     */
    record TopupOrderRow(UUID id, UUID centerId, String centerSlug, String centerName, int credits, long amountVnd,
                         String currency, long amountMinor, String promoCode, long discountMinor, String status, String failureCode, Instant createdAt,
                         Instant expiresAt, Instant paidAt, Instant lastCheckedAt, String kind) {
    }

    private record Row(UUID id, UUID centerId, int credits, long amountVnd, String currency, long amountMinor, String promoCode, long discountMinor,
                       String status, String failureCode,
                       Instant createdAt, Instant expiresAt, Instant paidAt, Instant lastCheckedAt, String kind) {
    }

    /** Lọc theo loại đơn: {@code ALL} là mọi loại (kể cả {@code COURSE}: đơn cổng của đơn mua khoá, V96; đơn đã thu tiền mà chưa ra mã kẹt ở PENDING nên Moov admin phải lọc được). Mặc định {@code CENTER_CREDIT} (màn Đơn nạp credit của trung tâm). */
    static final Set<String> KINDS = Set.of("CENTER_CREDIT", "STUDENT_AI", "COURSE", "ALL");

    private final JdbcClient jdbc;
    private final CenterLookup centers;

    TopupAdminQuery(JdbcClient jdbc, CenterLookup centers) {
        this.jdbc = jdbc;
        this.centers = centers;
    }

    /**
     * @param status   null là mọi trạng thái
     * @param centerId null là mọi trung tâm
     * @param kind {@code CENTER_CREDIT} (mặc định khi null), {@code STUDENT_AI}, {@code COURSE} hoặc {@code ALL}
     * @throws ApiException 400 {@code INVALID_STATUS}, 400 {@code INVALID_KIND}
     */
    @Transactional(readOnly = true)
    public PageResponse<TopupOrderRow> list(String status, UUID centerId, String kind, Paging paging) {
        if (status != null && !STATUSES.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Trạng thái đơn không hợp lệ.");
        }
        if (kind != null && !KINDS.contains(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_KIND", "Loại đơn không hợp lệ.");
        }
        String effectiveKind = kind == null ? "CENTER_CREDIT" : kind;
        String where = " WHERE (CAST(:status AS varchar) IS NULL OR status = :status)"
                + " AND (CAST(:center AS uuid) IS NULL OR center_id = :center)"
                + " AND (:kind = 'ALL' OR kind = :kind)";
        long total = jdbc.sql("SELECT count(*) FROM topup_orders" + where)
                .param("status", status).param("center", centerId).param("kind", effectiveKind).query(Long.class).single();
        List<Row> rows = jdbc.sql("""
                        SELECT id, center_id, credits, amount_vnd, currency, amount_minor, status, failure_code, created_at, expires_at, paid_at,
                               last_checked_at, kind, promo_code, discount_minor
                          FROM topup_orders""" + where + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .param("status", status).param("center", centerId).param("kind", effectiveKind)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class),
                        rs.getInt("credits"), rs.getLong("amount_vnd"), rs.getString("currency"), rs.getLong("amount_minor"), rs.getString("promo_code"),
                        rs.getLong("discount_minor"), rs.getString("status"), rs.getString("failure_code"),
                        instant(rs.getObject("created_at", OffsetDateTime.class)),
                        instant(rs.getObject("expires_at", OffsetDateTime.class)),
                        instant(rs.getObject("paid_at", OffsetDateTime.class)),
                        instant(rs.getObject("last_checked_at", OffsetDateTime.class)), rs.getString("kind")))
                .list();
        Map<UUID, CenterLookup.Brand> brands = centers.brands(rows.stream().map(Row::centerId).collect(Collectors.toSet()));
        List<TopupOrderRow> items = rows.stream().map(row -> {
            CenterLookup.Brand brand = brands.get(row.centerId());
            return new TopupOrderRow(row.id(), row.centerId(), brand == null ? null : brand.slug(),
                    brand == null ? null : brand.name(), row.credits(), row.amountVnd(), row.currency(), row.amountMinor(), row.promoCode(),
                    row.discountMinor(), row.status(), row.failureCode(),
                    row.createdAt(), row.expiresAt(), row.paidAt(), row.lastCheckedAt(), row.kind());
        }).toList();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
