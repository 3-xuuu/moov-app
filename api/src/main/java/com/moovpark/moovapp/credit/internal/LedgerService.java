package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Sổ credit. Hai quy tắc không được phá (AGENTS.md, quy tắc 4):
 * <ul>
 *   <li>{@code centers.credit_balance} chỉ đổi cùng transaction với một dòng {@code credit_ledger} có {@code balance_after}.</li>
 *   <li>Sổ chỉ ghi thêm; mỗi sự kiện có {@code idempotency_key}, gọi lặp không cộng hai lần.</li>
 * </ul>
 */
@Service
class LedgerService implements CreditLedger {

    record Entry(long id, UUID centerId, String type, int delta, int balanceAfter, String note, UUID actorStaffId, Instant createdAt) {
    }

    /** @param created false nếu đây là lần gọi lặp của một yêu cầu đã xử lý: trả lại kết quả cũ, số dư không đổi */
    record Posted(Entry entry, boolean created) {
    }

    private static final Logger log = LoggerFactory.getLogger(LedgerService.class);

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final TransactionTemplate tx;
    private final MinTopupService minTopup;
    private final DataSource dataSource;
    private final PlatformSettings settings;
    private final StaffNotices notices;

    LedgerService(JdbcClient jdbc, AuditLog audit, TransactionTemplate tx, MinTopupService minTopup, DataSource dataSource,
                  PlatformSettings settings, StaffNotices notices) {
        this.settings = settings;
        this.notices = notices;
        this.jdbc = jdbc;
        this.audit = audit;
        this.tx = tx;
        this.minTopup = minTopup;
        this.dataSource = dataSource;
    }

    /**
     * Moov admin cộng (delta &gt; 0) hoặc trừ (delta &lt; 0) credit bằng tay. {@code requestId} do giao diện sinh cho mỗi
     * lần bấm nút: bấm đúp hay mạng lỗi gửi lại thì cùng requestId, chỉ tính một lần.
     */
    Posted adjustManually(UUID centerId, int delta, String note, UUID requestId, UUID actorStaffId) {
        if (delta == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DELTA_ZERO", "Số code cộng hoặc trừ phải khác 0.");
        }
        String key = "manual:" + requestId;
        Optional<Entry> existing = findByKey(key);
        if (existing.isPresent()) {
            return replay(existing.get(), centerId, delta);
        }
        try {
            Entry entry = tx.execute(status -> apply(centerId, delta, note, key, actorStaffId));
            return new Posted(entry, true);
        } catch (DuplicateKeyException e) {
            // Hai request cùng requestId chạy song song: một bên thắng, bên kia rollback toàn bộ (kể cả số dư) rồi tới đây.
            return replay(findByKey(key).orElseThrow(() -> e), centerId, delta);
        }
    }

    private Entry apply(UUID centerId, int delta, String note, String key, UUID actorStaffId) {
        Entry entry = post(centerId, "MANUAL_ADJUST", delta, key, null, null, actorStaffId, note);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("delta", delta);
        payload.put("balanceAfter", entry.balanceAfter());
        payload.put("note", note);
        payload.put("ledgerEntryId", entry.id());
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "credit.manual_adjust", "center", centerId.toString(), payload);
        return entry;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int chargeCodeIssue(UUID centerId, UUID batchId, int credits, UUID actorStaffId) {
        if (credits < 0) {
            throw new IllegalArgumentException("credits phải >= 0: " + credits);
        }
        // Khoá dòng trước khi xét cờ khoá tạo mã và số dư (AGENTS.md, quy tắc 4): job mức nạp tối thiểu bật cờ cùng lúc
        // thì một trong hai phải đợi.
        boolean blocked = jdbc.sql("SELECT code_issuing_blocked FROM centers WHERE id = :id AND kind = 'CENTER' FOR UPDATE")
                .param("id", centerId).query(Boolean.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        if (blocked) {
            throw new ApiException(HttpStatus.CONFLICT, "CODE_ISSUING_BLOCKED",
                    "Trung tâm chưa nạp đủ mức tối thiểu nên tạm thời không tạo được mã.");
        }
        if (credits == 0) {
            // Sổ chỉ ghi giao dịch có đổi số dư (dòng 0 credit vi phạm ck_credit_ledger_sign).
            return balanceOf(centerId).orElseThrow();
        }
        return post(centerId, "CODE_ISSUE", -credits, "code-issue:" + batchId, "code_batch", batchId.toString(), actorStaffId, null)
                .balanceAfter();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int refundCodeCancel(UUID centerId, UUID codeId, int credits, UUID actorStaffId) {
        requirePositive(credits);
        return post(centerId, "CODE_CANCEL_REFUND", credits, "code-cancel:" + codeId, "activation_code", codeId.toString(), actorStaffId, null)
                .balanceAfter();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int creditTopup(UUID centerId, UUID orderId, int credits) {
        requirePositive(credits);
        int balance = post(centerId, "TOPUP", credits, "topup:" + orderId, "topup_order", orderId.toString(), null, null).balanceAfter();
        // Cùng transaction (dòng centers đang bị khoá): nạp đủ mức tối thiểu thì mở lại tạo mã ngay. Gỡ khoá là việc phụ,
        // cộng tiền đã thu là việc chính: chạy trong savepoint, lỗi thì chỉ phần gỡ khoá rollback (kể cả lỗi SQL, vốn làm
        // hỏng cả transaction nếu không có savepoint) và job hằng ngày gỡ sau.
        try {
            inSavepoint(() -> minTopup.afterTopup(centerId));
        } catch (RuntimeException e) {
            log.error("Không gỡ được khoá tạo mã sau khi nạp cho trung tâm {}, job hằng ngày sẽ gỡ: {}", centerId,
                    e.getClass().getSimpleName());
        }
        return balance;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int chargeReadAloud(UUID centerId, UUID orderId, int credits, String courseTitle, UUID actorStaffId) {
        requirePositive(credits);
        return post(centerId, "AI_VOICE", -credits, "ai-voice:" + orderId, "read_aloud_order", orderId.toString(), actorStaffId, courseTitle).balanceAfter();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int refundReadAloud(UUID centerId, UUID orderId, int credits, String courseTitle) {
        requirePositive(credits);
        return post(centerId, "AI_VOICE_REFUND", credits, "ai-voice-refund:" + orderId, "read_aloud_order", orderId.toString(), null, courseTitle).balanceAfter();
    }

    /** Ghi chú của dòng sổ là thứ màn Ví hiện ở chỗ tên khoá: bài nghe chưa gắn khoá nào. */
    private static final String LISTENING_NOTE = "Bài nghe";

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int chargeListeningAudio(UUID centerId, UUID orderId, int credits, UUID actorStaffId) {
        requirePositive(credits);
        return post(centerId, "AI_VOICE", -credits, "ai-voice:" + orderId, "listening_audio_order", orderId.toString(), actorStaffId, LISTENING_NOTE).balanceAfter();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int refundListeningAudio(UUID centerId, UUID orderId, int credits) {
        requirePositive(credits);
        return post(centerId, "AI_VOICE_REFUND", credits, "ai-voice-refund:" + orderId, "listening_audio_order", orderId.toString(), null, LISTENING_NOTE).balanceAfter();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int chargeQuotaPack(UUID centerId, UUID purchaseId, QuotaPack pack, int credits, int quantity, UUID actorStaffId) {
        requirePositive(credits);
        return post(centerId, pack.name(), -credits, "quota-pack:" + purchaseId, "quota_purchase", purchaseId.toString(), actorStaffId, String.valueOf(quantity)).balanceAfter();
    }

    /**
     * Chạy {@code work} trong một savepoint JDBC của transaction hiện tại: lỗi thì chỉ rollback về savepoint rồi ném lại.
     * Savepoint làm tay (không {@code PROPAGATION_NESTED}) vì JpaTransactionManager của app không hỗ trợ NESTED; connection
     * lấy bằng {@link DataSourceUtils} là connection của transaction, cũng là connection mà {@link JdbcClient} dùng.
     */
    private void inSavepoint(Runnable work) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            Savepoint savepoint = connection.setSavepoint();
            try {
                work.run();
            } catch (RuntimeException e) {
                connection.rollback(savepoint);
                throw e;
            }
            connection.releaseSavepoint(savepoint);
        } catch (SQLException e) {
            throw new IllegalStateException("Savepoint lỗi", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** Lỗi lập trình của module gọi, không phải lỗi người dùng: dòng sổ 0 credit vi phạm ck_credit_ledger_sign. */
    private static void requirePositive(int credits) {
        if (credits <= 0) {
            throw new IllegalArgumentException("credits phải > 0: " + credits);
        }
    }

    /**
     * Câu UPDATE duy nhất đổi {@code credit_balance}, rồi dòng sổ cùng transaction. Loại giao dịch mới dùng lại method
     * này, không viết câu UPDATE khác (AGENTS.md, mục "Sổ credit").
     */
    private Entry post(UUID centerId, String type, int delta, String key, String refType, String refId, UUID actorStaffId, String note) {
        // Một câu UPDATE vừa kiểm tra đủ số dư vừa đổi số dư, giữ khoá dòng tới hết transaction: không có khe hở
        // giữa "đọc số dư" và "ghi số dư" cho hai request trừ cùng lúc.
        Optional<Integer> balanceAfter = jdbc.sql("""
                        UPDATE centers SET credit_balance = credit_balance + :delta, updated_at = now()
                         WHERE id = :id AND kind = 'CENTER' AND credit_balance + :delta >= 0
                        RETURNING credit_balance""")
                .param("delta", delta)
                .param("id", centerId)
                .query(Integer.class)
                .optional();
        if (balanceAfter.isEmpty()) {
            boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM centers WHERE id = :id AND kind = 'CENTER')")
                    .param("id", centerId).query(Boolean.class).single();
            throw exists
                    ? new ApiException(HttpStatus.CONFLICT, "INSUFFICIENT_CREDIT", "Số dư không đủ để trừ.")
                    : new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm.");
        }
        Entry entry = jdbc.sql("""
                        INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, ref_type, ref_id, idempotency_key, actor_staff_id, note)
                        VALUES (:center, :type, :delta, :balance, :refType, :refId, :key, :actor, :note)
                        RETURNING id, center_id, entry_type, delta, balance_after, note, actor_staff_id, created_at""")
                .param("center", centerId)
                .param("type", type)
                .param("delta", delta)
                .param("balance", balanceAfter.get())
                .param("refType", refType)
                .param("refId", refId)
                .param("key", key)
                .param("actor", actorStaffId)
                .param("note", note)
                .query(LedgerService::mapEntry)
                .single();
        warnLow(entry);
        return entry;
    }

    /**
     * Báo chủ trung tâm đúng lúc số dư đi từ trên xuống dưới {@code notice.credit_low}: mỗi lần vượt ngưỡng một dòng (khoá theo dòng sổ),
     * đang ở dưới rồi thì trừ tiếp không báo nữa. Dòng centers đã bị khoá bởi câu UPDATE ở {@link #post}.
     */
    private void warnLow(Entry entry) {
        if (entry.delta() >= 0) {
            return;
        }
        int low = settings.getInt("notice.credit_low");
        if (entry.balanceAfter() < low && entry.balanceAfter() - entry.delta() >= low) {
            notices.toOwner(entry.centerId(), StaffInbox.Kind.CREDIT_LOW, Map.of("balance", entry.balanceAfter(), "threshold", low), "credit-low:" + entry.id());
        }
    }

    /** Lần gọi lặp cùng requestId: trả kết quả cũ, nhưng cùng requestId mà nội dung khác thì là lỗi của người gọi. */
    private Posted replay(Entry existing, UUID centerId, int delta) {
        if (!existing.centerId().equals(centerId) || existing.delta() != delta) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                    "requestId này đã được dùng cho một yêu cầu khác.");
        }
        return new Posted(existing, false);
    }

    private Optional<Entry> findByKey(String key) {
        return jdbc.sql("""
                        SELECT id, center_id, entry_type, delta, balance_after, note, actor_staff_id, created_at
                          FROM credit_ledger WHERE idempotency_key = :key""")
                .param("key", key)
                .query(LedgerService::mapEntry)
                .optional();
    }

    /** Số dư hiện tại, hoặc rỗng nếu không có trung tâm này (hoặc là trung tâm MOOV, không dùng credit). */
    Optional<Integer> balanceOf(UUID centerId) {
        return jdbc.sql("SELECT credit_balance FROM centers WHERE id = :id AND kind = 'CENTER'")
                .param("id", centerId).query(Integer.class).optional();
    }

    long count(UUID centerId) {
        return jdbc.sql("SELECT count(*) FROM credit_ledger WHERE center_id = :id").param("id", centerId).query(Long.class).single();
    }

    List<Entry> history(UUID centerId, int limit, long offset) {
        return jdbc.sql("""
                        SELECT id, center_id, entry_type, delta, balance_after, note, actor_staff_id, created_at
                          FROM credit_ledger WHERE center_id = :id ORDER BY id DESC LIMIT :limit OFFSET :offset""")
                .param("id", centerId).param("limit", limit).param("offset", offset)
                .query(LedgerService::mapEntry)
                .list();
    }

    private static Entry mapEntry(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Entry(rs.getLong("id"), rs.getObject("center_id", UUID.class), rs.getString("entry_type"), rs.getInt("delta"),
                rs.getInt("balance_after"), rs.getString("note"), rs.getObject("actor_staff_id", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
