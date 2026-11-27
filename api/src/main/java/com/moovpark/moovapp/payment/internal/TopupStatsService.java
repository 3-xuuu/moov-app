package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.payment.TopupStats;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Hai câu SELECT cố định cho tổng quan Moov admin (index {@code ix_topup_orders_paid}, V29). */
@Service
class TopupStatsService implements TopupStats {

    private final JdbcClient jdbc;

    TopupStatsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public TopupSummary summary(ZoneId zone, int count) {
        YearMonth current = YearMonth.now(zone);
        YearMonth first = current.minusMonths(count - 1L);
        Map<String, TopupMonth> found = new HashMap<>();
        // Gom theo tháng ở múi giờ được hỏi (giờ Việt Nam), không theo UTC: đơn trả lúc 01:00 ngày 1 thuộc tháng mới.
        jdbc.sql("""
                        SELECT to_char(paid_at AT TIME ZONE :zone, 'YYYY-MM') AS month,
                               SUM(credits) AS credits,
                               COALESCE(SUM(amount_minor / 100) FILTER (WHERE currency = 'VND'), 0) AS amount,
                               COALESCE(SUM(amount_minor) FILTER (WHERE currency = 'USD'), 0) AS usd_cents, count(*) AS orders
                          FROM topup_orders
                         WHERE status = 'PAID' AND kind = 'CENTER_CREDIT' AND paid_at >= :from
                         GROUP BY 1""")
                .param("zone", zone.getId())
                .param("from", first.atDay(1).atStartOfDay(zone).toOffsetDateTime())
                .query((rs, i) -> found.put(rs.getString("month"), new TopupMonth(rs.getString("month"), rs.getLong("credits"),
                        rs.getLong("amount"), rs.getLong("usd_cents"), rs.getLong("orders"))))
                .list();
        List<TopupMonth> months = new ArrayList<>(count);
        for (YearMonth m = first; !m.isAfter(current); m = m.plusMonths(1)) {
            String key = m.toString();
            months.add(found.getOrDefault(key, new TopupMonth(key, 0, 0, 0, 0)));
        }
        long pending = jdbc.sql("SELECT count(*) FROM topup_orders WHERE status = 'PENDING' AND kind = 'CENTER_CREDIT'").query(Long.class).single();
        return new TopupSummary(months, pending);
    }
}
