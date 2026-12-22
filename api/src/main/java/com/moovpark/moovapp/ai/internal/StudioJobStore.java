package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.quota.AiRunKind;
import com.moovpark.moovapp.quota.CenterQuotas;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Phần dùng chung của mọi worker job AI ở Studio ({@link StudioJobProcessor} sinh bài, {@link CourseJobRunner} dàn bài, tạo cả khoá, dịch khoá): nhận job bằng
 * {@code FOR UPDATE SKIP LOCKED}, ghi tiến độ kèm gia hạn khoá, kết thúc, thử lại (chờ 2, 4 phút, tối đa {@value #MAX_ATTEMPTS} lần) và dọn job RUNNING mà worker đã chết. Mọi câu UPDATE kèm
 * {@code attempts} để lần nhận cũ không ghi đè lần nhận mới.
 */
@Component
class StudioJobStore {

    static final int MAX_ATTEMPTS = 3;
    /** Lỗi thử lại không đổi được gì. */
    static final Set<String> PERMANENT = Set.of("ACTIVITY_TYPE_NOT_SUPPORTED", "INVALID_REQUEST", "NOT_CONFIGURED", "AI_OFF", "NO_CREDIT", "COURSE_OUTLINE_TOO_LARGE", "SOURCE_UNSUITABLE", "SOURCE_NO_CONTENT");

    record Claimed(UUID id, String kind, UUID centerId, UUID requestedBy, String params, String source, String result, int attempts) {
    }

    /** Khoá của job đã hết hạn và lần nhận khác đã tiếp quản. */
    static final class LostClaim extends RuntimeException {
        LostClaim() {
            super("lost claim", null, false, false);
        }
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final CenterQuotas quotas;

    StudioJobStore(JdbcClient jdbc, ObjectMapper json, CenterQuotas quotas) {
        this.quotas = quotas;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Ghi tiến độ và gia hạn khoá 10 phút; 0 dòng nghĩa là lần nhận này không còn là của mình: dừng ngay, đừng gọi AI (tốn tiền) tiếp. */
    void save(Claimed job, ObjectNode result) {
        int updated = jdbc.sql("""
                        UPDATE ai_studio_jobs SET result = CAST(:result AS jsonb), locked_until = now() + interval '10 minutes'
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("result", result.toString()).param("id", job.id()).param("attempts", job.attempts()).update();
        if (updated == 0) {
            throw new LostClaim();
        }
    }

    /** @param keepSource true giữ chữ nguồn (job OUTLINE: bước sinh bài cần nó; {@code AiMaintenance} xoá sau một ngày) */
    void finish(Claimed job, ObjectNode result, String status, String errorCode, boolean keepSource) {
        int updated = jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = :status, result = CAST(:result AS jsonb), error_code = :code, last_error = NULL,
                               source_text = CASE WHEN :keep THEN source_text END, locked_until = NULL, finished_at = now()
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("status", status).param("result", result.toString()).param("code", errorCode).param("keep", keepSource)
                .param("id", job.id()).param("attempts", job.attempts()).update();
        if (updated == 0) {
            throw new LostClaim();
        }
    }

    /** Lần thứ n lỗi thì chờ 2^n phút rồi thử lại; quá {@link #MAX_ATTEMPTS} lần (hoặc lỗi không thử lại được) thì FAILED. Giữ nguyên tiến độ từng bài. */
    void retryOrFail(Claimed job, String errorCode, String detail, boolean permanent) {
        boolean giveUp = permanent || job.attempts() >= MAX_ATTEMPTS;
        jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = :status, locked_until = NULL, last_error = :detail, error_code = :code, next_attempt_at = now() + make_interval(mins => :wait),
                               source_text = CASE WHEN :giveUp THEN NULL ELSE source_text END, finished_at = CASE WHEN :giveUp THEN now() END
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("status", giveUp ? "FAILED" : "PENDING").param("detail", detail.length() > 500 ? detail.substring(0, 500) : detail).param("code", giveUp ? errorCode : null)
                .param("wait", 1 << job.attempts()).param("giveUp", giveUp).param("id", job.id()).param("attempts", job.attempts()).update();
    }

    /**
     * Trả lượt AI mua thêm cho job hỏng hẳn. Trung tâm tự bấm Dừng ({@code CANCELLED}) khi job đã chạy thì không trả: các bài đã sinh đã tốn tiền AI; dừng lúc còn chờ thì trả. Quét theo trạng thái nên mọi đường tới FAILED
     * (lỗi, worker chết) đều được trả; hạ cờ cùng câu lệnh nên chỉ trả một lần.
     */
    @Transactional
    public void refundExtraRuns() {
        record Failed(UUID centerId, String kind) {
        }
        List<Failed> failed = jdbc.sql("""
                        UPDATE ai_studio_jobs SET extra_run = false
                         WHERE extra_run AND status = 'FAILED' AND (error_code IS DISTINCT FROM 'CANCELLED' OR attempts = 0) RETURNING center_id, kind""")
                .query((rs, i) -> new Failed(rs.getObject("center_id", UUID.class), rs.getString("kind"))).list();
        for (Failed job : failed) {
            quotas.refund(job.centerId(), "GENERATE".equals(job.kind()) || "OUTLINE".equals(job.kind()) ? AiRunKind.LESSON : AiRunKind.COURSE);
        }
    }

    /** Job RUNNING mà khoá hết hạn và đã đủ số lần: worker chết giữa chừng. FAILED thay vì nhận lại mãi (nó còn giữ chỗ của trung tâm ở {@code ux_ai_studio_jobs_active}). */
    void failPoisonJobs() {
        jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = 'FAILED', error_code = 'FAILED', last_error = 'WorkerStopped', source_text = NULL, locked_until = NULL, finished_at = now()
                         WHERE status = 'RUNNING' AND locked_until < now() AND attempts >= :max""")
                .param("max", MAX_ATTEMPTS).update();
    }

    /**
     * Trả job về hàng đợi để nhận tiếp ở lần sau, KHÔNG tính là một lần thử (job TTS lớn làm từng phần: {@link ReadAloudRunner}). {@code next_attempt_at = now()} nên job xếp SAU mọi job đã chờ
     * lâu hơn ({@link #claim} nhận theo {@code next_attempt_at}): một job nhiều phần không giữ worker duy nhất và các job khác (của mọi trung tâm) chen vào giữa các phần.
     */
    void requeue(Claimed job) {
        int updated = jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = 'PENDING', attempts = attempts - 1, locked_until = NULL, next_attempt_at = now()
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("id", job.id()).param("attempts", job.attempts()).update();
        if (updated == 0) {
            throw new LostClaim();
        }
    }

    /**
     * Nhận MỘT job. Theo {@code next_attempt_at} rồi {@code created_at} (không phải {@code created_at} thuần): job nhiều phần ({@link #requeue}) và job thử lại xếp theo lúc chúng sẵn sàng, nên
     * không job nào chặn mãi các job đến sau.
     */
    Optional<Claimed> claim() {
        return jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = 'RUNNING', attempts = attempts + 1, locked_until = now() + interval '10 minutes'
                         WHERE id = (SELECT id FROM ai_studio_jobs
                                      WHERE (status = 'PENDING' AND next_attempt_at <= now())
                                         OR (status = 'RUNNING' AND locked_until < now())
                                      ORDER BY next_attempt_at, created_at
                                      LIMIT 1
                                      FOR UPDATE SKIP LOCKED)
                        RETURNING id, kind, center_id, requested_by, params::text AS params, source_text, result::text AS result, attempts""")
                .query((rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getObject("center_id", UUID.class), rs.getObject("requested_by", UUID.class),
                        rs.getString("params"), rs.getString("source_text"), rs.getString("result"), rs.getInt("attempts")))
                .optional();
    }

    JsonNode parse(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON của job AI hỏng", e);
        }
    }
}
