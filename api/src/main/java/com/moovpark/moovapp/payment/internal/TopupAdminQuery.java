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
                         String status, String failureCode, Instant createdAt, Instant expiresAt, Instant paidAt,
                         Instant lastCheckedAt) {
    }

    private record Row(UUID id, UUID centerId, int credits, long amountVnd, String status, String failureCode,
                       Instant createdAt, Instant expiresAt, Instant paidAt, Instant lastCheckedAt) {
    }

    private final JdbcClient jdbc;
    private final CenterLookup centers;

    TopupAdminQuery(JdbcClient jdbc, CenterLookup centers) {
        this.jdbc = jdbc;
        this.centers = centers;
    }

    /**
     * @param status   null là mọi trạng thái
     * @param centerId null là mọi trung tâm
     * @throws ApiException 400 {@code INVALID_STATUS}
     */
    @Transactional(readOnly = true)
    public PageResponse<TopupOrderRow> list(String status, UUID centerId, Paging paging) {
        if (status != null && !STATUSES.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Trạng thái đơn không hợp lệ.");
        }
        String where = " WHERE (CAST(:status AS varchar) IS NULL OR status = :status)"
                + " AND (CAST(:center AS uuid) IS NULL OR center_id = :center)";
        long total = jdbc.sql("SELECT count(*) FROM topup_orders" + where)
                .param("status", status).param("center", centerId).query(Long.class).single();
        List<Row> rows = jdbc.sql("""
                        SELECT id, center_id, credits, amount_vnd, status, failure_code, created_at, expires_at, paid_at,
                               last_checked_at
                          FROM topup_orders""" + where + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .param("status", status).param("center", centerId)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class),
                        rs.getInt("credits"), rs.getLong("amount_vnd"), rs.getString("status"), rs.getString("failure_code"),
                        instant(rs.getObject("created_at", OffsetDateTime.class)),
                        instant(rs.getObject("expires_at", OffsetDateTime.class)),
                        instant(rs.getObject("paid_at", OffsetDateTime.class)),
                        instant(rs.getObject("last_checked_at", OffsetDateTime.class))))
                .list();
        Map<UUID, CenterLookup.Brand> brands = centers.brands(rows.stream().map(Row::centerId).collect(Collectors.toSet()));
        List<TopupOrderRow> items = rows.stream().map(row -> {
            CenterLookup.Brand brand = brands.get(row.centerId());
            return new TopupOrderRow(row.id(), row.centerId(), brand == null ? null : brand.slug(),
                    brand == null ? null : brand.name(), row.credits(), row.amountVnd(), row.status(), row.failureCode(),
                    row.createdAt(), row.expiresAt(), row.paidAt(), row.lastCheckedAt());
        }).toList();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
