package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Nhập khoá do AI dựng sẵn vào Studio (plan {@code docs/MOOV_APP_NHAP_KHOA_AI_PLAN.md}, lát I5). Luôn tạo khoá NHÁP MỚI của trung tâm, không bao giờ ghi đè khoá có sẵn; giáo viên xem, sửa rồi tự xuất bản.
 *
 * <p>Idempotency theo {@code draftId}: gọi lại cùng {@code draftId} ở cùng trung tâm trả đúng khoá đã tạo, KHÔNG kiểm lại bản nháp (khoá có thể đã được sửa, thế giới hay media đã đổi). Khoá tư vấn theo
 * (trung tâm, draftId) xếp hai lần gọi song song thành lần lượt, nên chỉ một khoá được tạo; dòng {@code course_imports} ghi CÙNG transaction với cây khoá nên không có dòng dở dang.</p>
 *
 * <p>Media (lát I3, {@link CourseImportMedia}): nhập thật tự KÉO các file còn thiếu từ ai-service theo {@code sha256}, NGOÀI transaction dựng cây, rồi mới dựng khoá. Gọi lại tiếp tục từ chỗ dừng.
 * Chưa cấu hình ai-service để kéo thì file thiếu làm nhập thật bị từ chối ({@code MEDIA_NOT_READY}, kèm danh sách). {@code dryRun} không kéo gì mà báo {@code mediaMissing} và {@code canPull}.</p>
 *
 * <p>Không ghi nội dung bản nháp vào log hay {@code audit_log}: chỉ {@code draftId} và các số đếm.</p>
 */
@Service
public class CourseImportService {

    private static final Duration WINDOW = Duration.ofHours(1);
    /** Trần cỡ một bản nháp kéo về: bằng trần body của Caddy cho đường nhập (16MB). */
    private static final long MAX_DRAFT_BYTES = 16L * 1024 * 1024;

    private final JdbcClient jdbc;
    private final ImportValidator validator;
    private final CourseImportBuilder builder;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final CenterStatusGuard centerStatus;
    private final ObjectMapper json;
    private final CourseImportMedia mediaPull;
    private final TransactionTemplate tx;

    CourseImportService(JdbcClient jdbc, ImportValidator validator, CourseImportBuilder builder, RateLimiter limiter, PlatformSettings settings, AuditLog audit,
                        CenterStatusGuard centerStatus, ObjectMapper json, CourseImportMedia mediaPull, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.validator = validator;
        this.builder = builder;
        this.limiter = limiter;
        this.settings = settings;
        this.audit = audit;
        this.centerStatus = centerStatus;
        this.json = json;
        this.mediaPull = mediaPull;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * Bản nháp do BE tự kéo từ ai-service theo {@code draftId} (giáo viên chỉ cần gõ mã bản nháp, không phải mang file JSON qua trình duyệt). Gọi lại cùng {@code draftId} thì trả khoá cũ
     * mà không kéo gì. Bản nháp kéo về phải mang đúng {@code draftId} đã hỏi.
     *
     * <p>Bản nháp kéo về PHẢI mang {@code targetCenterId} đúng trung tâm đang gọi (ai-service ghi lúc dựng): không thì cùng 404 {@code DRAFT_NOT_FOUND} như không có bản nháp, để một giáo viên
     * không nhập được (hay dò) bản nháp của trung tâm khác chỉ bằng cách đoán {@code draftId}.</p>
     *
     * @return thân bản nháp để đưa tiếp cho {@link #dryRun} hay {@link #importCourse}
     * @throws ApiException 400 {@code DRAFT_INVALID} ({@code draftId} sai dạng, hay bản nháp mang {@code draftId} khác), 404 {@code DRAFT_NOT_FOUND}, 409 {@code AI_NOT_CONFIGURED},
     *                      503 {@code AI_UNAVAILABLE}
     */
    public JsonNode fetchDraft(UUID centerId, String draftId) {
        if (draftId == null || !draftId.matches(CourseImports.DRAFT_ID_PATTERN)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DRAFT_INVALID", "draftId sai dạng.", Map.of("errors", List.of(Map.of("path", "draftId", "code", "DRAFT_ID_INVALID", "message", "draftId sai dạng.")), "truncated", false));
        }
        if (!mediaPull.canPull()) {
            throw new ApiException(HttpStatus.CONFLICT, "AI_NOT_CONFIGURED", "Chưa cấu hình ai-service để kéo bản nháp.");
        }
        String jobId = CourseImportMedia.jobIdOf(draftId);
        java.util.regex.Matcher v = java.util.regex.Pattern.compile(":v(\\d+)$").matcher(draftId);
        Integer version = v.find() ? Integer.valueOf(v.group(1)) : null;
        byte[] bytes;
        try {
            bytes = mediaPull.draftSource().fetchDraft(jobId, version, MAX_DRAFT_BYTES);
        } catch (AiMediaSource.Gone e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "DRAFT_NOT_FOUND", "ai-service không có bản nháp này (sai mã hay đã hết hạn).");
        } catch (AiMediaSource.Transient e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "Chưa lấy được bản nháp từ ai-service, thử lại sau.");
        }
        JsonNode body;
        try {
            body = json.readTree(bytes);
        } catch (java.io.IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DRAFT_INVALID", "Bản nháp từ ai-service không phải JSON.", Map.of("errors", List.of(Map.of("path", "", "code", "NOT_JSON", "message", "Không đọc được JSON.")), "truncated", false));
        }
        if (body == null || !body.isObject() || !draftId.equals(body.path("draftId").asText(null))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DRAFT_INVALID", "Bản nháp kéo về không mang đúng draftId đã hỏi.",
                    Map.of("errors", List.of(Map.of("path", "draftId", "code", "DRAFT_ID_MISMATCH", "message", "Bản nháp không mang draftId " + draftId + ".")), "truncated", false));
        }
        JsonNode target = body.get("targetCenterId");
        if (target == null || !target.isTextual() || !target.asText().equalsIgnoreCase(centerId.toString())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "DRAFT_NOT_FOUND", "ai-service không có bản nháp này (sai mã hay đã hết hạn).");
        }
        return body;
    }

    /** Số đếm của bản nháp, để ai-service đối chiếu với bản nó đã gửi. */
    public record Counts(int modules, int lessons, int activities, int media) {
    }

    /** @param mediaMissing media của bản nháp mà thư viện của trung tâm chưa có (id trong bản nháp và sha256); rỗng khi đủ. @param canPull nhập thật tự kéo được phần thiếu từ ai-service */
    public record DryRun(boolean ok, Counts counts, List<Map<String, String>> mediaMissing, boolean canPull) {
    }

    /** @param created false khi gọi lại cùng {@code draftId}: trả khoá đã tạo lần đầu */
    public record Imported(UUID courseId, boolean created, Counts counts) {
    }

    /**
     * Tính một lượt vào hạn mức của trung tâm. KHÔNG {@code @Transactional} và phải gọi TRƯỚC {@link #dryRun}/{@link #importCourse}: bộ đếm nằm trong transaction của người gọi thì bản nháp
     * lỗi (rollback) hoàn lại luôn lượt đếm, và gửi bản nháp xấu liên tục sẽ không bao giờ bị chặn dù mỗi lần tốn một lượt kiểm tra nặng.
     *
     * @param draftId của bản nháp (null nếu chưa biết hay sai dạng: luôn tốn lượt)
     * @throws ApiException 429 {@code RATE_LIMITED}
     */
    public void checkRate(UUID centerId, String draftId, boolean dryRun) {
        if (dryRun) {
            limiter.check("course-import-check:" + centerId, settings.getInt("content.import_checks_per_hour"), WINDOW);
            return;
        }
        // Một draftId chỉ tốn MỘT lượt mỗi giờ: khoá lớn cần vài lần gọi lại (503 MEDIA_PULL_INCOMPLETE) và các lần đó không được ăn hết hạn mức. Dấu "đã tính" là một dòng đếm riêng,
        // lượt đầu của draftId lấy được dấu, các lượt sau thì không và bỏ qua bộ đếm chính.
        if (draftId != null && draftId.matches(CourseImports.DRAFT_ID_PATTERN) && !limiter.tryAcquire(RateLimiter.key("course-import-draft", centerId + ":" + draftId), 1, WINDOW)) {
            return;
        }
        limiter.check("course-import:" + centerId, settings.getInt("content.imports_per_hour"), WINDOW);
    }

    /**
     * Kiểm bản nháp, không ghi gì: gom MỌI lỗi theo {@code path} (cùng bộ kiểm với nhập thật) và đòi trung tâm còn sửa được. Không kiểm được hai thứ chỉ lộ lúc dựng: lỗi bất ngờ của dịch vụ Studio và
     * media chưa có (báo ở {@code mediaMissing}, không phải lỗi).
     *
     * @throws ApiException 400 {@code DRAFT_INVALID} (kèm {@code details.errors})
     */
    @Transactional(readOnly = true)
    public DryRun dryRun(UUID centerId, JsonNode body) {
        // Cùng điều kiện đầu tiên của nhập thật: trung tâm bị khoá thì kiểm thử cũng báo, không cho "xanh giả". Các luật khác của Studio (hạn mức, luật đề, capstone) đã nằm trong bộ kiểm bản nháp.
        centerStatus.checkEditable(centerId);
        CourseImports.Draft draft = requireValid(centerId, body);
        CourseImportMedia.State state = mediaPull.inspect(centerId, draft);
        requireNoConflicts(state);
        return new DryRun(true, counts(draft), missing(draft, state), mediaPull.canPull());
    }

    /**
     * Nhập thật. {@code created = false} khi {@code draftId} đã nhập ở trung tâm này. KHÔNG {@code @Transactional}: kéo media là lời gọi mạng và ghi file, phải nằm ngoài transaction dựng cây;
     * chỉ khâu dựng + ghi {@code course_imports} + audit nằm trong MỘT transaction ({@link TransactionTemplate}).
     *
     * @throws ApiException 400 {@code DRAFT_INVALID} (bản nháp hay media), 409 {@code MEDIA_NOT_READY} (thiếu media mà chưa cấu hình kéo), 503 {@code MEDIA_PULL_INCOMPLETE}, lỗi Studio khi dựng
     *                      ({@code CENTER_NOT_EDITABLE}, {@code EXAM_CONFIG_MISMATCH}...)
     */
    public Imported importCourse(UUID centerId, UUID staffId, JsonNode body) {
        Imported replay = replay(centerId, body);
        if (replay != null) {
            return replay;
        }
        CourseImports.Draft draft = requireValid(centerId, body);
        CourseImportMedia.State state = mediaPull.inspect(centerId, draft);
        requireNoConflicts(state);
        if (!state.missing().isEmpty()) {
            if (!mediaPull.canPull()) {
                List<Map<String, String>> missing = missing(draft, state);
                throw new ApiException(HttpStatus.CONFLICT, "MEDIA_NOT_READY", "Còn " + missing.size() + " media chưa có trong thư viện của trung tâm và chưa cấu hình kéo từ ai-service.", Map.of("media", missing));
            }
            mediaPull.pull(centerId, staffId, draft, state);
            state = mediaPull.inspect(centerId, draft);
            requireNoConflicts(state);
            if (!state.missing().isEmpty()) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_PULL_INCOMPLETE", "Còn " + state.missing().size() + " media chưa vào thư viện, gọi lại để tiếp tục.");
            }
        }
        Map<String, Map<String, UUID>> rows = state.rows();
        return tx.execute(status -> {
            // Khoá theo (trung tâm, draftId) rồi tra lại: hai lần gọi song song đi lần lượt, lần hai thấy dòng của lần một (media đã kéo ở trên không bị kéo lại).
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "course-import:" + centerId + ":" + draft.draftId()).query().singleRow();
            Imported existing = find(centerId, draft.draftId());
            if (existing != null) {
                return existing;
            }
            UUID courseId = builder.build(centerId, staffId, draft, rows);
            Counts counts = counts(draft);
            jdbc.sql("INSERT INTO course_imports (center_id, draft_id, course_id, counts) VALUES (:center, :draft, :course, CAST(:counts AS jsonb))")
                    .param("center", centerId).param("draft", draft.draftId()).param("course", courseId).param("counts", json.valueToTree(counts).toString()).update();
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.course_import", "course", courseId.toString(),
                    Map.of("draftId", draft.draftId(), "modules", counts.modules(), "lessons", counts.lessons(), "activities", counts.activities(), "media", counts.media()));
            return new Imported(courseId, true, counts);
        });
    }

    /**
     * Lần nhập đã có của {@code draftId} ở trung tâm này, hoặc null. Gọi KHÔNG cần khoá: chỉ để trả lời sớm cho lần gọi lại và để lần gọi lại không tốn lượt hạn mức
     * (controller hỏi trước {@link #checkRate}); {@link #importCourse} tra lại dưới khoá nên hai lần gọi song song vẫn chỉ tạo một khoá.
     */
    @Transactional(readOnly = true)
    public Imported replay(UUID centerId, JsonNode body) {
        String draftId = draftIdOf(body);
        return draftId == null ? null : find(centerId, draftId);
    }

    private Imported find(UUID centerId, String draftId) {
        return jdbc.sql("SELECT course_id, counts::text AS counts FROM course_imports WHERE center_id = :center AND draft_id = :draft")
                .param("center", centerId).param("draft", draftId)
                .query((rs, i) -> {
                    String counts = rs.getString("counts");
                    try {
                        return new Imported(rs.getObject("course_id", UUID.class), false, counts == null ? null : json.readValue(counts, Counts.class));
                    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                        throw new IllegalStateException("course_imports.counts không đọc được", e);
                    }
                }).optional().orElse(null);
    }

    private CourseImports.Draft requireValid(UUID centerId, JsonNode body) {
        CourseImports.Validation v = validator.validate(centerId, body, true);
        if (!v.ok()) {
            List<Map<String, String>> errors = new ArrayList<>();
            v.errors().forEach(e -> errors.add(Map.of("path", e.path(), "code", e.code(), "message", e.message())));
            throw new ApiException(HttpStatus.BAD_REQUEST, "DRAFT_INVALID", "Bản nháp có " + errors.size() + (v.truncated() ? "+" : "") + " lỗi.",
                    Map.of("errors", errors, "truncated", v.truncated()));
        }
        return v.draft();
    }

    /** {@code draftId} hợp lệ về dạng, hoặc null (để bộ kiểm báo lỗi đầy đủ thay vì ở đây). */
    public static String draftIdOf(JsonNode body) {
        JsonNode id = body == null ? null : body.get("draftId");
        return id != null && id.isTextual() && id.asText().matches(CourseImports.DRAFT_ID_PATTERN) ? id.asText() : null;
    }

    private static Counts counts(CourseImports.Draft draft) {
        int lessons = 0;
        int activities = 0;
        for (CourseImports.ModuleImport m : draft.modules()) {
            lessons += m.lessons().size();
            for (CourseImports.LessonImport l : m.lessons()) {
                activities += l.activities().size();
            }
        }
        return new Counts(draft.modules().size(), lessons, activities, draft.media().size());
    }

    private static void requireNoConflicts(CourseImportMedia.State state) {
        if (!state.conflicts().isEmpty()) {
            List<Map<String, String>> errors = new ArrayList<>();
            state.conflicts().forEach(e -> errors.add(Map.of("path", e.path(), "code", e.code(), "message", e.message())));
            throw new ApiException(HttpStatus.BAD_REQUEST, "DRAFT_INVALID", "Bản nháp có " + errors.size() + " media xung đột với thư viện.", Map.of("errors", errors, "truncated", false));
        }
    }

    /** Media khai ở bản nháp mà thư viện chưa có bản đúng (sha256, locale). */
    private static List<Map<String, String>> missing(CourseImports.Draft draft, CourseImportMedia.State state) {
        List<Map<String, String>> missing = new ArrayList<>();
        for (int i : state.missing()) {
            CourseImports.MediaDraft m = draft.media().get(i);
            missing.add(Map.of("id", m.id(), "sha256", m.sha256()));
        }
        return missing;
    }
}
