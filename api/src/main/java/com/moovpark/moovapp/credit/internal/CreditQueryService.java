package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.credit.CreditQuery;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class CreditQueryService implements CreditQuery {

    private final JdbcClient jdbc;
    private final MinTopupService minTopup;

    CreditQueryService(JdbcClient jdbc, MinTopupService minTopup) {
        this.jdbc = jdbc;
        this.minTopup = minTopup;
    }

    @Override
    public Map<UUID, Integer> balances(Collection<UUID> centerIds) {
        Map<UUID, Integer> balances = new HashMap<>();
        if (centerIds.isEmpty()) {
            return balances;
        }
        jdbc.sql("SELECT id, credit_balance FROM centers WHERE id IN (:ids)")
                .param("ids", centerIds)
                .query((rs, row) -> {
                    balances.put(rs.getObject("id", UUID.class), rs.getInt("credit_balance"));
                    return null;
                })
                .list();
        return balances;
    }

    @Override
    public Optional<Issuing> issuing(UUID centerId) {
        return jdbc.sql("""
                        SELECT credit_balance, code_issuing_blocked, code_issuing_blocked_reason
                          FROM centers WHERE id = :id AND kind = 'CENTER'""")
                .param("id", centerId)
                .query((rs, i) -> new Issuing(rs.getInt("credit_balance"), rs.getBoolean("code_issuing_blocked"),
                        rs.getString("code_issuing_blocked_reason")))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Wallet> wallet(UUID centerId) {
        // Một lần đọc dòng centers cho cả số dư, cờ khoá và mức nạp tối thiểu.
        Optional<MinTopupService.CenterRow> found = minTopup.loadCenter(centerId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        MinTopupService.CenterRow center = found.get();
        // "Tháng này" theo lịch của trung tâm, như mọi số liệu theo ngày khác (streak, bảng xếp hạng).
        ZoneId zone = ZoneId.of(center.timezone());
        OffsetDateTime monthStart = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toOffsetDateTime();
        long[] month = jdbc.sql("""
                        SELECT COALESCE(SUM(delta) FILTER (WHERE entry_type = 'TOPUP'), 0) AS topped_up,
                               COALESCE(-SUM(delta) FILTER (WHERE entry_type = 'CODE_ISSUE'), 0) AS spent
                          FROM credit_ledger
                         WHERE center_id = :id AND created_at >= :from""")
                .param("id", centerId).param("from", monthStart)
                .query((rs, i) -> new long[]{rs.getLong("topped_up"), rs.getLong("spent")})
                .single();
        return Optional.of(new Wallet(center.balance(), center.blocked(), center.blockReason(), month[0], month[1],
                minTopup.status(center)));
    }

    @Override
    @Transactional(readOnly = true)
    public LedgerPage ledger(UUID centerId, EntryType type, int limit, long offset) {
        String typeName = type == null ? null : type.name();
        long total = jdbc.sql("""
                        SELECT count(*) FROM credit_ledger
                         WHERE center_id = :id AND (CAST(:type AS varchar) IS NULL OR entry_type = :type)""")
                .param("id", centerId).param("type", typeName)
                .query(Long.class).single();
        List<Entry> items = jdbc.sql("""
                        SELECT id, entry_type, delta, balance_after, ref_type, ref_id, note, actor_staff_id, created_at
                          FROM credit_ledger
                         WHERE center_id = :id AND (CAST(:type AS varchar) IS NULL OR entry_type = :type)
                         ORDER BY id DESC LIMIT :limit OFFSET :offset""")
                .param("id", centerId).param("type", typeName).param("limit", limit).param("offset", offset)
                .query((rs, i) -> new Entry(rs.getLong("id"), EntryType.valueOf(rs.getString("entry_type")),
                        rs.getInt("delta"), rs.getInt("balance_after"), rs.getString("ref_type"), rs.getString("ref_id"),
                        rs.getString("note"), rs.getObject("actor_staff_id", UUID.class),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
        return new LedgerPage(items, total);
    }

    @Override
    @Transactional(readOnly = true)
    public MinTopupWatch minTopupWatch(int withinDays, int limit) {
        return minTopup.watch(withinDays, limit);
    }
}
