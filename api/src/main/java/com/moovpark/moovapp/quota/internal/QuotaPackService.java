package com.moovpark.moovapp.quota.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.quota.AiRunKind;
import com.moovpark.moovapp.quota.CenterQuotas;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bán gói nâng hạn mức: trừ credit, ghi lần mua và cộng hạn mức trong MỘT transaction. Giá và cỡ gói là setting {@code quota.*}. */
@Service
class QuotaPackService {

    enum Kind { AI, STORAGE, WRITING }

    record AiPack(int credits, int courseRuns, int lessonRuns) {
    }

    record StoragePack(int credits, long bytes, int months) {
    }

    /** Gói lượt AI chấm viết. {@code gradeRuns}: mỗi lần chấm tốn bao nhiêu lượt, để màn mua quy ra số bài. */
    record WritingPack(int credits, int runs, CenterQuotas.WritingGradeRuns gradeRuns) {
    }

    record ActiveStorage(long bytes, Instant expiresAt) {
    }

    /** @param freeBytes dung lượng miễn phí; @param extraBytes tổng các gói còn hạn ({@code active}, gói hết hạn sớm nhất trước) */
    record Storage(long freeBytes, long extraBytes, List<ActiveStorage> active) {
    }

    record QuotaView(CenterQuotas.AiRuns courseRuns, CenterQuotas.AiRuns lessonRuns, Storage storage, AiPack aiPack, StoragePack storagePack, int writingRuns, WritingPack writingPack,
                     int maxPacksPerPurchase) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final CenterQuotas quotas;
    private final CenterStatusGuard centerStatus;
    private final CreditLedger ledger;
    private final AuditLog audit;

    QuotaPackService(JdbcClient jdbc, PlatformSettings settings, CenterQuotas quotas, CenterStatusGuard centerStatus, CreditLedger ledger, AuditLog audit) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.quotas = quotas;
        this.centerStatus = centerStatus;
        this.ledger = ledger;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    QuotaView view(UUID centerId) {
        List<ActiveStorage> active = jdbc.sql("SELECT storage_bytes, expires_at FROM quota_purchases WHERE center_id = :center AND kind = 'STORAGE' AND expires_at > now() ORDER BY expires_at, id")
                .param("center", centerId).query((rs, i) -> new ActiveStorage(rs.getLong("storage_bytes"), rs.getTimestamp("expires_at").toInstant())).list();
        return new QuotaView(quotas.aiRuns(centerId, AiRunKind.COURSE), quotas.aiRuns(centerId, AiRunKind.LESSON),
                new Storage(settings.get("storage.quota_bytes").asLong(), active.stream().mapToLong(ActiveStorage::bytes).sum(), active), aiPack(), storagePack(),
                quotas.writingRuns(centerId), writingPack(), settings.getInt("quota.max_packs_per_purchase"));
    }

    /**
     * Mua {@code quantity} gói. Gửi lại cùng {@code requestId} không trừ lần hai.
     *
     * @param expectedCredits tổng số credit chủ trung tâm đã thấy: giá vừa đổi thì từ chối, không tự trừ số khác
     * @throws ApiException 409 {@code QUOTA_PRICE_CHANGED}, {@code INSUFFICIENT_CREDIT}, {@code CENTER_NOT_ACTIVE}, {@code IDEMPOTENCY_KEY_REUSED}; 400 {@code INVALID_REQUEST};
     *                      404 {@code CENTER_NOT_FOUND} (trung tâm MOOV không có ví)
     */
    @Transactional
    void buy(UUID centerId, UUID staffId, UUID requestId, Kind kind, int quantity, int expectedCredits) {
        // Khoá dòng trung tâm trước: hai lần gửi cùng requestId chạy nối tiếp nên lần sau thấy lần trước.
        centerStatus.lockActive(centerId);
        record Bought(String kind, int quantity) {
        }
        Optional<Bought> before = jdbc.sql("SELECT kind, quantity FROM quota_purchases WHERE center_id = :center AND request_id = :request")
                .param("center", centerId).param("request", requestId).query((rs, i) -> new Bought(rs.getString("kind"), rs.getInt("quantity"))).optional();
        if (before.isPresent()) {
            if (!before.get().equals(new Bought(kind.name(), quantity))) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
            }
            return;
        }
        int max = settings.getInt("quota.max_packs_per_purchase");
        if (quantity < 1 || quantity > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Mỗi lần mua từ 1 đến " + max + " gói.");
        }
        AiPack ai = aiPack();
        StoragePack storage = storagePack();
        WritingPack writing = writingPack();
        int price = switch (kind) {
            case AI -> ai.credits();
            case STORAGE -> storage.credits();
            case WRITING -> writing.credits();
        };
        int credits = Math.multiplyExact(price, quantity);
        if (credits != expectedCredits) {
            throw new ApiException(HttpStatus.CONFLICT, "QUOTA_PRICE_CHANGED", "Giá gói vừa thay đổi, xem lại trước khi mua.");
        }
        int lessonRuns = kind == Kind.AI ? Math.multiplyExact(ai.lessonRuns(), quantity) : 0;
        int courseRuns = kind == Kind.AI ? Math.multiplyExact(ai.courseRuns(), quantity) : 0;
        long bytes = kind == Kind.STORAGE ? Math.multiplyExact(storage.bytes(), (long) quantity) : 0;
        int writingRuns = kind == Kind.WRITING ? Math.multiplyExact(writing.runs(), quantity) : 0;
        UUID id = jdbc.sql("""
                        INSERT INTO quota_purchases (center_id, request_id, kind, quantity, credits, lesson_runs, course_runs, writing_runs, storage_bytes, expires_at, purchased_by)
                        VALUES (:center, :request, :kind, :quantity, :credits, :lesson, :course, :writing, :bytes, CASE WHEN :kind = 'STORAGE' THEN now() + make_interval(months => :months) END, :staff)
                        RETURNING id""")
                .param("center", centerId).param("request", requestId).param("kind", kind.name()).param("quantity", quantity).param("credits", credits).param("lesson", lessonRuns)
                .param("course", courseRuns).param("writing", writingRuns).param("bytes", bytes).param("months", storage.months()).param("staff", staffId).query(UUID.class).single();
        // Gói chấm viết cũng là gói lượt AI nên chung loại dòng sổ.
        ledger.chargeQuotaPack(centerId, id, kind == Kind.STORAGE ? CreditLedger.QuotaPack.STORAGE_PACK : CreditLedger.QuotaPack.AI_PACK, credits, quantity, staffId);
        if (kind == Kind.AI) {
            quotas.add(centerId, lessonRuns, courseRuns);
        } else if (kind == Kind.WRITING) {
            quotas.addWritingRuns(centerId, writingRuns);
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "quota.buy_pack", "quota_purchase", id.toString(), Map.of("kind", kind.name(), "quantity", quantity, "credits", credits));
    }

    private AiPack aiPack() {
        return new AiPack(settings.getInt("quota.ai_pack_credits"), settings.getInt("quota.ai_pack_course_runs"), settings.getInt("quota.ai_pack_lesson_runs"));
    }

    private WritingPack writingPack() {
        return new WritingPack(settings.getInt("quota.writing_pack_credits"), settings.getInt("quota.writing_pack_runs"), quotas.writingGradeRuns());
    }

    private StoragePack storagePack() {
        return new StoragePack(settings.getInt("quota.storage_pack_credits"), settings.get("quota.storage_pack_bytes").asLong(), settings.getInt("quota.storage_pack_months"));
    }
}
