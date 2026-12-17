package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/** Doanh thu cửa hàng theo thời điểm đơn được xác nhận thanh toán, tính theo tháng ở Việt Nam. */
@Service
class ShopRevenue {

    private static final ZoneId SHOP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    record ProductRevenue(UUID productId, String productName, String currency, long orderCount, long amountMinor) {
    }

    record MonthRevenue(String month, String currentMonth, List<ProductRevenue> products) {
    }

    private final JdbcClient jdbc;

    ShopRevenue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    MonthRevenue report(UUID centerId, String requestedMonth) {
        YearMonth current = YearMonth.now(SHOP_ZONE);
        YearMonth month = requestedMonth == null ? current : parseMonth(requestedMonth, current);
        List<ProductRevenue> products = jdbc.sql("""
                        SELECT o.product_id, p.name, o.currency, COUNT(*) AS order_count, SUM(o.amount_minor) AS amount_minor
                        FROM course_orders o
                        JOIN course_products p ON p.id = o.product_id AND p.center_id = o.center_id
                        WHERE o.center_id = :center AND o.status = 'PAID' AND o.amount_minor > 0
                          AND o.paid_at >= :start AND o.paid_at < :end
                        GROUP BY o.product_id, p.name, o.currency
                        ORDER BY o.currency, amount_minor DESC, p.name, o.product_id
                        """)
                .param("center", centerId)
                .param("start", month.atDay(1).atStartOfDay(SHOP_ZONE).toOffsetDateTime())
                .param("end", month.plusMonths(1).atDay(1).atStartOfDay(SHOP_ZONE).toOffsetDateTime())
                .query((rs, row) -> new ProductRevenue(rs.getObject("product_id", UUID.class), rs.getString("name"),
                        rs.getString("currency"), rs.getLong("order_count"), rs.getLong("amount_minor")))
                .list();
        return new MonthRevenue(month.toString(), current.toString(), products);
    }

    private static YearMonth parseMonth(String raw, YearMonth current) {
        try {
            YearMonth month = YearMonth.parse(raw);
            if (month.getYear() >= 1 && !month.isAfter(current)) {
                return month;
            }
        } catch (DateTimeParseException ignored) {
            // Lỗi nhập tháng dùng chung thông báo bên dưới.
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Chọn tháng hợp lệ, không sau tháng hiện tại (YYYY-MM).");
    }
}
