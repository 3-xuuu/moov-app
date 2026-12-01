package com.moovpark.moovapp.code;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Số liệu mã của MỘT trung tâm cho trang Tổng quan quản trị (Figma V5-01). API công khai của module {@code code}: module
 * {@code report} không đọc bảng {@code code_batches} hay {@code activation_codes}. Mọi câu lọc theo {@code center_id} do
 * người gọi lấy từ host. "Tháng" và "tuần" (thứ Hai là ngày đầu) tính theo múi giờ của trung tâm.
 */
@Service
public class CenterCodeStats {

    /** @param weekStart thứ Hai đầu tuần (giờ trung tâm); @param issued số mã của các lô tạo trong tuần; @param activated số mã kích hoạt trong tuần */
    public record Week(LocalDate weekStart, long issued, long activated) {
    }

    /**
     * @param issuedThisMonth    số mã của các lô tạo từ đầu tháng này
     * @param issuedLastMonth    số mã của các lô tạo trong tháng trước
     * @param activatedThisMonth số mã kích hoạt từ đầu tháng này
     * @param unsent             mã còn dùng được ({@code AVAILABLE}, lô chưa quá hạn) mà chưa gửi cho ai qua email
     * @param weeks              {@code weekCount} tuần gần nhất, tuần cũ trước, tuần này cuối; tuần không có mã vẫn có dòng (0)
     */
    public record Stats(long issuedThisMonth, long issuedLastMonth, long activatedThisMonth, long unsent, List<Week> weeks) {
    }

    private final JdbcClient jdbc;

    CenterCodeStats(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Stats stats(UUID centerId, ZoneId zone, Instant now, int weekCount) {
        if (weekCount < 1) {
            throw new IllegalArgumentException("weekCount phải từ 1.");
        }
        ZonedDateTime local = now.atZone(zone);
        LocalDate thisWeek = local.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate firstWeek = thisWeek.minusWeeks(weekCount - 1L);
        LocalDate monthStart = local.toLocalDate().withDayOfMonth(1);
        // Hai mốc thời gian chạm tới xa nhất: đầu tuần đầu của biểu đồ hoặc đầu tháng trước, cái nào sớm hơn.
        Instant monthStartAt = monthStart.atStartOfDay(zone).toInstant();
        Instant lastMonthStartAt = monthStart.minusMonths(1).atStartOfDay(zone).toInstant();
        Instant firstWeekAt = firstWeek.atStartOfDay(zone).toInstant();
        String tz = zone.getId();

        Map<LocalDate, long[]> byWeek = new HashMap<>();
        jdbc.sql("""
                        SELECT date_trunc('week', created_at AT TIME ZONE :tz)::date AS wk, COALESCE(SUM(quantity), 0) AS n
                          FROM code_batches WHERE center_id = :center AND created_at >= :from
                         GROUP BY 1""")
                .param("tz", tz).param("center", centerId).param("from", firstWeekAt.atOffset(ZoneOffset.UTC))
                .query((rs, i) -> byWeek.computeIfAbsent(rs.getObject("wk", LocalDate.class), k -> new long[2])[0] = rs.getLong("n"))
                .list();
        jdbc.sql("""
                        SELECT date_trunc('week', activated_at AT TIME ZONE :tz)::date AS wk, count(*) AS n
                          FROM activation_codes WHERE center_id = :center AND status = 'ACTIVATED' AND activated_at >= :from
                         GROUP BY 1""")
                .param("tz", tz).param("center", centerId).param("from", firstWeekAt.atOffset(ZoneOffset.UTC))
                .query((rs, i) -> byWeek.computeIfAbsent(rs.getObject("wk", LocalDate.class), k -> new long[2])[1] = rs.getLong("n"))
                .list();

        long[] counts = jdbc.sql("""
                        SELECT (SELECT COALESCE(SUM(quantity), 0) FROM code_batches
                                 WHERE center_id = :center AND created_at >= :month) AS issued_month,
                               (SELECT COALESCE(SUM(quantity), 0) FROM code_batches
                                 WHERE center_id = :center AND created_at >= :lastMonth AND created_at < :month) AS issued_last,
                               (SELECT count(*) FROM activation_codes
                                 WHERE center_id = :center AND status = 'ACTIVATED' AND activated_at >= :month) AS activated_month,
                               (SELECT count(*) FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                                 WHERE c.center_id = :center AND c.status = 'AVAILABLE' AND c.sent_at IS NULL
                                   AND (b.expires_at IS NULL OR b.expires_at > :now)) AS unsent""")
                .param("center", centerId).param("month", monthStartAt.atOffset(ZoneOffset.UTC))
                .param("lastMonth", lastMonthStartAt.atOffset(ZoneOffset.UTC)).param("now", now.atOffset(ZoneOffset.UTC))
                .query((rs, i) -> new long[]{rs.getLong("issued_month"), rs.getLong("issued_last"), rs.getLong("activated_month"), rs.getLong("unsent")})
                .single();

        List<Week> weeks = new ArrayList<>(weekCount);
        for (int i = 0; i < weekCount; i++) {
            LocalDate start = firstWeek.plusWeeks(i);
            long[] n = byWeek.getOrDefault(start, new long[2]);
            weeks.add(new Week(start, n[0], n[1]));
        }
        return new Stats(counts[0], counts[1], counts[2], counts[3], weeks);
    }

    /** Trung tâm đã tạo ít nhất một lô mã (bước "Bắt đầu" của Tổng quan, C2). Một câu EXISTS. */
    @Transactional(readOnly = true)
    public boolean hasBatch(UUID centerId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM code_batches WHERE center_id = :center)").param("center", centerId).query(Boolean.class).single();
    }
}
