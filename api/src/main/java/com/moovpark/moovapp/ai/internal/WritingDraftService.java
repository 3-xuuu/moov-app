package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.learning.ExamWritings;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.quota.CenterQuotas;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.ParentSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI chấm NHÁP bài viết của đề thi cho giáo viên (hợp đồng 23/12: "bài trong đề thi: AI chấm nháp, giáo viên xác nhận thì mới thành điểm chính thức").
 * Trung tâm trả bằng lượt chấm viết mua bằng code ({@link CenterQuotas}), không trừ Kim cương của em; chặn bằng công tắc {@code ai.writing_grade_enabled}, cài đặt phụ huynh và trần ngày của trung tâm.
 */
@Service
class WritingDraftService {

    private static final Logger log = LoggerFactory.getLogger(WritingDraftService.class);

    static final String FEATURE = "WRITING_GRADE";
    static final int MAX_PROMPT = 4_000;
    static final int MAX_ANSWER = 6_000;
    private static final int MAX_POINTS = 6;
    private static final int MAX_POINT = 300;

    record WritingDraft(String rubric, String taskType, List<String> contentPoints, String visualFacts, AiGateway.AiWritingGrade grade, Instant createdAt) {
    }

    /** @param pairs số bài so được; @param meanGap lệch trung bình (điểm trên 100); @param within10 số bài lệch không quá 10 điểm */
    record WritingTaskAgreement(String rubric, String taskType, int pairs, double meanGap, int within10) {
    }

    /** @param leftOut số bài không so được: AI chạy khi giáo viên chưa chấm, hay đề thang IELTS, TOEIC */
    record WritingAgreement(List<WritingTaskAgreement> tasks, int leftOut) {
    }

    record Command(String rubric, String taskType, List<String> contentPoints, String visualFacts, String feedbackLanguage) {
    }

    /** Bài đang được chấm: hệ thống tự chấm và giáo viên bấm cùng lúc thì chỉ một lượt được tốn. api chạy một instance. */
    private final Set<String> grading = ConcurrentHashMap.newKeySet();
    private final ExamWritings writings;
    private final AiGateway gateway;
    private final AiPipeline pipeline;
    private final PlatformSettings settings;
    private final ParentSettings parents;
    private final RateLimiter limiter;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final AuditLog audit;
    private final TransactionTemplate tx;
    private final CenterQuotas quotas;

    WritingDraftService(ExamWritings writings, AiGateway gateway, AiPipeline pipeline, PlatformSettings settings, ParentSettings parents, RateLimiter limiter,
                        JdbcClient jdbc, ObjectMapper json, AuditLog audit, TransactionTemplate tx, CenterQuotas quotas) {
        this.writings = writings;
        this.gateway = gateway;
        this.pipeline = pipeline;
        this.settings = settings;
        this.parents = parents;
        this.limiter = limiter;
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
        this.tx = tx;
        this.quotas = quotas;
    }

    boolean enabled() {
        return pipeline.enabled(FEATURE);
    }

    int runsLeft(UUID centerId) {
        return quotas.writingRuns(centerId);
    }

    CenterQuotas.WritingGradeRuns gradeRuns() {
        return quotas.writingGradeRuns();
    }

    Optional<WritingDraft> find(UUID centerId, UUID attemptId, UUID activityId) {
        return jdbc.sql("""
                        SELECT rubric, task_type, content_points::text AS content_points, visual_facts, result::text AS result, created_at FROM ai_writing_drafts
                         WHERE attempt_id = :attempt AND activity_id = :activity AND center_id = :center""")
                .param("attempt", attemptId).param("activity", activityId).param("center", centerId)
                .query((rs, i) -> new WritingDraft(rs.getString("rubric"), rs.getString("task_type"), points(rs.getString("content_points")), rs.getString("visual_facts"), read(rs.getString("result")), rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    /**
     * Điểm AI lệch điểm giáo viên bao nhiêu (thang 100), theo dạng đề. So hai con số CHỤP ở lần AI ra điểm đầu tiên: điểm AI khi đó, và điểm giáo viên đã chấm trước đó. Chấm sau thì giáo viên đã thấy
     * điểm AI nên không tính; chấm lại, sửa điểm hay chạy AI lại về sau không đổi số đo.
     */
    WritingAgreement agreement(UUID centerId) {
        List<WritingTaskAgreement> tasks = jdbc.sql("""
                        SELECT first_task, count(*) AS pairs, avg(abs(first_ai_percent - blind_score)) AS mean_gap, count(*) FILTER (WHERE abs(first_ai_percent - blind_score) <= 10) AS within10
                          FROM ai_writing_drafts WHERE center_id = :center AND first_ai_percent IS NOT NULL AND blind_score IS NOT NULL
                         GROUP BY first_task ORDER BY first_task""")
                .param("center", centerId)
                .query((rs, i) -> {
                    String[] task = rs.getString("first_task").split("/", 2);
                    return new WritingTaskAgreement(task[0], task[1], rs.getInt("pairs"), rs.getDouble("mean_gap"), rs.getInt("within10"));
                })
                .list();
        int leftOut = jdbc.sql("SELECT count(*) FROM ai_writing_drafts WHERE center_id = :center AND first_ai_percent IS NOT NULL AND blind_score IS NULL")
                .param("center", centerId).query(Integer.class).single();
        return new WritingAgreement(tasks, leftOut);
    }

    /** Cài đặt giáo viên soạn sẵn cho bài, để màn chấm điền giúp. */
    Optional<WritingGuide> guide(UUID centerId, UUID attemptId, UUID activityId) {
        return writings.find(centerId, attemptId, activityId).map(ExamWritings.Writing::guide);
    }

    /**
     * Chấm (hoặc chấm lại, vẫn tốn lượt) bản nháp. {@code staffId} null là hệ thống tự chấm lúc em nộp bài ({@link ExamAutoGrader}). Lượt trừ ngay trước khi gọi AI, AI lỗi hay không lưu được nháp thì trả đủ. Gọi AI ngoài transaction.
     * Server tắt giữa lúc trừ và lúc lưu thì mất lượt của đúng lần chấm đó: chấp nhận.
     *
     * @throws ApiException 402 {@code WRITING_DRAFT_NO_RUNS}: không gọi AI
     */
    WritingDraft create(UUID centerId, UUID staffId, UUID attemptId, UUID activityId, Command command) {
        String claim = centerId + ":" + attemptId + ":" + activityId;
        if (!grading.add(claim)) {
            throw new ApiException(HttpStatus.CONFLICT, "WRITING_DRAFT_BUSY", "AI đang chấm bài này. Thầy cô đợi một chút rồi mở lại.");
        }
        try {
            return grade(centerId, staffId, attemptId, activityId, command);
        } finally {
            grading.remove(claim);
        }
    }

    private WritingDraft grade(UUID centerId, UUID staffId, UUID attemptId, UUID activityId, Command command) {
        if (!enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WRITING_DRAFT_OFF", "AI chấm viết đang tắt.");
        }
        Boolean picture = WritingGuide.picture(command.rubric(), command.taskType());
        if (picture == null) {
            throw invalid("Dạng đề này AI chưa chấm được.");
        }
        String facts = command.visualFacts() == null || command.visualFacts().isBlank() ? null : command.visualFacts().strip();
        if (picture && facts == null) {
            throw invalid("Đề có hình: hãy tả tranh để AI biết tranh có gì.");
        }
        List<String> points = new ArrayList<>();
        for (String point : command.contentPoints() == null ? List.<String>of() : command.contentPoints()) {
            if (point != null && !point.isBlank()) {
                points.add(point.strip());
            }
        }
        if (points.size() > MAX_POINTS || points.stream().anyMatch(p -> p.length() > MAX_POINT)) {
            throw invalid("Tối đa " + MAX_POINTS + " ý, mỗi ý " + MAX_POINT + " ký tự.");
        }
        ExamWritings.Writing writing = writings.find(centerId, attemptId, activityId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WRITING_NOT_FOUND", "Không tìm thấy bài viết cần chấm."));
        if (!parents.rules(writing.studentId()).aiEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "WRITING_DRAFT_NOT_ALLOWED", "Phụ huynh của em này không cho dùng AI. Thầy cô chấm tay nhé.");
        }
        String prompt = promptText(writing.prompt());
        if (prompt.isEmpty()) {
            // Đề chỉ có ảnh: giáo viên đã tả tranh ở visual_facts, ai-service chỉ đòi prompt_text khác rỗng.
            if (!picture) {
                throw invalid("Đề không có chữ nên AI không chấm được.");
            }
            prompt = "Write about the picture.";
        }
        if (prompt.length() > MAX_PROMPT) {
            throw invalid("Đề dài quá " + MAX_PROMPT + " ký tự nên AI không chấm được.");
        }
        String answer = writing.text() == null ? "" : writing.text();
        if (answer.isBlank()) {
            throw invalid("Em chưa viết gì nên không cần AI chấm.");
        }
        if (answer.length() > MAX_ANSWER) {
            throw invalid("Bài dài quá " + MAX_ANSWER + " ký tự nên AI không chấm được.");
        }
        String key = RateLimiter.key("ai-writing-draft", centerId + ":" + AiPipeline.globalToday(settings));
        if (!limiter.tryAcquire(key, settings.getInt("ai.writing_grade_daily_cap"), Duration.ofHours(26))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "WRITING_DRAFT_CAP", "Trung tâm đã dùng hết lượt AI chấm viết hôm nay.");
        }
        int runs = quotas.writingGradeRuns().of(command.rubric());
        try {
            quotas.spendWritingRuns(centerId, runs);
        } catch (RuntimeException e) {
            limiter.release(key);
            throw e;
        }
        // Từ đây mọi đường ra không lưu được nháp đều trả lượt, ở đúng một chỗ.
        boolean saved = false;
        try {
            String sibling = "MOVERS_WRITE_SENTENCE".equals(command.taskType()) && writing.siblingText() != null && writing.siblingText().length() <= MAX_ANSWER
                    ? writing.siblingText() : null;
            AiGateway.AiWritingGrade grade;
            try {
                grade = gateway.gradeWriting(UUID.randomUUID(), new AiGateway.WritingInput(command.rubric(), command.taskType(), prompt, points, facts, answer,
                        UiLanguages.normalize(command.feedbackLanguage()), sibling));
            } catch (RuntimeException e) {
                limiter.release(key);
                // Chỉ log mã lỗi: thông điệp của lỗi khác có thể chứa bài của em.
                log.warn("AI chấm viết lỗi ({})", e instanceof AiGatewayException g ? g.code() : e.getClass().getSimpleName());
                throw new ApiException(HttpStatus.BAD_GATEWAY, "WRITING_DRAFT_FAILED", "AI chưa chấm được. Thầy cô thử lại sau.");
            }
            // Số đo lệch điểm (xem agreement): chỉ có khi lượt này ra điểm, và câu UPSERT chỉ nhận lần đầu. Lượt đầu theo thang IELTS, TOEIC thì chỉ ghi dạng đề, không ghi phần trăm:
            // bài đó không vào số đo, kể cả khi chấm lại theo Cambridge (giáo viên đã thấy một điểm AI rồi).
            boolean scored = grade.total() != null && grade.totalMax() != null && grade.totalMax() > 0;
            Integer aiPercent = scored && WritingGuide.convertsToPercent(command.rubric()) ? (Integer) (int) Math.round(grade.total() / grade.totalMax() * 100) : null;
            String firstTask = scored ? command.rubric() + "/" + command.taskType() : null;
            Double blindScore = aiPercent == null ? null : writing.teacherPercent();
            tx.executeWithoutResult(status -> {
                jdbc.sql("""
                                INSERT INTO ai_writing_drafts AS d (attempt_id, activity_id, center_id, rubric, task_type, content_points, visual_facts, result, created_by, first_task, first_ai_percent, blind_score)
                                VALUES (:attempt, :activity, :center, :rubric, :task, CAST(:points AS jsonb), :facts, CAST(:result AS jsonb), :staff, :firstTask, :aiPercent, :blind)
                                ON CONFLICT (attempt_id, activity_id) DO UPDATE SET rubric = EXCLUDED.rubric, task_type = EXCLUDED.task_type, content_points = EXCLUDED.content_points, visual_facts = EXCLUDED.visual_facts, result = EXCLUDED.result,
                                    created_by = EXCLUDED.created_by, created_at = now(),
                                    first_task = COALESCE(d.first_task, EXCLUDED.first_task),
                                    blind_score = CASE WHEN d.first_task IS NULL THEN EXCLUDED.blind_score ELSE d.blind_score END,
                                    first_ai_percent = CASE WHEN d.first_task IS NULL THEN EXCLUDED.first_ai_percent ELSE d.first_ai_percent END""")
                        .param("attempt", attemptId).param("activity", activityId).param("center", centerId).param("rubric", command.rubric()).param("task", command.taskType())
                        .param("points", write(points)).param("facts", picture ? facts : null).param("result", write(grade)).param("staff", staffId, java.sql.Types.OTHER)
                        .param("firstTask", firstTask, java.sql.Types.VARCHAR).param("aiPercent", aiPercent, java.sql.Types.SMALLINT).param("blind", blindScore, java.sql.Types.NUMERIC).update();
                audit.record(staffId == null ? AuditLog.ACTOR_SYSTEM : AuditLog.ACTOR_STAFF, staffId, centerId, "exam.writing_ai_draft", "exam_attempt", attemptId.toString(), Map.of("activityId", activityId.toString()));
            });
            saved = true;
        } finally {
            if (!saved) {
                refund(centerId, runs);
            }
        }
        return find(centerId, attemptId, activityId).orElseThrow();
    }

    private void refund(UUID centerId, int runs) {
        try {
            quotas.addWritingRuns(centerId, runs);
        } catch (RuntimeException e) {
            // Không che lỗi gốc; log đủ để cộng lại tay.
            log.error("Không trả được {} lượt chấm viết cho trung tâm {}", runs, centerId, e);
        }
    }

    /** Chữ của đề: các khối TEXT nối lại (ảnh và audio bỏ qua, giáo viên tả tranh riêng). */
    static String promptText(JsonNode content) {
        if (content == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (JsonNode block : content.path("prompt")) {
            if (block.path("markdown").isTextual()) {
                parts.add(block.path("markdown").asText().strip());
            }
        }
        String text = String.join("\n\n", parts).strip();
        return text;
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "WRITING_DRAFT_INVALID", message);
    }

    private AiGateway.AiWritingGrade read(String value) {
        try {
            return json.readValue(value, AiGateway.AiWritingGrade.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bản nháp chấm viết hỏng", e);
        }
    }

    private List<String> points(String value) {
        try {
            return List.of(json.readValue(value, String[].class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bản nháp chấm viết hỏng", e);
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
