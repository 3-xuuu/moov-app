package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Moov admin xem danh sách trung tâm và đổi trạng thái. */
@Service
class CenterAdminService {

    record Summary(UUID id, String slug, String name, String status, Instant createdAt, int creditBalance) {
    }

    private record Row(UUID id, String slug, String name, String status, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final CreditQuery credits;
    private final AuditLog audit;

    CenterAdminService(JdbcClient jdbc, CreditQuery credits, AuditLog audit) {
        this.jdbc = jdbc;
        this.credits = credits;
        this.audit = audit;
    }

    /** Trung tâm MOOV không nằm trong danh sách: nó là kho giáo trình của Moov, không phải khách hàng. */
    @Transactional(readOnly = true)
    PageResponse<Summary> search(String query, String status, Paging paging) {
        boolean hasQuery = query != null && !query.isBlank();
        String pattern = hasQuery ? "%" + escapeLike(query.trim().toLowerCase(Locale.ROOT)) + "%" : null;
        boolean hasStatus = status != null && !status.isBlank();
        // Lọc bằng cờ boolean thay vì ghép chuỗi: giá trị người dùng luôn đi qua tham số bind.
        String where = """
                 WHERE kind = 'CENTER'
                   AND (CAST(:hasStatus AS boolean) = false OR status = :status)
                   AND (CAST(:hasQuery AS boolean) = false OR lower(name) LIKE :pattern ESCAPE '\\' OR slug LIKE :pattern ESCAPE '\\')""";

        long total = jdbc.sql("SELECT count(*) FROM centers " + where)
                .param("hasStatus", hasStatus).param("status", status)
                .param("hasQuery", hasQuery).param("pattern", pattern)
                .query(Long.class).single();
        List<Row> rows = jdbc.sql("SELECT id, slug, name, status, created_at FROM centers " + where
                        + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .param("hasStatus", hasStatus).param("status", status)
                .param("hasQuery", hasQuery).param("pattern", pattern)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();

        // Số dư lấy một lần cho cả trang (không phải mỗi trung tâm một câu).
        Map<UUID, Integer> balances = credits.balances(rows.stream().map(Row::id).toList());
        List<Summary> items = rows.stream()
                .map(r -> new Summary(r.id(), r.slug(), r.name(), r.status(), r.createdAt(), balances.getOrDefault(r.id(), 0)))
                .toList();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /** Một trung tâm (không gồm trung tâm MOOV), kèm số dư. */
    @Transactional(readOnly = true)
    Summary get(UUID centerId) {
        Row row = jdbc.sql("SELECT id, slug, name, status, created_at FROM centers WHERE id = :id AND kind = 'CENTER'")
                .param("id", centerId)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        int balance = credits.balances(List.of(centerId)).getOrDefault(centerId, 0);
        return new Summary(row.id(), row.slug(), row.name(), row.status(), row.createdAt(), balance);
    }

    /** Đổi trạng thái. Cùng trạng thái hiện tại thì không làm gì và không ghi nhật ký. @return trạng thái sau khi đổi */
    @Transactional
    String changeStatus(UUID centerId, String newStatus, String reason, UUID actorStaffId) {
        // Khoá dòng tới hết transaction: hai Moov admin đổi cùng lúc thì nhật ký ghi đúng "từ" của từng lần.
        String current = jdbc.sql("SELECT status FROM centers WHERE id = :id AND kind = 'CENTER' FOR UPDATE")
                .param("id", centerId).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        if (current.equals(newStatus)) {
            return current;
        }
        jdbc.sql("UPDATE centers SET status = :status, updated_at = now() WHERE id = :id")
                .param("status", newStatus).param("id", centerId).update();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", current);
        payload.put("to", newStatus);
        payload.put("reason", reason);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "center.status_change", "center", centerId.toString(), payload);
        return newStatus;
    }

    /**
     * Cờ "trung tâm bán lẻ của Moov": mã tạo từ đơn mua khoá không trừ credit (V95, plan Nhóm 11 mục 3.3). Chỉ Moov admin đặt,
     * ghi nhật ký có lý do. Cùng giá trị thì không làm gì và không ghi nhật ký.
     *
     * @return giá trị sau khi đặt
     */
    @Transactional
    boolean setShopCreditExempt(UUID centerId, boolean exempt, String reason, UUID actorStaffId) {
        boolean current = jdbc.sql("SELECT shop_credit_exempt FROM centers WHERE id = :id AND kind = 'CENTER' FOR UPDATE")
                .param("id", centerId).query(Boolean.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        if (current == exempt) {
            return current;
        }
        jdbc.sql("UPDATE centers SET shop_credit_exempt = :exempt, updated_at = now() WHERE id = :id")
                .param("exempt", exempt).param("id", centerId).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("exempt", exempt);
        payload.put("reason", reason);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "center.shop_credit_exempt", "center", centerId.toString(), payload);
        return exempt;
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
