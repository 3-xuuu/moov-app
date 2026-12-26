package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.credit.CreditLedger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Tiền của Giọng đọc AI (V147): giá, ký tự dư của trung tâm và đơn tạo giọng. Chỉ nơi này ghi {@code read_aloud_orders} và {@code read_aloud_balances}. Đơn âm thanh bài nghe có bảng riêng
 * ({@code ListeningAudioService}) nhưng dùng cùng giá và cùng ký tự dư.
 *
 * <p>Một đơn đi qua hai bước. {@link #open} (cùng transaction với việc xếp job): lấy {@code leftover_used} từ ký tự dư và trừ {@code credits} của trung tâm. {@link #settleFinished} khi job của đơn
 * kết thúc dù theo đường nào (xong, lỗi, bị dừng, worker chết): cộng phần làm tròn và phần không dựng được vào ký tự dư, hoặc hoàn credit nếu không dựng được chữ nào. Phần làm tròn cố ý KHÔNG
 * được cộng ngay ở {@link #open}: nó có thể bị tiêu ở đơn khác trước khi đơn này hỏng và phải hoàn.</p>
 */
@Service
class ReadAloudOrders {

    private static final Logger log = LoggerFactory.getLogger(ReadAloudOrders.class);
    private static final int BATCH = 50;

    /**
     * Giá của {@code chars} ký tự.
     *
     * @param leftoverUsed ký tự dư được dùng; @param credits credit phải trả; @param leftoverAfter ký tự dư của trung tâm khi đơn xong trọn vẹn
     */
    record Price(int chars, int charsPerCredit, int leftoverUsed, int credits, long leftoverAfter) {

        static Price of(int chars, long leftover, int charsPerCredit) {
            int used = (int) Math.min(chars, leftover);
            int credits = Math.ceilDiv(chars - used, charsPerCredit);
            return new Price(chars, charsPerCredit, used, credits, leftover - used + rounding(chars, used, credits, charsPerCredit));
        }

        /** Phần đã trả dư ra do làm tròn lên theo credit. */
        private static long rounding(int chars, int used, int credits, int charsPerCredit) {
            return (long) credits * charsPerCredit - (chars - used);
        }
    }

    /** Đơn gần nhất của khoá, cho Studio. */
    record VoiceOrder(String status, boolean renew, int credits, int creditsRefunded, int chars, int charsCreated, int leftoverReturned, Instant createdAt) {
    }

    record Existing(UUID courseId, boolean renew) {
    }

    /** Đơn vừa kết thúc: người xếp việc xem khoá đã có bản xuất bản mới hơn chưa. */
    record Settled(UUID centerId, UUID courseId, UUID versionId, UUID staffId) {
    }

    private final JdbcClient jdbc;
    private final CreditLedger ledger;
    private final CourseCatalog courses;
    private final TransactionTemplate tx;

    ReadAloudOrders(JdbcClient jdbc, CreditLedger ledger, CourseCatalog courses, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.courses = courses;
        this.tx = tx;
    }

    long leftover(UUID centerId) {
        return jdbc.sql("SELECT leftover_chars FROM read_aloud_balances WHERE center_id = :center").param("center", centerId).query(Long.class).optional().orElse(0L);
    }

    /** Đơn âm thanh bài nghe ({@code ListeningAudioService}) lấy và trả ký tự dư qua đây: chỉ lớp này ghi {@code read_aloud_balances}. Người gọi đã khoá dòng {@code centers} khi lấy. */
    @Transactional(propagation = Propagation.MANDATORY)
    void useLeftover(UUID centerId, long chars) {
        if (chars > 0) {
            addLeftover(centerId, -chars);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void returnLeftover(UUID centerId, long chars) {
        if (chars > 0) {
            addLeftover(centerId, chars);
        }
    }

    Optional<Existing> byRequest(UUID centerId, UUID requestId) {
        return jdbc.sql("SELECT course_id, renew FROM read_aloud_orders WHERE center_id = :center AND request_id = :request").param("center", centerId).param("request", requestId)
                .query((rs, i) -> new Existing(rs.getObject("course_id", UUID.class), rs.getBoolean("renew"))).optional();
    }

    Optional<VoiceOrder> latest(UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT status, renew, credits, credits_refunded, chars, chars_created, leftover_returned, created_at FROM read_aloud_orders
                         WHERE course_id = :course AND center_id = :center ORDER BY created_at DESC LIMIT 1""")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> new VoiceOrder(rs.getString("status"), rs.getBoolean("renew"), rs.getInt("credits"), rs.getInt("credits_refunded"), rs.getInt("chars"), rs.getInt("chars_created"),
                        rs.getInt("leftover_returned"), rs.getTimestamp("created_at").toInstant())).optional();
    }

    /**
     * Ghi đơn và thu tiền, trong transaction của người gọi. Người gọi đã khoá dòng {@code centers} TRƯỚC khi đọc {@link #leftover} và tính {@code price}, nên hai đơn song song của một trung tâm
     * không cùng tiêu một phần ký tự dư.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code INSUFFICIENT_CREDIT}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void open(UUID orderId, UUID centerId, UUID courseId, UUID versionId, UUID jobId, UUID requestId, UUID staffId, List<String> languages, boolean renew, Price price) {
        jdbc.sql("""
                        INSERT INTO read_aloud_orders (id, center_id, course_id, version_id, job_id, request_id, confirmed_by, languages, renew, chars, chars_per_credit, credits, leftover_used)
                        VALUES (:id, :center, :course, :version, :job, :request, :staff, CAST(:languages AS varchar[]), :renew, :chars, :rate, :credits, :used)""")
                .param("id", orderId).param("center", centerId).param("course", courseId).param("version", versionId).param("job", jobId).param("request", requestId).param("staff", staffId)
                .param("languages", "{" + String.join(",", languages) + "}").param("renew", renew).param("chars", price.chars()).param("rate", price.charsPerCredit()).param("credits", price.credits())
                .param("used", price.leftoverUsed()).update();
        if (price.leftoverUsed() > 0) {
            addLeftover(centerId, -price.leftoverUsed());
        }
        if (price.credits() > 0) {
            ledger.chargeReadAloud(centerId, orderId, price.credits(), title(courseId), staffId);
        }
    }

    /** Kết toán mọi đơn mà job đã kết thúc. Một đơn lỗi (chỉ log loại lỗi) không chặn đơn khác và được thử lại ở lượt sau. */
    List<Settled> settleFinished() {
        List<UUID> ids = jdbc.sql("""
                        SELECT o.id FROM read_aloud_orders o LEFT JOIN ai_studio_jobs j ON j.id = o.job_id
                         WHERE o.status = 'PENDING' AND (j.id IS NULL OR j.status IN ('DONE', 'FAILED')) ORDER BY o.created_at LIMIT :batch""")
                .param("batch", BATCH).query(UUID.class).list();
        List<Settled> settled = new ArrayList<>();
        for (UUID id : ids) {
            try {
                Settled done = tx.execute(status -> settle(id));
                if (done != null) {
                    settled.add(done);
                }
            } catch (RuntimeException e) {
                log.error("Không kết toán được đơn giọng đọc {}, sẽ thử lại: {}", id, e.getClass().getSimpleName());
            }
        }
        return settled;
    }

    private Settled settle(UUID id) {
        record Row(UUID centerId, UUID courseId, UUID versionId, UUID staffId, int chars, int rate, int credits, int used, int created) {
        }
        // Khoá dòng đơn: hai worker cùng thấy đơn này thì bên sau đợi rồi thấy nó không còn PENDING.
        Row row = jdbc.sql("""
                        SELECT o.center_id, o.course_id, o.version_id, o.confirmed_by, o.chars, o.chars_per_credit, o.credits, o.leftover_used,
                               LEAST(o.chars, COALESCE((j.result ->> 'createdChars')::bigint, 0)) AS created
                          FROM read_aloud_orders o LEFT JOIN ai_studio_jobs j ON j.id = o.job_id
                         WHERE o.id = :id AND o.status = 'PENDING' FOR UPDATE OF o""")
                .param("id", id)
                .query((rs, i) -> new Row(rs.getObject("center_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getObject("version_id", UUID.class), rs.getObject("confirmed_by", UUID.class),
                        rs.getInt("chars"), rs.getInt("chars_per_credit"), rs.getInt("credits"), rs.getInt("leftover_used"), rs.getInt("created"))).optional().orElse(null);
        if (row == null) {
            return null;
        }
        boolean nothing = row.created() == 0;
        int refunded = nothing ? row.credits() : 0;
        long returned = nothing ? row.used() : Price.rounding(row.chars(), row.used(), row.credits(), row.rate()) + row.chars() - row.created();
        jdbc.sql("""
                        UPDATE read_aloud_orders SET status = :status, chars_created = :created, credits_refunded = :refunded, leftover_returned = :returned, settled_at = now() WHERE id = :id""")
                .param("status", nothing ? "REFUNDED" : "DONE").param("created", row.created()).param("refunded", refunded).param("returned", returned).param("id", id).update();
        if (refunded > 0) {
            ledger.refundReadAloud(row.centerId(), id, refunded, title(row.courseId()));
        }
        if (returned > 0) {
            addLeftover(row.centerId(), returned);
        }
        return new Settled(row.centerId(), row.courseId(), row.versionId(), row.staffId());
    }

    /** Cộng hay trừ bằng MỘT câu; trừ quá số đang có thì {@code ck_read_aloud_balances_leftover} chặn và cả transaction rollback. */
    private void addLeftover(UUID centerId, long delta) {
        jdbc.sql("INSERT INTO read_aloud_balances (center_id) VALUES (:center) ON CONFLICT DO NOTHING").param("center", centerId).update();
        jdbc.sql("UPDATE read_aloud_balances SET leftover_chars = leftover_chars + :delta, updated_at = now() WHERE center_id = :center").param("delta", delta).param("center", centerId).update();
    }

    private String title(UUID courseId) {
        return courses.titles(List.of(courseId)).getOrDefault(courseId, "");
    }
}
