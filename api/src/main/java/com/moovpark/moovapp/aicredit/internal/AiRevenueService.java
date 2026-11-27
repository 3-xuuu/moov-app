package com.moovpark.moovapp.aicredit.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiRevenue;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Doanh thu AI của trung tâm (V46, plan GĐ2 B17): tiền VND trung tâm nhận từ phần chia của mỗi lần phụ huynh nạp AI Credit. Số dư
 * {@code center_ai_revenue.balance_vnd} chỉ đổi bằng MỘT câu UPDATE có điều kiện không âm trong cùng transaction với một dòng
 * {@code center_ai_revenue_ledger} ({@link #post}); sổ chỉ ghi thêm, khoá chống lặp gắn với sự kiện gốc. Đây là chỗ DUY NHẤT đổi số dư này.
 *
 * <p>Trung tâm (OWNER) đổi sang credit ({@link #convert}) hoặc xin Moov chuyển khoản ({@link #requestPayout}: trừ NGAY, chờ Moov); Moov admin
 * đánh dấu đã trả hoặc từ chối (từ chối thì hoàn lại sổ). Thông tin ngân hàng mã hoá bằng {@link PiiCipher}.</p>
 */
@Service
class AiRevenueService implements AiRevenue {

    static final String BANK_CONTEXT = "ai_payout_requests.bank_info";

    record Balance(long balanceVnd, long earnedVnd) {
    }

    record AiRevenueLedgerRow(long id, String type, long deltaVnd, long balanceAfter, String note, Instant createdAt) {
    }

    record BankInfo(String bankName, String accountNumber, String accountName) {
    }

    /** @param bank với trung tâm: số tài khoản đã che; với Moov admin: đầy đủ (Moov phải chuyển khoản) */
    record PayoutView(UUID id, UUID centerId, long amountVnd, String status, BankInfo bank, Instant requestedAt, Instant resolvedAt, String note) {
    }

    record AiConverted(long spentVnd, int credits, boolean created) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final CenterStatusGuard centerStatus;
    private final CreditLedger credit;
    private final PiiCipher pii;
    private final ObjectMapper json;
    private final CenterLookup centers;

    AiRevenueService(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter, AuditLog audit, CenterStatusGuard centerStatus, CreditLedger credit,
                     PiiCipher pii, ObjectMapper json, CenterLookup centers) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.centerStatus = centerStatus;
        this.credit = credit;
        this.pii = pii;
        this.json = json;
        this.centers = centers;
    }

    // ── Cộng phần chia ────────────────────────────────────────────────────────

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long share(UUID centerId, UUID orderId, long vnd) {
        if (vnd <= 0) {
            return 0;
        }
        // Chỉ trung trâm loại CENTER có doanh thu (trung tâm MOOV không có học sinh): không có dòng thì không cộng.
        int created = jdbc.sql("INSERT INTO center_ai_revenue (center_id) SELECT id FROM centers WHERE id = :id AND kind = 'CENTER' ON CONFLICT DO NOTHING")
                .param("id", centerId).update();
        boolean exists = created > 0 || jdbc.sql("SELECT EXISTS (SELECT 1 FROM center_ai_revenue WHERE center_id = :id)").param("id", centerId).query(Boolean.class).single();
        if (!exists) {
            return 0;
        }
        post(centerId, "SHARE", vnd, "ai-share:" + orderId, "topup_order", orderId.toString(), null, null, null);
        jdbc.sql("UPDATE center_ai_revenue SET earned_vnd = earned_vnd + :vnd WHERE center_id = :id").param("vnd", vnd).param("id", centerId).update();
        return vnd;
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    Balance balance(UUID centerId) {
        return jdbc.sql("SELECT balance_vnd, earned_vnd FROM center_ai_revenue WHERE center_id = :id").param("id", centerId)
                .query((rs, i) -> new Balance(rs.getLong("balance_vnd"), rs.getLong("earned_vnd"))).optional().orElse(new Balance(0, 0));
    }

    @Transactional(readOnly = true)
    long pendingPayoutVnd(UUID centerId) {
        return jdbc.sql("SELECT COALESCE(sum(amount_vnd), 0) FROM ai_payout_requests WHERE center_id = :id AND status = 'PENDING'").param("id", centerId).query(Long.class).single();
    }

    @Transactional(readOnly = true)
    PageResponse<AiRevenueLedgerRow> ledger(UUID centerId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM center_ai_revenue_ledger WHERE center_id = :id").param("id", centerId).query(Long.class).single();
        List<AiRevenueLedgerRow> items = jdbc.sql("""
                        SELECT id, entry_type, delta_vnd, balance_after, note, created_at FROM center_ai_revenue_ledger
                         WHERE center_id = :id ORDER BY id DESC LIMIT :limit OFFSET :offset""")
                .param("id", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new AiRevenueLedgerRow(rs.getLong("id"), rs.getString("entry_type"), rs.getLong("delta_vnd"), rs.getLong("balance_after"), rs.getString("note"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant())).list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    // ── Đổi sang credit ───────────────────────────────────────────────────────

    /**
     * Đổi {@code credits} credit của trung tâm lấy từ doanh thu AI, theo {@code topup.vnd_per_credit}. Khoá dòng {@code centers} (đòi ACTIVE) TRƯỚC khi
     * đụng sổ nào: lệnh này đụng cả hai sổ (doanh thu rồi credit). Credit đổi ra KHÔNG tính vào mức nạp tối thiểu (chỉ TOPUP qua cổng mới tính).
     * {@code requestId} do giao diện sinh mỗi lần mở form: gửi lặp cùng nội dung trả kết quả cũ, khác nội dung là 409.
     *
     * @throws ApiException 409 {@code INSUFFICIENT_AI_REVENUE}, 409 {@code IDEMPOTENCY_KEY_REUSED}, 429 {@code RATE_LIMITED}
     */
    @Transactional
    AiConverted convert(UUID centerId, int credits, UUID requestId, UUID staffId) {
        centerStatus.lockActive(centerId);
        String key = "ai-convert:" + requestId;
        Optional<KeyHit> existing = findKey(key);
        if (existing.isPresent()) {
            // So theo SỐ CREDIT đã đổi (lưu ở dòng sổ), không theo giá hiện hành: Moov đổi giá giữa lần đổi và lần gửi lại thì vẫn là cùng một yêu cầu, và kết
            // quả trả lại số tiền đã thực sự trừ. Khoá sổ UNIQUE toàn hệ thống: requestId đã dùng ở trung tâm khác là lỗi của người gọi (409), không phải 500.
            if (!existing.get().centerId().equals(centerId) || existing.get().credits() == null || existing.get().credits() != credits) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
            }
            return new AiConverted(-existing.get().deltaVnd(), credits, false);
        }
        long vnd = credits * (long) settings.getInt("topup.vnd_per_credit");
        limiter.check("ai-revenue:" + centerId, settings.getInt("ai.revenue_actions_per_hour"), Duration.ofHours(1));
        post(centerId, "CONVERT", -vnd, key, "ai_convert", requestId.toString(), staffId, null, credits);
        credit.creditAiRevenue(centerId, requestId, credits);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("credits", credits);
        payload.put("vnd", vnd);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai_revenue.convert", "center", centerId.toString(), payload);
        return new AiConverted(vnd, credits, true);
    }

    // ── Xin rút ───────────────────────────────────────────────────────────────

    /**
     * Xin Moov chuyển khoản {@code amountVnd}: trừ NGAY khỏi doanh thu (không để một khoản vừa xin vừa còn trong số dư đổi được sang credit), tạo yêu cầu chờ.
     *
     * @throws ApiException 400 {@code PAYOUT_TOO_SMALL}, 409 {@code INSUFFICIENT_AI_REVENUE}, 409 {@code IDEMPOTENCY_KEY_REUSED}
     */
    @Transactional
    PayoutView requestPayout(UUID centerId, long amountVnd, BankInfo bank, UUID requestId, UUID staffId) {
        centerStatus.lockActive(centerId);
        Optional<PayoutView> existing = findPayoutByRequest(centerId, requestId, false);
        if (existing.isPresent()) {
            if (existing.get().amountVnd() != amountVnd) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
            }
            return existing.get();
        }
        if (findKey("ai-payout:" + requestId).isPresent()) {
            // Khoá sổ UNIQUE toàn hệ thống: requestId này đã dùng ở trung tâm khác (của trung tâm này thì đã có yêu cầu ở trên).
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
        }
        long min = settings.getInt("ai.payout_min_vnd");
        if (amountVnd < min) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAYOUT_TOO_SMALL", "Số tiền rút tối thiểu là " + min + " đồng.");
        }
        limiter.check("ai-revenue:" + centerId, settings.getInt("ai.revenue_actions_per_hour"), Duration.ofHours(1));
        UUID id = UUID.randomUUID();
        // Trừ sổ TRƯỚC khi tạo yêu cầu: thiếu số dư thì không có yêu cầu nào.
        post(centerId, "PAYOUT", -amountVnd, "ai-payout:" + requestId, "ai_payout", id.toString(), staffId, null, null);
        jdbc.sql("""
                        INSERT INTO ai_payout_requests (id, center_id, request_id, amount_vnd, bank_info, requested_by)
                        VALUES (:id, :center, :request, :amount, :bank, :staff)""")
                .param("id", id).param("center", centerId).param("request", requestId).param("amount", amountVnd)
                .param("bank", pii.encrypt(BANK_CONTEXT, bankJson(bank))).param("staff", staffId).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("amountVnd", amountVnd);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai_revenue.payout_request", "ai_payout_request", id.toString(), payload);
        return findPayout(id, false).orElseThrow();
    }

    @Transactional(readOnly = true)
    PageResponse<PayoutView> payoutsOf(UUID centerId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM ai_payout_requests WHERE center_id = :id").param("id", centerId).query(Long.class).single();
        List<PayoutView> items = jdbc.sql(PAYOUT_SELECT + " WHERE center_id = :id ORDER BY requested_at DESC, id LIMIT :limit OFFSET :offset")
                .param("id", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> payout(rs, false)).list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    // ── Moov admin ────────────────────────────────────────────────────────────

    /** Mọi yêu cầu chi trả (lọc theo trạng thái): đang chờ thì cũ nhất trước (xử lý theo thứ tự), đã xử lý thì mới xử lý nhất trước. Thông tin ngân hàng ĐẦY ĐỦ: Moov chuyển khoản. */
    @Transactional(readOnly = true)
    PageResponse<PayoutView> payouts(String status, Paging paging) {
        if (status != null && !Set.of("PENDING", "PAID", "REJECTED").contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Trạng thái không hợp lệ.");
        }
        String where = " WHERE (CAST(:status AS varchar) IS NULL OR status = :status)";
        long total = jdbc.sql("SELECT count(*) FROM ai_payout_requests" + where).param("status", status).query(Long.class).single();
        List<PayoutView> items = jdbc.sql(PAYOUT_SELECT + where + " ORDER BY CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END, CASE WHEN status = 'PENDING' THEN requested_at END, resolved_at DESC NULLS LAST, id LIMIT :limit OFFSET :offset")
                .param("status", status).param("limit", paging.size()).param("offset", paging.offset()).query((rs, i) -> payout(rs, true)).list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /**
     * Moov đã chuyển khoản. Một câu UPDATE có điều kiện {@code status = 'PENDING'} (như mọi chuyển trạng thái có tranh chấp): bấm hai lần hay một người
     * duyệt, một người từ chối cùng lúc thì chỉ một bên thắng.
     *
     * @throws ApiException 404 {@code PAYOUT_NOT_FOUND}, 409 {@code PAYOUT_NOT_PENDING}
     */
    @Transactional
    PayoutView markPaid(UUID payoutId, UUID staffId, String note) {
        UUID centerId = resolve(payoutId, "PAID", staffId, note);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("note", note);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai_revenue.payout_paid", "ai_payout_request", payoutId.toString(), payload);
        return findPayout(payoutId, true).orElseThrow();
    }

    /** Moov từ chối: hoàn lại sổ (PAYOUT_REFUND, khoá {@code ai-payout-refund:<yêu cầu>}), cùng transaction với đổi trạng thái. Lý do bắt buộc, trung tâm thấy. */
    @Transactional
    PayoutView reject(UUID payoutId, UUID staffId, String reason) {
        UUID centerId = resolve(payoutId, "REJECTED", staffId, reason);
        long amount = jdbc.sql("SELECT amount_vnd FROM ai_payout_requests WHERE id = :id").param("id", payoutId).query(Long.class).single();
        post(centerId, "PAYOUT_REFUND", amount, "ai-payout-refund:" + payoutId, "ai_payout", payoutId.toString(), staffId, reason, null);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reason", reason);
        payload.put("amountVnd", amount);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai_revenue.payout_reject", "ai_payout_request", payoutId.toString(), payload);
        return findPayout(payoutId, true).orElseThrow();
    }

    private UUID resolve(UUID payoutId, String status, UUID staffId, String note) {
        Optional<UUID> centerId = jdbc.sql("""
                        UPDATE ai_payout_requests SET status = :status, resolved_by = :staff, resolved_at = now(), note = :note
                         WHERE id = :id AND status = 'PENDING' RETURNING center_id""")
                .param("status", status).param("staff", staffId).param("note", note).param("id", payoutId).query(UUID.class).optional();
        if (centerId.isPresent()) {
            return centerId.get();
        }
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_payout_requests WHERE id = :id)").param("id", payoutId).query(Boolean.class).single();
        throw exists ? new ApiException(HttpStatus.CONFLICT, "PAYOUT_NOT_PENDING", "Yêu cầu này đã được xử lý.")
                : new ApiException(HttpStatus.NOT_FOUND, "PAYOUT_NOT_FOUND", "Không tìm thấy yêu cầu chi trả.");
    }

    // ── Tổng quan doanh thu AI cho Moov admin ─────────────────────────────────

    /**
     * @param creditsSold AI credit đã bán trong tháng; @param grossVnd tổng tiền phụ huynh đã trả; @param centerShareVnd phần trung tâm nhận;
     *                    @param moovVnd phần Moov giữ lại ({@code grossVnd - centerShareVnd})
     */
    record AiMonthRevenue(String month, long creditsSold, long grossVnd, long centerShareVnd, long moovVnd, long orders) {
    }

    record MoovAiSummary(List<AiMonthRevenue> months, long centersBalanceVnd, long pendingPayoutVnd, long pendingPayouts) {
    }

    @Transactional(readOnly = true)
    MoovAiSummary moovSummary(ZoneId zone, int count) {
        YearMonth current = YearMonth.now(zone);
        YearMonth first = current.minusMonths(count - 1L);
        OffsetDateTime from = first.atDay(1).atStartOfDay(zone).toOffsetDateTime();
        Map<String, long[]> byMonth = new HashMap<>();
        jdbc.sql("""
                        SELECT to_char(created_at AT TIME ZONE :zone, 'YYYY-MM') AS month, sum(delta) AS credits, sum(amount_vnd) AS gross, count(*) AS orders
                          FROM ai_credit_ledger WHERE entry_type = 'PURCHASE' AND created_at >= :from GROUP BY 1""")
                .param("zone", zone.getId()).param("from", from)
                .query((rs, i) -> byMonth.put(rs.getString("month"), new long[]{rs.getLong("credits"), rs.getLong("gross"), 0, rs.getLong("orders")})).list();
        jdbc.sql("""
                        SELECT to_char(created_at AT TIME ZONE :zone, 'YYYY-MM') AS month, sum(delta_vnd) AS share
                          FROM center_ai_revenue_ledger WHERE entry_type = 'SHARE' AND created_at >= :from GROUP BY 1""")
                .param("zone", zone.getId()).param("from", from)
                .query((rs, i) -> byMonth.computeIfAbsent(rs.getString("month"), k -> new long[4])[2] = rs.getLong("share")).list();
        List<AiMonthRevenue> months = new ArrayList<>(count);
        for (YearMonth m = first; !m.isAfter(current); m = m.plusMonths(1)) {
            long[] v = byMonth.getOrDefault(m.toString(), new long[4]);
            months.add(new AiMonthRevenue(m.toString(), v[0], v[1], v[2], v[1] - v[2], v[3]));
        }
        long balances = jdbc.sql("SELECT COALESCE(sum(balance_vnd), 0) FROM center_ai_revenue").query(Long.class).single();
        record Pending(long vnd, long count) {
        }
        Pending pending = jdbc.sql("SELECT COALESCE(sum(amount_vnd), 0) AS vnd, count(*) AS n FROM ai_payout_requests WHERE status = 'PENDING'")
                .query((rs, i) -> new Pending(rs.getLong("vnd"), rs.getLong("n"))).single();
        return new MoovAiSummary(months, balances, pending.vnd(), pending.count());
    }

    // ── Sổ ────────────────────────────────────────────────────────────────────

    /** Câu UPDATE duy nhất đổi {@code balance_vnd}, rồi dòng sổ cùng transaction. */
    private void post(UUID centerId, String type, long delta, String key, String refType, String refId, UUID actorStaffId, String note, Integer credits) {
        if (delta > 0) {
            jdbc.sql("INSERT INTO center_ai_revenue (center_id) VALUES (:id) ON CONFLICT DO NOTHING").param("id", centerId).update();
        }
        Long balance = jdbc.sql("""
                        UPDATE center_ai_revenue SET balance_vnd = balance_vnd + :delta, updated_at = now()
                         WHERE center_id = :id AND balance_vnd + :delta >= 0 RETURNING balance_vnd""")
                .param("delta", delta).param("id", centerId).query(Long.class).optional().orElse(null);
        if (balance == null) {
            throw new ApiException(HttpStatus.CONFLICT, "INSUFFICIENT_AI_REVENUE", "Doanh thu AI không đủ.");
        }
        jdbc.sql("""
                        INSERT INTO center_ai_revenue_ledger (center_id, entry_type, delta_vnd, balance_after, ref_type, ref_id, idempotency_key, actor_staff_id, note, credits)
                        VALUES (:center, :type, :delta, :balance, :refType, :refId, :key, :actor, :note, :credits)""")
                .param("center", centerId).param("type", type).param("delta", delta).param("balance", balance).param("refType", refType)
                .param("refId", refId).param("key", key).param("actor", actorStaffId).param("note", note).param("credits", credits).update();
    }

    private record KeyHit(UUID centerId, long deltaVnd, Integer credits) {
    }

    /** Dòng sổ theo khoá chống lặp, TOÀN HỆ THỐNG (khoá UNIQUE không theo trung tâm). */
    private Optional<KeyHit> findKey(String key) {
        return jdbc.sql("SELECT center_id, delta_vnd, credits FROM center_ai_revenue_ledger WHERE idempotency_key = :key").param("key", key)
                .query((rs, i) -> new KeyHit(rs.getObject("center_id", UUID.class), rs.getLong("delta_vnd"), (Integer) rs.getObject("credits"))).optional();
    }

    // ── Yêu cầu chi trả: đọc ──────────────────────────────────────────────────

    private static final String PAYOUT_SELECT = """
            SELECT id, center_id, amount_vnd, status, bank_info, requested_at, resolved_at, note FROM ai_payout_requests""";

    private Optional<PayoutView> findPayout(UUID id, boolean full) {
        return jdbc.sql(PAYOUT_SELECT + " WHERE id = :id").param("id", id).query((rs, i) -> payout(rs, full)).optional();
    }

    private Optional<PayoutView> findPayoutByRequest(UUID centerId, UUID requestId, boolean full) {
        return jdbc.sql(PAYOUT_SELECT + " WHERE center_id = :center AND request_id = :request").param("center", centerId).param("request", requestId)
                .query((rs, i) -> payout(rs, full)).optional();
    }

    private PayoutView payout(java.sql.ResultSet rs, boolean full) throws java.sql.SQLException {
        BankInfo bank = readBank(pii.decrypt(BANK_CONTEXT, rs.getBytes("bank_info")));
        OffsetDateTime resolved = rs.getObject("resolved_at", OffsetDateTime.class);
        return new PayoutView(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getLong("amount_vnd"), rs.getString("status"),
                full ? bank : new BankInfo(bank.bankName(), mask(bank.accountNumber()), bank.accountName()),
                rs.getObject("requested_at", OffsetDateTime.class).toInstant(), resolved == null ? null : resolved.toInstant(), rs.getString("note"));
    }

    /** Số tài khoản dạng che cho trung tâm xem lại: chỉ 4 số cuối. */
    static String mask(String account) {
        return account.length() <= 4 ? "••••" : "•".repeat(account.length() - 4) + account.substring(account.length() - 4);
    }

    private String bankJson(BankInfo bank) {
        try {
            return json.writeValueAsString(bank);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được JSON ngân hàng", e);
        }
    }

    private BankInfo readBank(String text) {
        try {
            return json.readValue(text, BankInfo.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Thông tin ngân hàng đã lưu không đọc được", e);
        }
    }

    /** Tên trung tâm cho danh sách chi trả của Moov admin. */
    Map<UUID, CenterLookup.Brand> brands(List<PayoutView> views) {
        return centers.brands(views.stream().map(PayoutView::centerId).collect(Collectors.toSet()));
    }
}
