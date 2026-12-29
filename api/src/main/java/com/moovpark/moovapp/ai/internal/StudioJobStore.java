package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.content.CourseCatalog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.quota.AiRunKind;
import com.moovpark.moovapp.quota.CenterQuotas;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    /** Ghi một bài hỏng kèm lý do và gợi ý của AI; thay toàn bộ thông tin lỗi của lượt trước. */
    static void recordFailure(ObjectNode item, String errorCode, FailureHelp help) {
        clearFailure(item);
        item.put("status", "FAILED").put("errorCode", errorCode);
        if (help.reason() == null) {
            return;
        }
        item.put("errorReason", help.reason());
        help.suggestedTypes().forEach(item.withArray("suggestedTypes")::add);
        help.suggestedTopics().forEach(item.withArray("suggestedTopics")::add);
    }

    static void clearFailure(ObjectNode item) {
        item.remove(List.of("errorCode", "errorDetail", "errorReason", "suggestedTypes", "suggestedTopics"));
    }

    /** Tự chạy lại job có đổi được kết quả của bài này không. {@code TYPE_FAILED}: ai-service đã tự làm lại trong lượt gọi, nên báo ngay để giáo viên đổi dạng thay vì chờ job quay vòng. */
    static boolean permanent(String errorCode, String reason) {
        return PERMANENT.contains(errorCode) || FailureHelp.TYPE_FAILED.equals(reason);
    }

    /** Số lần giáo viên sinh lại được MỘT bài lỗi: không tốn lượt nên phải có trần (mỗi lần là một lời gọi AI do Moov trả); 0 là tắt. */
    static final String ITEM_RETRIES_SETTING = "ai.studio_item_retries";
    /**
     * Trong {@code result}: {@code attempts} lúc bấm soạn lại. {@code attempts} KHÔNG về 0 vì nó là khoá của lần nhận ({@link #save}): về 0 thì worker cũ còn đang chờ AI ghi đè được lượt mới.
     * Số lần thử của lượt đang chạy là {@code attempts} trừ mốc này.
     */
    static final String ATTEMPT_BASE = "attemptBase";
    /**
     * Có trong {@code result} khi job đã xong được chạy lại cho các bài lỗi (giá trị là giờ bấm). Lượt đó hỏng hay bị dừng thì job về lại DONE với các bài đã xong, không thành FAILED:
     * các bài đó đã trả tiền và giáo viên đã thấy.
     */
    static final String RETRYING = "retrying";
    /** Trạng thái cuối của một job bị bỏ dở; dùng chung cho mọi câu UPDATE kết thúc job. */
    static final String ABANDONED_SET = """
            status = CASE WHEN jsonb_exists(result, 'retrying') THEN 'DONE' ELSE 'FAILED' END,
            source_text = CASE WHEN jsonb_exists(result, 'retrying') THEN source_text END,
            result = result - 'retrying', locked_until = NULL, finished_at = now()""";

    /**
     * Bài {@code item} của job đã xong còn sinh lại được không: chưa xong, còn lượt, job chưa áp dụng, và chữ nguồn (nếu job có) chưa bị {@code AiMaintenance} xoá. Job tạo trước khi có tính năng này
     * không ghi {@code params.sourced} nên không biết đã mất nguồn hay chưa: không sinh lại.
     */
    static boolean retryable(String status, JsonNode params, JsonNode result, boolean hasSource, JsonNode item, int maxRetries) {
        return "DONE".equals(status) && !result.hasNonNull("applied") && params.path("sourced").isBoolean() && (hasSource || !params.path("sourced").asBoolean())
                && !"DONE".equals(item.path("status").asText()) && item.path("retries").asInt(0) < maxRetries && !FailureHelp.HOPELESS.contains(item.path("errorReason").asText());
    }

    /** Mã lỗi hiển thị của một bài trong job đã xong; bài còn PENDING là lượt sinh lại bị dừng trước khi tới nó. */
    static String shownError(JsonNode item) {
        return "PENDING".equals(item.path("status").asText()) ? "RETRY_STOPPED" : item.path("errorCode").asText("FAILED");
    }

    /** Giờ bắt đầu lượt đang chạy: giờ bấm sinh lại, không thì giờ tạo job (đồng hồ "đã chạy" của web tính từ đây). */
    static java.time.Instant startedAt(JsonNode result, java.sql.Timestamp created) {
        return result.path(RETRYING).isTextual() ? java.time.Instant.parse(result.path(RETRYING).asText()) : created.toInstant();
    }

    /**
     * Tính MỘT lần soạn lại, ghi xuống TRƯỚC khi gọi AI: dừng rồi bấm lại không được gọi AI miễn phí mãi, còn bài chưa tới lượt thì không mất lượt.
     */
    void countRetry(Claimed job, ObjectNode result, ObjectNode item) {
        item.put("retries", item.path("retries").asInt(0) + 1);
        save(job, result);
    }

    /** Trả lại lần soạn lại vừa tính: ai-service không có mặt nên bài chưa được soạn. Người gọi ghi {@code result} sau đó. */
    static void refundRetry(ObjectNode item) {
        item.put("retries", Math.max(0, item.path("retries").asInt(0) - 1));
    }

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
    private final StaffNotices notices;
    private final CourseCatalog courses;
    private final PlatformSettings settings;

    StudioJobStore(JdbcClient jdbc, ObjectMapper json, CenterQuotas quotas, StaffNotices notices, CourseCatalog courses, PlatformSettings settings) {
        this.quotas = quotas;
        this.notices = notices;
        this.courses = courses;
        this.settings = settings;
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

    /** Có trong {@code result} khi job đã chạy ít nhất một đợt ({@link #nextSlice}): dừng nó lúc đang chờ đợt kế thì không trả lượt mua thêm. */
    static final String SLICED = "sliced";

    /** Vị trí đợt kế bắt đầu; không có thì từ đầu. */
    static final String CURSOR = "cursor";

    /**
     * Xong một đợt của job lớn: ghi tiến độ, nhớ chỗ làm tiếp và trả job về hàng đợi để job khác chen vào. Số lần thử tính lại từ đầu, không thì vài lần deploy
     * trong lúc một job dài đang chạy là đủ làm nó hỏng.
     */
    @Transactional
    void nextSlice(Claimed job, ObjectNode result, int cursor) {
        result.put(CURSOR, cursor).put(SLICED, true).put(ATTEMPT_BASE, job.attempts() - 1);
        save(job, result);
        requeue(job);
    }

    /** Cột của {@link Ended}, cho {@code RETURNING} của mọi câu đưa job về trạng thái cuối. */
    private static final String ENDED = " RETURNING id, center_id, requested_by, kind, course_id, lesson_id, status, error_code, created_at, finished_at,"
            + " (SELECT count(*) FROM jsonb_array_elements(CASE WHEN jsonb_typeof(result -> 'items') = 'array' THEN result -> 'items' ELSE '[]' END) AS t(e) WHERE e ->> 'status' IN ('FAILED', 'PENDING')) AS failed_items";

    /** Job vừa về trạng thái cuối, đủ để báo người bấm. */
    private record Ended(UUID id, UUID centerId, UUID requestedBy, String kind, UUID courseId, UUID lessonId, String status, String errorCode, Instant createdAt, Instant finishedAt,
                         int failedItems) {
    }

    private static Ended ended(ResultSet rs, int row) throws SQLException {
        return new Ended(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("requested_by", UUID.class), rs.getString("kind"),
                rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class), rs.getString("status"), rs.getString("error_code"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getObject("finished_at", OffsetDateTime.class).toInstant(), rs.getInt("failed_items"));
    }

    /**
     * Chuông cho người bấm chạy job (Nhóm 17), cùng transaction với việc kết thúc job. Xong: chỉ khi lượt chạy (từ lúc bấm, hay lúc bấm soạn lại) dài hơn
     * {@code notice.ai_job_min_seconds}, người còn đang nhìn màn hình thì không cần chuông. Lỗi: báo kèm mã lỗi; tự bấm Dừng thì không báo.
     * Khoá chống trùng có giờ kết thúc: mỗi lượt soạn lại kết thúc là một sự kiện mới, phải báo lại.
     *
     * @param retryStartedAt giờ bấm soạn lại của lượt này ({@code result.retrying}), null nếu là lượt đầu
     */
    private void announce(Ended job, Instant retryStartedAt) {
        notices.quietly(() -> ring(job, retryStartedAt));
    }

    private void ring(Ended job, Instant retryStartedAt) {
        boolean failed = "FAILED".equals(job.status());
        if (failed && "CANCELLED".equals(job.errorCode())) {
            return;
        }
        Instant started = retryStartedAt == null ? job.createdAt() : retryStartedAt;
        if (!failed && Duration.between(started, job.finishedAt()).toSeconds() < settings.getInt("notice.ai_job_min_seconds")) {
            return;
        }
        Map<String, Object> params = params(job.id(), job.kind(), job.courseId());
        if (job.lessonId() != null) {
            params.put("lessonId", job.lessonId());
        }
        if (failed) {
            params.put("errorCode", job.errorCode() == null ? "FAILED" : job.errorCode());
        } else if (job.failedItems() > 0) {
            // Job "xong" vẫn có thể còn bài hỏng (cả lượt soạn lại hỏng hết cũng về DONE): nói rõ để không báo tin vui sai.
            params.put("failedItems", job.failedItems());
        }
        notices.toPerson(job.centerId(), job.requestedBy(), failed ? StaffInbox.Kind.AI_JOB_FAILED : StaffInbox.Kind.AI_JOB_DONE, params,
                "ai-job:" + job.id() + ":" + job.finishedAt().toEpochMilli());
    }

    private Map<String, Object> params(UUID jobId, String kind, UUID courseId) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("jobId", jobId);
        params.put("jobKind", kind);
        if (courseId != null) {
            params.put("courseId", courseId);
            String title = courses.titles(List.of(courseId)).get(courseId);
            if (title != null) {
                params.put("courseTitle", title);
            }
        }
        return params;
    }

    /** Job được tạo ra đã hỏng ngay (hết hạn mức ngày của giọng đọc): không qua worker nên báo riêng. Gọi trong transaction tạo job. */
    void announceRejected(UUID jobId, UUID centerId, UUID requestedBy, String kind, UUID courseId, String errorCode) {
        notices.quietly(() -> {
            Map<String, Object> params = params(jobId, kind, courseId);
            params.put("errorCode", errorCode);
            notices.toPerson(centerId, requestedBy, StaffInbox.Kind.AI_JOB_FAILED, params, "ai-job:" + jobId);
        });
    }

    private Instant retryStartedAt(Claimed job) {
        JsonNode retrying = job.result() == null ? null : parse(job.result()).get(RETRYING);
        return retrying != null && retrying.isTextual() ? Instant.parse(retrying.asText()) : null;
    }

    /** @param keepSource true giữ chữ nguồn (job OUTLINE: bước sinh bài cần nó; {@code AiMaintenance} xoá sau một ngày) */
    @Transactional
    void finish(Claimed job, ObjectNode result, String status, String errorCode, boolean keepSource) {
        Ended ended = jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET status = :status, result = CAST(:result AS jsonb), error_code = :code, last_error = NULL,
                               source_text = CASE WHEN :keep THEN source_text END, locked_until = NULL, finished_at = now()
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""" + ENDED)
                .param("status", status).param("result", result.toString()).param("code", errorCode).param("keep", keepSource)
                .param("id", job.id()).param("attempts", job.attempts()).query(StudioJobStore::ended).optional()
                .orElseThrow(LostClaim::new);
        announce(ended, retryStartedAt(job));
    }

    /** Lượt đang chạy là lượt cuối của job: hỏng nữa thì {@link #retryOrFail} không trả job về hàng đợi. */
    boolean lastTry(Claimed job) {
        return tries(job) >= MAX_ATTEMPTS;
    }

    private int tries(Claimed job) {
        return job.attempts() - (job.result() == null ? 0 : parse(job.result()).path(ATTEMPT_BASE).asInt(0));
    }

    /** Lần thứ n lỗi thì chờ 2^n phút rồi thử lại; quá {@link #MAX_ATTEMPTS} lần (hoặc lỗi không thử lại được) thì FAILED. Giữ nguyên tiến độ từng bài. */
    @Transactional
    void retryOrFail(Claimed job, String errorCode, String detail, boolean permanent) {
        String shortDetail = detail.length() > 500 ? detail.substring(0, 500) : detail;
        int tries = tries(job);
        if (!permanent && tries < MAX_ATTEMPTS) {
            jdbc.sql("""
                            UPDATE ai_studio_jobs
                               SET status = 'PENDING', locked_until = NULL, last_error = :detail, error_code = NULL, next_attempt_at = now() + make_interval(mins => :wait)
                             WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                    .param("detail", shortDetail).param("wait", 1 << tries).param("id", job.id()).param("attempts", job.attempts()).update();
            return;
        }
        jdbc.sql("UPDATE ai_studio_jobs SET last_error = :detail, error_code = CASE WHEN jsonb_exists(result, 'retrying') THEN NULL ELSE :code END, " + ABANDONED_SET
                        + " WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts" + ENDED)
                .param("detail", shortDetail).param("code", errorCode).param("id", job.id()).param("attempts", job.attempts())
                .query(StudioJobStore::ended).optional()
                .ifPresent(ended -> announce(ended, retryStartedAt(job)));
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
                         WHERE extra_run AND status = 'FAILED' AND (error_code IS DISTINCT FROM 'CANCELLED' OR attempts = 0 AND NOT jsonb_exists(result, 'sliced')) RETURNING center_id, kind""")
                .query((rs, i) -> new Failed(rs.getObject("center_id", UUID.class), rs.getString("kind"))).list();
        for (Failed job : failed) {
            quotas.refund(job.centerId(), "GENERATE".equals(job.kind()) || "OUTLINE".equals(job.kind()) ? AiRunKind.LESSON : AiRunKind.COURSE);
        }
    }

    /** Job RUNNING mà khoá hết hạn và đã đủ số lần: worker chết giữa chừng. FAILED thay vì nhận lại mãi (nó còn giữ chỗ của trung tâm ở {@code ux_ai_studio_jobs_active}). */
    @Transactional
    void failPoisonJobs() {
        List<Ended> dead = jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET error_code = CASE WHEN jsonb_exists(result, 'retrying') THEN NULL ELSE 'FAILED' END, last_error = 'WorkerStopped', """ + ABANDONED_SET + """

                         WHERE status = 'RUNNING' AND locked_until < now() AND attempts - coalesce((result->>'attemptBase')::int, 0) >= :max""" + ENDED)
                .param("max", MAX_ATTEMPTS).query(StudioJobStore::ended).list();
        // Lượt soạn lại bị bỏ dở về DONE: khoá đã hết hạn từ lâu nên coi là lượt dài (tính từ lúc tạo job).
        dead.forEach(job -> announce(job, null));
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
