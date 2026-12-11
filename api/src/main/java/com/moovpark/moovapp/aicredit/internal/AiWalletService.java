package com.moovpark.moovapp.aicredit.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Ví AI Credit của học sinh (V46, plan GĐ2 B17). Cùng mẫu với {@code credit.LedgerService} và {@code learning.EnergyLedger}: số dư
 * {@code student_ai_balances.balance} chỉ đổi bằng MỘT câu {@code UPDATE ... WHERE balance + delta >= 0 RETURNING} trong cùng transaction với một dòng
 * {@code ai_credit_ledger} có {@code balance_after}; sổ chỉ ghi thêm (không UPDATE, không DELETE), mỗi sự kiện có {@code idempotency_key} UNIQUE theo
 * học sinh (từ V114 ví là MỘT ví cho mỗi học sinh, dùng ở mọi trung tâm; {@code center_id} của dòng sổ chỉ là nơi phát sinh). Đây là chỗ DUY NHẤT đổi {@code balance}: thêm loại giao dịch thì thêm vào {@link #post}, không viết câu UPDATE ở nơi khác.
 */
@Service
class AiWalletService implements AiWallets {

    /**
     * @param amountVnd số tiền VND đã thu (đơn VND); @param currency, amountMinor số tiền thật đã thu theo tiền tệ của đơn (VND x 100, hoặc cent USD); chỉ có ở dòng PURCHASE
     * @param centerName trung tâm nơi phát sinh dòng này (mua, dùng AI, hay ví cũ được gộp); null nếu trung tâm không còn hiện được
     * @param legacy dòng của ví theo trung tâm TRƯỚC V114 (số dư sau {@code balanceAfter} là số dư của ví cũ ấy, không phải của ví chung): app không hiện cột số dư cho dòng này
     */
    record AiLedgerEntry(long id, String type, int delta, int balanceAfter, Long amountVnd, String currency, Long amountMinor, Instant createdAt, String centerName, boolean legacy) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final CenterLookup centers;

    AiWalletService(JdbcClient jdbc, PlatformSettings settings, CenterLookup centers) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.centers = centers;
    }

    @Override
    public List<Pack> packs() {
        List<Pack> packs = new ArrayList<>();
        for (JsonNode node : settings.get("ai.packs")) {
            packs.add(new Pack(node.get("credits").intValue(), node.get("vnd").longValue(), node.has("usd_cents") ? node.get("usd_cents").longValue() : null));
        }
        return packs;
    }

    @Override
    public Pack requirePack(int credits) {
        return packs().stream().filter(p -> p.credits() == credits).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PACK", "Gói Kim cương này không có trong danh sách."));
    }

    @Override
    @Transactional(readOnly = true)
    public int balance(UUID studentId) {
        return jdbc.sql("SELECT balance FROM student_ai_balances WHERE student_id = :student")
                .param("student", studentId).query(Integer.class).optional().orElse(0);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID studentId) {
        ensureWallet(studentId);
        jdbc.sql("SELECT 1 FROM student_ai_balances WHERE student_id = :student FOR UPDATE")
                .param("student", studentId).query(Integer.class).single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int purchase(UUID studentId, UUID centerId, int credits, long amountVnd, UUID orderId) {
        return purchase(studentId, centerId, credits, "VND", amountVnd * 100L, orderId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int purchase(UUID studentId, UUID centerId, int credits, String currency, long amountMinor, UUID orderId) {
        requirePositive(credits);
        ensureWallet(studentId);
        return post(studentId, centerId, "PURCHASE", credits, currency, amountMinor, "ai-topup:" + orderId, "topup_order", orderId.toString());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int charge(UUID studentId, UUID centerId, int credits, String idempotencyKey, String refType, String refId) {
        requirePositive(credits);
        return post(studentId, centerId, "USE", -credits, null, null, idempotencyKey, refType, refId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int refund(UUID studentId, UUID centerId, int credits, String idempotencyKey, String refType, String refId) {
        requirePositive(credits);
        ensureWallet(studentId);
        return post(studentId, centerId, "REFUND", credits, null, null, idempotencyKey, refType, refId);
    }

    /** Nhật ký của một em ở MỌI trung tâm, mới nhất trước (phụ huynh xem). Ba câu SELECT cố định (đếm, trang, tên trung tâm của cả trang). */
    @Transactional(readOnly = true)
    PageResponse<AiLedgerEntry> history(UUID studentId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM ai_credit_ledger WHERE student_id = :student")
                .param("student", studentId).query(Long.class).single();
        record Row(long id, UUID centerId, String type, int delta, int balanceAfter, Long amountVnd, String currency, Long amountMinor, Instant createdAt, boolean legacy) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT id, center_id, entry_type, delta, balance_after, amount_vnd, currency, amount_minor, created_at, scope FROM ai_credit_ledger
                         WHERE student_id = :student ORDER BY id DESC LIMIT :limit OFFSET :offset""")
                .param("student", studentId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new Row(rs.getLong("id"), rs.getObject("center_id", UUID.class), rs.getString("entry_type"), rs.getInt("delta"), rs.getInt("balance_after"),
                        (Long) rs.getObject("amount_vnd"), rs.getString("currency"), (Long) rs.getObject("amount_minor"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        "CENTER".equals(rs.getString("scope"))))
                .list();
        Map<UUID, CenterLookup.Brand> brands = centers.brands(rows.stream().map(Row::centerId).collect(Collectors.toSet()));
        List<AiLedgerEntry> items = rows.stream().map(r -> new AiLedgerEntry(r.id(), r.type(), r.delta(), r.balanceAfter(), r.amountVnd(), r.currency(), r.amountMinor(), r.createdAt(),
                brands.containsKey(r.centerId()) ? brands.get(r.centerId()).appName() : null, r.legacy())).toList();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /** Ví của em chưa có thì tạo (số dư 0). Đúng cho cả hai request cùng lúc: {@code ON CONFLICT DO NOTHING}. */
    private void ensureWallet(UUID studentId) {
        jdbc.sql("INSERT INTO student_ai_balances (student_id) VALUES (:student) ON CONFLICT DO NOTHING")
                .param("student", studentId).update();
    }

    /** Câu UPDATE duy nhất đổi số dư ví, rồi dòng sổ cùng transaction. */
    private int post(UUID studentId, UUID centerId, String type, int delta, String currency, Long amountMinor, String key, String refType, String refId) {
        Integer balance = jdbc.sql("""
                        UPDATE student_ai_balances SET balance = balance + :delta, updated_at = now()
                         WHERE student_id = :student AND balance + :delta >= 0
                        RETURNING balance""")
                .param("delta", delta).param("student", studentId).query(Integer.class).optional().orElse(null);
        if (balance == null) {
            // Cộng thì ví luôn có (đã ensureWallet); chỉ trừ mà thiếu số dư hay chưa có ví mới tới đây.
            throw new ApiException(HttpStatus.CONFLICT, "AI_CREDIT_INSUFFICIENT", "Không đủ Kim cương.");
        }
        jdbc.sql("""
                        INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, amount_vnd, currency, amount_minor, ref_type, ref_id, idempotency_key)
                        VALUES (:student, :center, :type, :delta, :balance, :amountVnd, :currency, :minor, :refType, :refId, :key)""")
                .param("student", studentId).param("center", centerId).param("type", type).param("delta", delta).param("balance", balance)
                .param("amountVnd", "VND".equals(currency) && amountMinor != null ? amountMinor / 100L : null).param("currency", currency).param("minor", amountMinor).param("refType", refType).param("refId", refId).param("key", key).update();
        return balance;
    }

    private static void requirePositive(int credits) {
        if (credits <= 0) {
            throw new IllegalArgumentException("credits phải > 0: " + credits);
        }
    }
}
