package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.StudioDrafts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Worker sinh bài (B19), cùng khuôn {@code ExportProcessor}: nhận MỘT job một lần bằng {@code FOR UPDATE SKIP LOCKED}, gia hạn khoá sau mỗi bài, thử lại tối đa
 * {@value #MAX_ATTEMPTS} lần (chờ 2, 4 phút), job RUNNING mà khoá hết hạn thì nhận lại. Lời gọi AI (tới 60 giây) nằm NGOÀI transaction DB.
 *
 * <p>MỘT lần gọi AI cho MỖI bài, kết quả ghi vào {@code result} ngay từng bài: lần thử lại chỉ gọi tiếp các bài chưa xong nên không trả tiền AI hai lần. Mỗi bản nháp
 * qua {@code ActivityCodec} ({@link StudioDrafts#normalize}); bài sai định dạng bị bỏ và báo {@code INVALID_OUTPUT}. Còn ít nhất một bài thì job DONE (kèm danh sách bài hỏng);
 * mọi bài hỏng thì thử lại, trừ khi lỗi không thay đổi được khi thử lại (loại chưa hỗ trợ, thiếu cấu hình).</p>
 */
@Component
class StudioJobProcessor {

    private static final Logger log = LoggerFactory.getLogger(StudioJobProcessor.class);

    static final int MAX_ATTEMPTS = 3;
    /** Lỗi thử lại không đổi được gì. */
    private static final Set<String> PERMANENT = Set.of("ACTIVITY_TYPE_NOT_SUPPORTED", "INVALID_REQUEST", "NOT_CONFIGURED", "AI_OFF", "NO_CREDIT");

    private record Claimed(UUID id, String params, String source, String result, int attempts) {
    }

    /** Khoá của job đã hết hạn và lần nhận khác đã tiếp quản. */
    private static final class LostClaim extends RuntimeException {
        LostClaim() {
            super("lost claim", null, false, false);
        }
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final AiGateway gateway;
    private final StudioDrafts drafts;

    StudioJobProcessor(JdbcClient jdbc, ObjectMapper json, AiGateway gateway, StudioDrafts drafts) {
        this.jdbc = jdbc;
        this.json = json;
        this.gateway = gateway;
        this.drafts = drafts;
    }

    /** @return true nếu đã nhận và xử lý một job (thành công hay không) */
    boolean runOnce() {
        failPoisonJobs();
        Optional<Claimed> claimed = claim();
        if (claimed.isEmpty()) {
            return false;
        }
        Claimed job = claimed.get();
        try {
            run(job);
        } catch (LostClaim e) {
            log.warn("Job AI {} đã bị nhận lại ở lần khác, bỏ lần {}", job.id(), job.attempts());
        } catch (RuntimeException e) {
            // Chỉ id job và LOẠI lỗi: thông báo lỗi có thể trích nội dung nguồn của trung tâm.
            log.warn("Job AI {} lỗi (lần {}): {}", job.id(), job.attempts(), e.getClass().getSimpleName());
            retryOrFail(job, "FAILED", e.getClass().getSimpleName(), false);
        }
        return true;
    }

    private void run(Claimed job) {
        JsonNode params = parse(job.params());
        ObjectNode result = (ObjectNode) parse(job.result());
        int done = 0;
        boolean permanent = true;
        String lastCode = "FAILED";
        for (JsonNode node : result.path("items")) {
            ObjectNode item = (ObjectNode) node;
            if ("DONE".equals(item.path("status").asText())) {
                done++;
                continue;
            }
            AiGateway.GeneratedActivity activity = null;
            String error = null;
            try {
                // Sau mỗi bài đã ghi kết quả + gia hạn khoá; lời gọi AI không giữ transaction.
                activity = gateway.generateActivity(UUID.randomUUID(), input(params, item.path("type").asText(), job.source()));
            } catch (AiGatewayException e) {
                error = e.code();
            } catch (RuntimeException e) {
                // Lỗi bất ngờ ở MỘT bài không được làm mất các bài đã xong (và đã trả tiền): đánh dấu bài này hỏng, job vẫn đi tiếp.
                log.warn("Job AI {} bài {} lỗi: {}", job.id(), item.path("index").asInt(), e.getClass().getSimpleName());
                error = "FAILED";
            }
            if (activity != null) {
                Optional<JsonNode> content = drafts.normalize(activity.type(), activity.content());
                if (content.isEmpty() || !activity.type().equals(item.path("type").asText())) {
                    error = "INVALID_OUTPUT";
                } else {
                    // Bản nháp phải lưu được bằng activities/batch (title 1-200 ký tự, points 0-1000, section tối đa 60): một bài vượt trần làm hỏng cả lô.
                    String title = activity.title().strip();
                    title = title.isEmpty() ? "Bài " + activity.type() : title.length() > 200 ? title.substring(0, 200).strip() : title;
                    ObjectNode saved = json.createObjectNode().put("type", activity.type()).put("title", title);
                    if (activity.points() == null || activity.points() < 0 || activity.points() > 1000) {
                        saved.putNull("points");
                    } else {
                        saved.put("points", activity.points());
                    }
                    if (activity.section() == null || activity.section().isBlank() || activity.section().length() > 60) {
                        saved.putNull("section");
                    } else {
                        saved.put("section", activity.section());
                    }
                    saved.set("content", content.get());
                    item.put("status", "DONE").remove("errorCode");
                    item.set("activity", saved);
                    done++;
                }
            }
            if (error != null) {
                item.put("status", "FAILED").put("errorCode", error);
                lastCode = error;
                permanent &= PERMANENT.contains(error);
            }
            save(job, result);
        }
        if (done > 0) {
            finish(job, result, "DONE", null);
        } else {
            retryOrFail(job, lastCode, lastCode, permanent);
        }
    }

    private AiGateway.ActivityDraftInput input(JsonNode p, String type, String source) {
        return new AiGateway.ActivityDraftInput(type, p.path("lessonKind").asText("STANDARD"), text(p, "subject"), text(p, "level"),
                p.path("learnerAge").isInt() ? p.path("learnerAge").asInt() : null, p.path("instructionLanguage").asText("en"), p.path("contentLanguage").asText("en"),
                text(p, "topic"), text(p, "objective"), source, text(p, "instructions"), p.path("points").isInt() ? p.path("points").asInt() : null, text(p, "section"));
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).isTextual() ? node.path(field).asText() : null;
    }

    /** Ghi tiến độ và gia hạn khoá 10 phút; 0 dòng nghĩa là lần nhận này không còn là của mình: dừng ngay, đừng gọi AI (tốn tiền) tiếp. */
    private void save(Claimed job, ObjectNode result) {
        int updated = jdbc.sql("""
                        UPDATE ai_studio_jobs SET result = CAST(:result AS jsonb), locked_until = now() + interval '10 minutes'
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("result", result.toString()).param("id", job.id()).param("attempts", job.attempts()).update();
        if (updated == 0) {
            throw new LostClaim();
        }
    }

    private void finish(Claimed job, ObjectNode result, String status, String errorCode) {
        int updated = jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = :status, result = CAST(:result AS jsonb), error_code = :code, last_error = NULL, source_text = NULL, locked_until = NULL, finished_at = now()
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("status", status).param("result", result.toString()).param("code", errorCode).param("id", job.id()).param("attempts", job.attempts()).update();
        if (updated == 0) {
            throw new LostClaim();
        }
    }

    /** Lần thứ n lỗi thì chờ 2^n phút rồi thử lại; quá {@link #MAX_ATTEMPTS} lần (hoặc lỗi không thử lại được) thì FAILED. Giữ nguyên tiến độ từng bài. */
    private void retryOrFail(Claimed job, String errorCode, String detail, boolean permanent) {
        boolean giveUp = permanent || job.attempts() >= MAX_ATTEMPTS;
        jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = :status, locked_until = NULL, last_error = :detail, error_code = :code, next_attempt_at = now() + make_interval(mins => :wait),
                               source_text = CASE WHEN :giveUp THEN NULL ELSE source_text END, finished_at = CASE WHEN :giveUp THEN now() END
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("status", giveUp ? "FAILED" : "PENDING").param("detail", detail.length() > 500 ? detail.substring(0, 500) : detail).param("code", giveUp ? errorCode : null)
                .param("wait", 1 << job.attempts()).param("giveUp", giveUp).param("id", job.id()).param("attempts", job.attempts()).update();
    }

    /** Job RUNNING mà khoá hết hạn và đã đủ số lần: worker chết giữa chừng. FAILED thay vì nhận lại mãi (nó còn giữ chỗ của trung tâm ở {@code ux_ai_studio_jobs_active}). */
    private void failPoisonJobs() {
        jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = 'FAILED', error_code = 'FAILED', last_error = 'WorkerStopped', source_text = NULL, locked_until = NULL, finished_at = now()
                         WHERE status = 'RUNNING' AND locked_until < now() AND attempts >= :max""")
                .param("max", MAX_ATTEMPTS).update();
    }

    private Optional<Claimed> claim() {
        return jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = 'RUNNING', attempts = attempts + 1, locked_until = now() + interval '10 minutes'
                         WHERE id = (SELECT id FROM ai_studio_jobs
                                      WHERE (status = 'PENDING' AND next_attempt_at <= now())
                                         OR (status = 'RUNNING' AND locked_until < now())
                                      ORDER BY created_at
                                      LIMIT 1
                                      FOR UPDATE SKIP LOCKED)
                        RETURNING id, params::text AS params, source_text, result::text AS result, attempts""")
                .query((rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getString("params"), rs.getString("source_text"), rs.getString("result"), rs.getInt("attempts")))
                .optional();
    }

    private JsonNode parse(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON của job AI hỏng", e);
        }
    }
}
