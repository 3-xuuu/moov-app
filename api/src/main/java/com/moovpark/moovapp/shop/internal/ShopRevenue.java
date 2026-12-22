package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Doanh thu cửa hàng theo thời điểm đơn được xác nhận thanh toán, ngày theo giờ Việt Nam. Chỉ đơn trả tiền qua Cửa hàng (không mã phát tay,
 * không tiền nạp credit). VND và USD không bao giờ cộng vào nhau. Mọi câu truy vấn đi theo index một phần {@code ix_course_orders_revenue}.
 */
@Service
class ShopRevenue {

    private static final ZoneId SHOP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    /** Trần số cột để response và biểu đồ còn đọc được; quá thì người xem đổi sang nhóm lớn hơn. */
    private static final int MAX_DAYS = 366;
    private static final int MAX_MONTHS = 120;
    private static final LocalDate EARLIEST = LocalDate.of(2000, 1, 1);
    private static final String PAID = " FROM course_orders o WHERE o.center_id = :center AND o.status = 'PAID' AND o.amount_minor > 0";
    private static final String IN_RANGE = PAID + " AND o.paid_at >= :start AND o.paid_at < :end";

    enum Group {
        DAY, MONTH, YEAR;

        LocalDate bucketOf(LocalDate date) {
            return switch (this) {
                case DAY -> date;
                case MONTH -> date.withDayOfMonth(1);
                case YEAR -> date.withDayOfYear(1);
            };
        }

        LocalDate next(LocalDate bucket) {
            return switch (this) {
                case DAY -> bucket.plusDays(1);
                case MONTH -> bucket.plusMonths(1);
                case YEAR -> bucket.plusYears(1);
            };
        }
    }

    record ShopRevenueTotal(String currency, long orderCount, long amountMinor) {
    }

    record ShopRevenueCards(List<ShopRevenueTotal> today, List<ShopRevenueTotal> month, List<ShopRevenueTotal> year, List<ShopRevenueTotal> all) {
    }

    /** @param start ngày đầu của cột (ngày, mùng 1 tháng hay mùng 1 tháng 1) */
    record ShopRevenueBucket(LocalDate start, List<ShopRevenueTotal> totals) {
    }

    record ShopRevenueProduct(UUID productId, String productName, String currency, long orderCount, long amountMinor) {
    }

    record ShopRevenueMethod(String provider, String currency, long orderCount, long amountMinor) {
    }

    /** @param previousFrom kỳ liền trước để so sánh; null khi xem tất cả */
    record ShopRevenueSummary(LocalDate today, LocalDate from, LocalDate to, Group group, ShopRevenueCards cards, List<ShopRevenueTotal> totals,
                              LocalDate previousFrom, LocalDate previousTo, List<ShopRevenueTotal> previousTotals, List<ShopRevenueBucket> series,
                              List<ShopRevenueProduct> products, List<ShopRevenueMethod> methods) {
    }

    private final JdbcClient jdbc;

    ShopRevenue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param from ngày đầu; null là tất cả (từ đơn trả tiền đầu tiên)
     * @param to ngày cuối, tính cả ngày đó; null là hôm nay
     * @param group null thì tự chọn theo độ dài khoảng
     * @param compare kiểu kỳ màn đang xem (xem {@link #previous}); null thì suy từ khoảng ngày
     */
    // REPEATABLE_READ: đơn được trả giữa hai câu truy vấn không được làm tổng lệch với bảng bên dưới.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ShopRevenueSummary summary(UUID centerId, LocalDate from, LocalDate to, Group group, Compare compare) {
        LocalDate today = LocalDate.now(SHOP_ZONE);
        LocalDate last = to == null ? today : to;
        if (last.isAfter(today) || last.isBefore(EARLIEST) || (from != null && (from.isBefore(EARLIEST) || from.isAfter(last)))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REVENUE_RANGE_INVALID", "Chọn khoảng ngày từ năm 2000, không sau hôm nay.");
        }
        LocalDate first = from != null ? from : firstPaidDay(centerId, last);
        Group by = group != null ? group : auto(first, last);
        if ((by == Group.DAY && ChronoUnit.DAYS.between(first, last) >= MAX_DAYS)
                || (by == Group.MONTH && ChronoUnit.MONTHS.between(first.withDayOfMonth(1), last.withDayOfMonth(1)) >= MAX_MONTHS)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REVENUE_RANGE_TOO_LONG", "Khoảng quá dài để xem theo ngày hay tháng. Chọn nhóm lớn hơn.");
        }
        LocalDate previousFrom = null;
        LocalDate previousTo = null;
        List<ShopRevenueTotal> previousTotals = List.of();
        if (from != null) {
            LocalDate[] previous = previous(from, last, compare);
            previousFrom = previous[0];
            previousTo = previous[1];
            previousTotals = totals(centerId, previousFrom, previousTo);
        }
        return new ShopRevenueSummary(today, first, last, by, cards(centerId, today), totals(centerId, first, last),
                previousFrom, previousTo, previousTotals, series(centerId, first, last, by), products(centerId, first, last), methods(centerId, first, last));
    }

    private static Group auto(LocalDate from, LocalDate to) {
        long days = ChronoUnit.DAYS.between(from, to);
        return days < 62 ? Group.DAY : days < 3 * 366 ? Group.MONTH : Group.YEAR;
    }

    /** DAYS: "n ngày gần nhất". YEAR: "năm nay" (trong tháng 1, khoảng này trùng khít "tháng này" nên phải nói rõ). */
    enum Compare {
        DAYS, YEAR
    }

    /**
     * Kỳ liền trước để so sánh. {@code DAYS} là số ngày bằng nhau ngay trước đó, {@code YEAR} là cùng kỳ năm trước. Không nói rõ thì: từ mùng 1 trong cùng tháng là cùng những ngày của
     * tháng trước (đủ tháng thì cả tháng trước); từ 1/1 trong cùng năm là cùng kỳ năm trước; còn lại như {@code DAYS}.
     */
    static LocalDate[] previous(LocalDate from, LocalDate to, Compare compare) {
        if (compare == null && from.getDayOfMonth() == 1 && from.getYear() == to.getYear() && from.getMonth() == to.getMonth()) {
            LocalDate end = to.getDayOfMonth() == to.lengthOfMonth() ? from.minusDays(1) : to.minusMonths(1);
            return new LocalDate[]{from.minusMonths(1), end};
        }
        if (compare == Compare.YEAR || (compare == null && from.getDayOfYear() == 1 && from.getYear() == to.getYear())) {
            return new LocalDate[]{from.minusYears(1), to.minusYears(1)};
        }
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        return new LocalDate[]{from.minusDays(days), from.minusDays(1)};
    }

    private LocalDate firstPaidDay(UUID centerId, LocalDate fallback) {
        return jdbc.sql("SELECT MIN(o.paid_at)" + PAID)
                .param("center", centerId)
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class))
                .list().stream().filter(java.util.Objects::nonNull).findFirst()
                .map(at -> at.atZoneSameInstant(SHOP_ZONE).toLocalDate())
                .filter(day -> !day.isAfter(fallback))
                .orElse(fallback);
    }

    private ShopRevenueCards cards(UUID centerId, LocalDate today) {
        Map<String, long[]> sums = new TreeMap<>();
        jdbc.sql("""
                        SELECT o.currency,
                               COUNT(*) FILTER (WHERE o.paid_at >= :day), COALESCE(SUM(o.amount_minor) FILTER (WHERE o.paid_at >= :day), 0),
                               COUNT(*) FILTER (WHERE o.paid_at >= :month), COALESCE(SUM(o.amount_minor) FILTER (WHERE o.paid_at >= :month), 0),
                               COUNT(*) FILTER (WHERE o.paid_at >= :year), COALESCE(SUM(o.amount_minor) FILTER (WHERE o.paid_at >= :year), 0),
                               COUNT(*), SUM(o.amount_minor)
                        """ + PAID + " GROUP BY o.currency")
                .param("center", centerId)
                .param("day", startOf(today))
                .param("month", startOf(today.withDayOfMonth(1)))
                .param("year", startOf(today.withDayOfYear(1)))
                .query(rs -> {
                    long[] row = new long[8];
                    for (int i = 0; i < row.length; i++) {
                        row[i] = rs.getLong(i + 2);
                    }
                    sums.put(rs.getString(1), row);
                });
        List<List<ShopRevenueTotal>> cards = new ArrayList<>();
        for (int card = 0; card < 4; card++) {
            int at = card * 2;
            cards.add(sums.entrySet().stream().filter(e -> e.getValue()[at] > 0)
                    .map(e -> new ShopRevenueTotal(e.getKey(), e.getValue()[at], e.getValue()[at + 1])).toList());
        }
        return new ShopRevenueCards(cards.get(0), cards.get(1), cards.get(2), cards.get(3));
    }

    private List<ShopRevenueTotal> totals(UUID centerId, LocalDate from, LocalDate to) {
        return ranged("SELECT o.currency, COUNT(*) AS order_count, SUM(o.amount_minor) AS amount_minor" + IN_RANGE
                + " GROUP BY o.currency ORDER BY o.currency", centerId, from, to)
                .query((rs, row) -> new ShopRevenueTotal(rs.getString("currency"), rs.getLong("order_count"), rs.getLong("amount_minor")))
                .list();
    }

    private List<ShopRevenueBucket> series(UUID centerId, LocalDate from, LocalDate to, Group group) {
        // Đơn vị cắt lấy từ enum, không phải chuỗi của client.
        String unit = group.name().toLowerCase(java.util.Locale.ROOT);
        Map<LocalDate, List<ShopRevenueTotal>> buckets = new TreeMap<>();
        for (LocalDate at = group.bucketOf(from); !at.isAfter(to); at = group.next(at)) {
            buckets.put(at, new ArrayList<>());
        }
        ranged("SELECT date_trunc('" + unit + "', o.paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket, o.currency, COUNT(*) AS order_count,"
                + " SUM(o.amount_minor) AS amount_minor" + IN_RANGE + " GROUP BY 1, 2 ORDER BY 1, 2", centerId, from, to)
                .query(rs -> {
                    buckets.get(rs.getObject("bucket", LocalDate.class))
                            .add(new ShopRevenueTotal(rs.getString("currency"), rs.getLong("order_count"), rs.getLong("amount_minor")));
                });
        return buckets.entrySet().stream().map(e -> new ShopRevenueBucket(e.getKey(), e.getValue())).toList();
    }

    private List<ShopRevenueProduct> products(UUID centerId, LocalDate from, LocalDate to) {
        return ranged("""
                SELECT o.product_id, p.name, o.currency, COUNT(*) AS order_count, SUM(o.amount_minor) AS amount_minor
                FROM course_orders o
                JOIN course_products p ON p.id = o.product_id AND p.center_id = o.center_id
                WHERE o.center_id = :center AND o.status = 'PAID' AND o.amount_minor > 0 AND o.paid_at >= :start AND o.paid_at < :end
                GROUP BY o.product_id, p.name, o.currency
                ORDER BY o.currency, amount_minor DESC, p.name, o.product_id
                """, centerId, from, to)
                .query((rs, row) -> new ShopRevenueProduct(rs.getObject("product_id", UUID.class), rs.getString("name"),
                        rs.getString("currency"), rs.getLong("order_count"), rs.getLong("amount_minor")))
                .list();
    }

    private List<ShopRevenueMethod> methods(UUID centerId, LocalDate from, LocalDate to) {
        return ranged("SELECT o.provider, o.currency, COUNT(*) AS order_count, SUM(o.amount_minor) AS amount_minor" + IN_RANGE
                + " GROUP BY o.provider, o.currency ORDER BY o.currency, amount_minor DESC, o.provider", centerId, from, to)
                .query((rs, row) -> new ShopRevenueMethod(rs.getString("provider"), rs.getString("currency"), rs.getLong("order_count"),
                        rs.getLong("amount_minor")))
                .list();
    }

    private JdbcClient.StatementSpec ranged(String sql, UUID centerId, LocalDate from, LocalDate to) {
        return jdbc.sql(sql).param("center", centerId).param("start", startOf(from)).param("end", startOf(to.plusDays(1)));
    }

    private static OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay(SHOP_ZONE).toOffsetDateTime();
    }
}
