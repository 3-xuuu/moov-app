package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Dọn bảng AI (B18), mỗi 5 phút:
 * <ul>
 *   <li>Lượt PENDING bị bỏ dở quá {@code ai.pending_timeout_minutes} (app chết giữa lúc trừ credit và ghi kết quả) thì đánh dấu FAILED và hoàn credit: không có
 *       credit nào bị trừ mà không có kết quả.</li>
 *   <li>Xoá khoá IP đã hết hạn, và nhật ký quá {@code ai.log_keep_days} ngày (số lượt miễn phí đã dùng được giữ lại ở {@code ai_free_turns_archive}).</li>
 * </ul>
 * Một transaction giữ {@code pg_try_advisory_xact_lock}: hai instance api chạy cùng lúc thì chỉ một bên làm. Mỗi lượt hoàn bằng câu UPDATE có điều kiện
 * {@code status = 'PENDING'}, nên lượt vừa kịp ghi DONE ở request thật không bị hoàn nhầm.
 */
@Component
class AiMaintenance {

    private static final Logger log = LoggerFactory.getLogger(AiMaintenance.class);
    static final int BATCH = 200;
    /** Khoá advisory của job (chữ "AIMT"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x41494D54L;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AiPipeline pipeline;
    private final PlatformSettings settings;
    private final ListeningAudioService listening;

    AiMaintenance(JdbcClient jdbc, TransactionTemplate tx, AiPipeline pipeline, PlatformSettings settings, ListeningAudioService listening) {
        this.listening = listening;
        this.jdbc = jdbc;
        this.tx = tx;
        this.pipeline = pipeline;
        this.settings = settings;
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT2M")
    void scheduled() {
        try {
            listening.refundStale(null);
            int[] done = runOnce();
            if (done[0] + done[1] > 0) {
                log.info("Dọn AI: hoàn {} lượt bỏ dở, xoá {} dòng nhật ký và khoá IP", done[0], done[1]);
            }
        } catch (RuntimeException e) {
            log.warn("Dọn AI lỗi", e);
        }
    }

    /** @return {số lượt PENDING đã hoàn, số dòng đã xoá} */
    int[] runOnce() {
        int[] result = tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single())) {
                return new int[]{0, 0};
            }
            record Stale(UUID id, UUID requestId, UUID studentId, UUID centerId) {
            }
            List<Stale> stale = jdbc.sql("""
                            SELECT id, request_id, student_id, center_id FROM ai_requests
                             WHERE status = 'PENDING' AND created_at < now() - make_interval(mins => :minutes)
                             ORDER BY created_at LIMIT :batch""")
                    .param("minutes", settings.getInt("ai.pending_timeout_minutes")).param("batch", BATCH)
                    .query((rs, i) -> new Stale(rs.getObject("id", UUID.class), rs.getObject("request_id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class)))
                    .list();
            for (Stale row : stale) {
                pipeline.refundFailed(row.studentId(), row.centerId(), row.requestId(), row.id(), "TIMEOUT");
            }
            int deleted = jdbc.sql("DELETE FROM ai_ip_blocks WHERE blocked_until < now()").update();
            // Lượt miễn phí đã dùng phải còn đếm được sau khi dòng nhật ký bị xoá (tổng theo mã tính từ trước tới nay): cộng vào bảng chỉ có con số, cùng một câu.
            deleted += jdbc.sql("""
                            WITH gone AS (
                                DELETE FROM ai_requests WHERE id IN (
                                    SELECT id FROM ai_requests WHERE created_at < now() - make_interval(days => :days) AND status <> 'PENDING' LIMIT :batch)
                                RETURNING student_id, feature, status, free_turns),
                            kept AS (
                                INSERT INTO ai_free_turns_archive AS a (student_id, feature, turns)
                                SELECT student_id, feature, sum(free_turns) FROM gone WHERE status = 'DONE' AND free_turns > 0 GROUP BY student_id, feature
                                ON CONFLICT (student_id, feature) DO UPDATE SET turns = a.turns + EXCLUDED.turns)
                            SELECT count(*) FROM gone""")
                    .param("days", settings.getInt("ai.log_keep_days")).param("batch", BATCH * 25).query(Integer.class).single();
            // Job sinh bài đã xong (hay hỏng) quá hạn: bản nháp chưa lưu mất theo (B19).
            deleted += jdbc.sql("DELETE FROM ai_studio_jobs WHERE status IN ('DONE', 'FAILED') AND finished_at < now() - make_interval(days => :days)")
                    .param("days", settings.getInt("ai.studio_job_keep_days")).update();
            // Chữ nguồn của dàn bài chỉ giữ cho bước sinh bài (B19b), của job còn bài lỗi cho lần sinh lại: giáo viên không làm tiếp trong một ngày thì xoá, không để tài liệu của trung tâm nằm lại tới khi job hết hạn.
            jdbc.sql("UPDATE ai_studio_jobs SET source_text = NULL WHERE kind IN ('OUTLINE', 'GENERATE', 'COURSE', 'EXAM') AND source_text IS NOT NULL AND finished_at < now() - interval '1 day'").update();
            // Chữ từng file chờ đọc ảnh (job hỏng trước bước đó): cùng hạn với chữ nguồn.
            jdbc.sql("UPDATE ai_studio_jobs SET params = params - 'imageSources' WHERE jsonb_exists(params, 'imageSources') AND finished_at < now() - interval '1 day'").update();
            // Chủ đề AI gợi ý khi không soạn được bài cũng là chữ rút từ tài liệu: không giữ lâu hơn chữ nguồn. Ở job GENERATE, `topic` của bài chỉ có khi giáo viên chọn một gợi ý nên xoá cùng;
            // ở job COURSE nó là chủ đề của dàn bài, giữ như cả dàn bài.
            jdbc.sql("""
                            UPDATE ai_studio_jobs
                               SET result = jsonb_set(result, '{items}', (SELECT jsonb_agg(entry.item - 'suggestedTopics' - (CASE WHEN kind = 'GENERATE' THEN 'topic' ELSE 'suggestedTopics' END) ORDER BY entry.position)
                                                                            FROM jsonb_array_elements(result->'items') WITH ORDINALITY AS entry(item, position)))
                             WHERE kind IN ('GENERATE', 'COURSE', 'EXAM') AND finished_at < now() - interval '1 day'
                               AND (jsonb_path_exists(result, '$.items[*].suggestedTopics') OR kind = 'GENERATE' AND jsonb_path_exists(result, '$.items[*].topic'))""").update();
            // Tra từ: chữ em chọn và bản dịch chỉ giữ để gửi lại cùng mã khi mạng lỗi (V152).
            jdbc.sql("""
                            UPDATE ai_requests SET result = result - 'view'
                             WHERE feature = 'LOOKUP' AND jsonb_exists(result, 'view') AND finished_at < now() - interval '10 minutes'""").update();
            return new int[]{stale.size(), deleted};
        });
        return result == null ? new int[]{0, 0} : result;
    }
}
