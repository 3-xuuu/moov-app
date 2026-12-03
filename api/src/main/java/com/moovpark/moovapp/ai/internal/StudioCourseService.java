package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseOutlines;
import com.moovpark.moovapp.content.CourseTemplates;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * AI tạo cả khoá và dịch khoá cho Studio (B19b). Ba loại job dùng chung bảng, worker và chỉ mục "mỗi trung tâm một job một lúc" với sinh bài ({@link StudioJobService}); chi phí do Moov trả nên có trần riêng
 * ({@code ai.studio_course_jobs_per_day}, {@code ai.studio_course_max_activities}).
 * <ol>
 *   <li>Tạo cả khoá: {@link #requestOutline} (job OUTLINE, MỘT lần gọi AI) → giáo viên sửa dàn bài → {@link #requestContent} (job COURSE, mỗi bài tập một lần gọi) → {@link #apply} dựng khoá nháp.</li>
 *   <li>Dịch khoá: {@link #requestTranslate} (job TRANSLATE, mỗi bài một lần gọi) → {@link #apply} dựng khoá nháp mới đã dịch.</li>
 * </ol>
 * Khoá luôn là NHÁP của chính trung tâm (khoá kho Moov chỉ đọc); giáo viên sửa và xuất bản bằng Studio như khoá tạo tay. Trung tâm lấy từ HOST: job của trung tâm khác là 404.
 */
@Service
class StudioCourseService {

    private static final Duration DAY = Duration.ofDays(1);

    /**
     * Yêu cầu lập dàn bài. Cần ít nhất một trong {@code topic}, {@code instructions}, {@code sourceText}, {@code sourceUrl}, {@code file}.
     *
     * @param activityTypes null hay rỗng là năm dạng cũ (MCQ, FILL_BLANK, MATCH, ORDER, FLASHCARD)
     */
    record OutlineCommand(String subject, String level, Integer learnerAge, String instructionLanguage, String contentLanguage, String topic, String objective, String instructions,
                          String sourceText, String sourceUrl, StudioJobService.SourceFile file, int modules, int lessonsPerModule, int activitiesPerLesson, List<String> activityTypes) {
    }

    /** Một bài tập của job cả khoá, KHÔNG kèm nội dung (xem ở khoá đã tạo): {@code module}, {@code lesson} là số thứ tự (từ 0) trong {@code structure}. */
    record Item(int index, int module, int lesson, String type, String title, String status, String errorCode) {
    }

    /**
     * @param kind OUTLINE, COURSE hay TRANSLATE; @param status PENDING, RUNNING, DONE hay FAILED
     * @param outline chỉ job OUTLINE đã xong: dàn bài AI lập ({@code title}, {@code description}, {@code modules[].lessons[].plan[]})
     * @param structure chỉ COURSE và TRANSLATE: tên chương và bài học để nhóm các {@code items}
     * @param total, done, failed số bài tập; {@code done} tính cả bài "giữ nguyên" của job dịch
     * @param courseId khoá nháp đã tạo bằng {@link #apply}, null nếu chưa; @param sourceCourseId chỉ job dịch; @param targetLanguage chỉ job dịch
     * @param errorCode chỉ khi FAILED
     */
    record CourseJob(UUID id, String kind, String status, JsonNode outline, JsonNode structure, int total, int done, int failed, List<Item> items, UUID sourceCourseId, String targetLanguage,
                     UUID courseId, String errorCode, Instant createdAt, Instant finishedAt) {
    }

    /** @param activities số bài tập đã tạo; @param skipped bài không tạo được: COURSE bỏ hẳn, TRANSLATE giữ bản gốc chưa dịch */
    record Applied(UUID courseId, int activities, int skipped) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final AiGateway gateway;
    private final StudioDrafts drafts;
    private final StudioJobService jobs;
    private final CourseTemplates templates;
    private final TransactionTemplate tx;

    StudioCourseService(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings, RateLimiter limiter, AuditLog audit, AiGateway gateway, StudioDrafts drafts, StudioJobService jobs,
                        CourseTemplates templates, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.gateway = gateway;
        this.drafts = drafts;
        this.jobs = jobs;
        this.templates = templates;
        this.tx = tx;
    }

    // ── Yêu cầu ───────────────────────────────────────────────────────────────

    /**
     * @throws ApiException 503 {@code AI_OFF}; 400 {@code INVALID_REQUEST}, {@code OUTLINE_TOO_LARGE}, {@code ACTIVITY_TYPE_NOT_SUPPORTED}, {@code FILE_INVALID}, {@code FILE_TYPE_UNSUPPORTED},
     *                      {@code SOURCE_URL_INVALID}, {@code SOURCE_EMPTY}; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code RATE_LIMITED}; 502 {@code SOURCE_FETCH_FAILED}, {@code FILE_EXTRACT_FAILED}
     */
    CourseJob requestOutline(UUID centerId, UUID staffId, OutlineCommand c) {
        requireAi();
        int lessons = c.modules() * c.lessonsPerModule();
        int activities = lessons * c.activitiesPerLesson();
        int max = settings.getInt("ai.studio_course_max_activities");
        if (lessons > CourseOutlines.MAX_LESSONS || activities > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OUTLINE_TOO_LARGE", "Một lần tạo khoá tối đa " + CourseOutlines.MAX_LESSONS + " bài học và " + max + " bài tập (đang yêu cầu " + lessons
                    + " bài học, " + activities + " bài tập).");
        }
        List<String> types = types(c.activityTypes());
        if (StudioJobService.isBlank(c.topic()) && StudioJobService.isBlank(c.instructions()) && StudioJobService.isBlank(c.sourceText()) && StudioJobService.isBlank(c.sourceUrl()) && c.file() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Cần chủ đề, hướng dẫn hoặc nguồn (chữ, link, file).");
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        // Dàn bài là MỘT lần gọi: tính chung hạn mức sinh bài; hạn mức riêng của cả khoá tính khi sinh bài tập (requestContent).
        limiter.check(RateLimiter.key("ai-studio:center", centerId.toString()), settings.getInt("ai.studio_jobs_per_day"), DAY);
        String source = jobs.joinSources(c.file(), c.sourceUrl(), c.sourceText(), settings.getInt("ai.studio_source_max_chars"));

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("subject", StudioJobService.trimToNull(c.subject(), 60));
        params.put("level", StudioJobService.trimToNull(c.level(), 20));
        params.put("learnerAge", c.learnerAge());
        String content = "en".equals(c.contentLanguage()) || "vi".equals(c.contentLanguage()) ? c.contentLanguage()
                : StudioJobService.detectLanguage(source != null ? source : String.join(" ", nonNull(c.topic()), nonNull(c.instructions())), "en");
        params.put("contentLanguage", content);
        params.put("instructionLanguage", StudioJobService.isBlank(c.instructionLanguage()) ? content : c.instructionLanguage());
        params.put("topic", StudioJobService.trimToNull(c.topic(), 300));
        params.put("objective", StudioJobService.trimToNull(c.objective(), 1000));
        params.put("instructions", StudioJobService.trimToNull(c.instructions(), 2000));
        params.put("modules", c.modules());
        params.put("lessonsPerModule", c.lessonsPerModule());
        params.put("activitiesPerLesson", c.activitiesPerLesson());
        params.put("activityTypes", types);
        UUID id = insert(centerId, staffId, "OUTLINE", null, params, source, json.createObjectNode(), "ai.studio_outline",
                Map.of("modules", c.modules(), "lessons", lessons, "activities", activities, "sourceChars", source == null ? 0 : source.length()));
        return get(centerId, id);
    }

    /**
     * Sinh bài tập cho dàn bài đã sửa. Mỗi dàn bài dùng được MỘT lần (chữ nguồn chuyển sang job mới và xoá khỏi job dàn bài); muốn làm lại thì lập dàn bài mới.
     *
     * @param outlineJobId job OUTLINE đã xong; @param edited dàn bài giáo viên đã sửa (cùng hình dạng {@link CourseJob#outline})
     * @throws ApiException 404 {@code JOB_NOT_FOUND}; 409 {@code JOB_NOT_READY} (dàn bài chưa xong), {@code OUTLINE_USED}, {@code STUDIO_JOB_IN_PROGRESS}; 400 {@code OUTLINE_INVALID},
     *                      {@code OUTLINE_TOO_LARGE}, {@code ACTIVITY_TYPE_NOT_SUPPORTED}; 429 {@code RATE_LIMITED}; 503 {@code AI_OFF}
     */
    CourseJob requestContent(UUID centerId, UUID staffId, UUID outlineJobId, JsonNode edited) {
        requireAi();
        record Row(String status, String params, String source) {
        }
        Row row = jdbc.sql("SELECT status, params::text AS params, source_text FROM ai_studio_jobs WHERE id = :id AND center_id = :center AND kind = 'OUTLINE'")
                .param("id", outlineJobId).param("center", centerId).query((rs, i) -> new Row(rs.getString("status"), rs.getString("params"), rs.getString("source_text"))).optional()
                .orElseThrow(StudioCourseService::notFound);
        JsonNode p = read(row.params());
        if (!"DONE".equals(row.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "JOB_NOT_READY", "Dàn bài chưa xong.");
        }
        if (p.path("used").asBoolean(false)) {
            throw new ApiException(HttpStatus.CONFLICT, "OUTLINE_USED", "Dàn bài này đã dùng để tạo khoá. Hãy lập dàn bài mới.");
        }
        Set<String> allowed = new TreeSet<>();
        p.path("activityTypes").forEach(t -> allowed.add(t.asText()));
        ObjectNode outline;
        try {
            outline = CourseOutlines.normalize(json, edited, allowed, settings.getInt("ai.studio_course_max_activities"));
        } catch (CourseOutlines.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        limiter.check(RateLimiter.key("ai-studio-course:center", centerId.toString()), settings.getInt("ai.studio_course_jobs_per_day"), DAY);

        Plan plan = plan(outline);
        ArrayNode items = plan.items();
        ArrayNode lessons = plan.lessons();
        ObjectNode params = json.createObjectNode();
        for (String key : List.of("subject", "level", "learnerAge", "instructionLanguage", "contentLanguage", "instructions")) {
            params.set(key, p.path(key));
        }
        params.set("outline", outline);
        params.set("lessons", lessons);
        int total = plan.total();
        UUID id;
        try {
            id = tx.execute(status -> {
                // Câu chiếm: hai lần bấm đồng thời chỉ một bên đánh dấu được dàn bài.
                int marked = jdbc.sql("UPDATE ai_studio_jobs SET params = params || '{\"used\": true}'::jsonb, source_text = NULL WHERE id = :id AND center_id = :center AND params->'used' IS NULL")
                        .param("id", outlineJobId).param("center", centerId).update();
                if (marked == 0) {
                    throw new ApiException(HttpStatus.CONFLICT, "OUTLINE_USED", "Dàn bài này đã dùng để tạo khoá. Hãy lập dàn bài mới.");
                }
                return insertRow(centerId, staffId, "COURSE", null, params, row.source(), json.createObjectNode().set("items", items), "ai.studio_course_generate",
                        Map.of("outlineJobId", outlineJobId.toString(), "activities", total));
            });
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
        return get(centerId, id);
    }

    /** Danh sách bài tập (để worker sinh từng bài) và thông tin từng bài học, dựng từ dàn bài đã kiểm. */
    private record Plan(ArrayNode items, ArrayNode lessons, int total) {
    }

    private Plan plan(ObjectNode outline) {
        ArrayNode items = json.createArrayNode();
        ArrayNode lessons = json.createArrayNode();
        int index = 0;
        int lessonIndex = 0;
        for (int m = 0; m < outline.path("modules").size(); m++) {
            int slot = 0;
            for (JsonNode lesson : outline.path("modules").get(m).path("lessons")) {
                lessons.addObject().set("objective", lesson.path("objective"));
                for (JsonNode entry : lesson.path("plan")) {
                    // lesson: số thứ tự bài học trong CẢ dàn bài (worker chia nguồn theo nó); slot: số thứ tự trong chương (giao diện nhóm theo nó).
                    items.addObject().put("index", index++).put("module", m).put("lesson", lessonIndex).put("slot", slot).put("type", entry.path("type").asText())
                            .put("topic", entry.path("topic").asText()).put("status", "PENDING");
                }
                lessonIndex++;
                slot++;
            }
        }
        return new Plan(items, lessons, index);
    }

    /**
     * "Nhờ AI điền theo mẫu" (C2): tạo thẳng job COURSE từ khung của một mẫu đã xuất bản (hoặc khung giáo viên đã sửa), không cần job OUTLINE và không có chữ nguồn. Giữ đủ cổng của
     * {@link #requestContent}: AI bật, một job một lúc, {@code ai.studio_course_jobs_per_day}, {@code ai.studio_course_max_activities}. AI sinh được 12 dạng bài ({@link StudioJobService#COURSE_TYPES}; không có WRITING của bài thi và SPEAKING):
     * gợi ý loại khác bị tách ra, KHÔNG sinh, và nằm lại ở khoá nháp làm gợi ý "Làm theo mẫu" cho giáo viên tự soạn. Thế giới, ngôn ngữ dạy và cấp độ lấy từ mẫu.
     *
     * @param edited khung đã sửa (cùng hình với {@code outline} của mẫu), null là dùng khung gốc
     * @throws ApiException 503 {@code AI_OFF}; 404 {@code TEMPLATE_NOT_FOUND}; 400 {@code OUTLINE_INVALID}, {@code OUTLINE_TOO_LARGE}; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code RATE_LIMITED}
     */
    CourseJob requestFromTemplate(UUID centerId, UUID staffId, UUID templateId, JsonNode edited) {
        requireAi();
        CourseTemplates.Template template = templates.published(templateId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TEMPLATE_NOT_FOUND", "Không tìm thấy mẫu khoá học."));
        JsonNode source = edited == null || edited.isNull() ? template.outline() : edited;
        int max = settings.getInt("ai.studio_course_max_activities");
        ObjectNode all;
        try {
            // Làm sạch với mọi loại bài (khung có thể gợi ý cả loại AI không sinh được), rồi tách; tên và mô tả của khoá luôn là của mẫu.
            ObjectNode raw = source.isObject() ? ((ObjectNode) source).deepCopy() : json.createObjectNode();
            raw.put("title", template.title());
            raw.set("description", template.outline().path("description"));
            all = CourseOutlines.normalize(json, raw, CourseOutlines.ALL_TYPES, CourseOutlines.MAX_LESSONS * CourseOutlines.MAX_PER_LEVEL, false);
        } catch (CourseOutlines.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        }
        ArrayNode leftovers = json.createArrayNode();
        for (JsonNode module : all.path("modules")) {
            for (JsonNode lesson : module.path("lessons")) {
                ArrayNode keep = json.createArrayNode();
                ArrayNode rest = leftovers.addArray();
                for (JsonNode entry : lesson.path("plan")) {
                    (StudioJobService.COURSE_TYPES.contains(entry.path("type").asText()) ? keep : rest).add(entry);
                }
                ((ObjectNode) lesson).set("plan", keep);
            }
        }
        ObjectNode outline;
        boolean anyAi = false;
        for (JsonNode module : all.path("modules")) {
            for (JsonNode lesson : module.path("lessons")) {
                anyAi |= !lesson.path("plan").isEmpty();
            }
        }
        if (!anyAi) {
            // Khung chỉ gợi ý loại AI không soạn được (bài đọc, bài viết, lập trình...): nói rõ thay vì "cần ít nhất một bài tập".
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_NO_AI_ACTIVITIES", "Mẫu này không có gợi ý bài tập nào AI soạn được.");
        }
        try {
            outline = CourseOutlines.normalize(json, all, StudioJobService.COURSE_TYPES, max);
        } catch (CourseOutlines.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        limiter.check(RateLimiter.key("ai-studio-course:center", centerId.toString()), settings.getInt("ai.studio_course_jobs_per_day"), DAY);

        Plan plan = plan(outline);
        ObjectNode params = json.createObjectNode();
        String level = template.levels().isEmpty() ? null : template.levels().get(0);
        params.put("subject", template.title().length() > 60 ? template.title().substring(0, 60) : template.title());
        if (level != null) {
            params.put("level", level.length() > 20 ? level.substring(0, 20) : level);
        }
        params.put("instructionLanguage", template.teachingLanguage());
        params.put("contentLanguage", template.teachingLanguage());
        params.set("outline", outline);
        params.set("lessons", plan.lessons());
        // Thế giới, cấp độ của mẫu và gợi ý còn lại cho `apply` (fromCourseJob).
        ObjectNode fromTemplate = params.putObject("template");
        fromTemplate.put("id", templateId.toString()).put("world", template.world());
        template.levels().forEach(l -> fromTemplate.withArray("levels").add(l));
        params.set("templatePlans", leftovers);
        UUID id;
        try {
            id = tx.execute(status -> insertRow(centerId, staffId, "COURSE", null, params, null, json.createObjectNode().set("items", plan.items()), "ai.studio_course_from_template",
                    Map.of("templateId", templateId.toString(), "activities", plan.total())));
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
        return get(centerId, id);
    }

    /**
     * @throws ApiException 503 {@code AI_OFF}; 404 {@code COURSE_NOT_FOUND}; 400 {@code SAME_LANGUAGE}, {@code COURSE_EMPTY}, {@code COURSE_TOO_LARGE}; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code RATE_LIMITED}
     */
    CourseJob requestTranslate(UUID centerId, UUID staffId, UUID courseId, String targetLanguage) {
        requireAi();
        StudioDrafts.SourceCourse course = drafts.course(centerId, courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (targetLanguage.equals(course.teachingLanguage())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_LANGUAGE", "Khoá này đã dạy bằng ngôn ngữ đó. Chọn ngôn ngữ khác để dịch.");
        }
        int max = settings.getInt("ai.studio_course_max_activities");
        if (course.activityCount() == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COURSE_EMPTY", "Khoá chưa có bài tập nào để dịch.");
        }
        if (course.activityCount() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COURSE_TOO_LARGE", "Mỗi lần dịch tối đa " + max + " bài tập (khoá có " + course.activityCount() + ").");
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        limiter.check(RateLimiter.key("ai-studio-course:center", centerId.toString()), settings.getInt("ai.studio_course_jobs_per_day"), DAY);

        ArrayNode items = json.createArrayNode();
        ObjectNode tree = json.createObjectNode();
        tree.put("title", course.title());
        tree.put("description", course.description());
        tree.put("world", course.world());
        tree.set("levels", json.valueToTree(course.levels()));
        ArrayNode modules = tree.putArray("modules");
        int index = 0;
        for (int m = 0; m < course.modules().size(); m++) {
            ObjectNode module = modules.addObject().put("title", course.modules().get(m).title());
            ArrayNode lessons = module.putArray("lessons");
            for (StudioDrafts.SourceLesson lesson : course.modules().get(m).lessons()) {
                ObjectNode l = lessons.addObject().put("title", lesson.title()).put("kind", lesson.kind()).put("first", index).put("count", lesson.activities().size());
                if (lesson.timeLimitMinutes() == null) {
                    l.putNull("timeLimitMinutes");
                } else {
                    l.put("timeLimitMinutes", lesson.timeLimitMinutes());
                }
                for (StudioDrafts.SourceActivity a : lesson.activities()) {
                    ObjectNode source = json.createObjectNode().put("type", a.type()).put("title", a.title()).put("hintEnabled", a.hintEnabled());
                    if (a.points() == null) {
                        source.putNull("points");
                    } else {
                        source.put("points", a.points());
                    }
                    source.put("section", a.section());
                    source.set("content", a.content());
                    items.addObject().put("index", index).put("module", m).put("lesson", lessons.size() - 1).put("type", a.type()).put("status", "PENDING").set("source", source);
                    index++;
                }
            }
        }
        ObjectNode params = json.createObjectNode().put("targetLanguage", targetLanguage);
        params.set("tree", tree);
        UUID id;
        try {
            id = tx.execute(status -> {
                UUID created = insertRow(centerId, staffId, "TRANSLATE", courseId, params, null, json.createObjectNode().set("items", items), "ai.studio_translate",
                        Map.of("courseId", courseId.toString(), "targetLanguage", targetLanguage, "activities", course.activityCount()));
                return created;
            });
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
        return get(centerId, id);
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    CourseJob get(UUID centerId, UUID jobId) {
        return jdbc.sql("""
                        SELECT id, kind, status, course_id, params::text AS params, result::text AS result, error_code, created_at, finished_at
                          FROM ai_studio_jobs WHERE id = :id AND center_id = :center AND kind <> 'GENERATE'""")
                .param("id", jobId).param("center", centerId).query(this::map).optional().orElseThrow(StudioCourseService::notFound);
    }

    private CourseJob map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        String kind = rs.getString("kind");
        JsonNode params = read(rs.getString("params"));
        JsonNode result = read(rs.getString("result"));
        java.sql.Timestamp finished = rs.getTimestamp("finished_at");
        boolean over = finished != null;
        List<Item> items = new ArrayList<>();
        int done = 0;
        int failed = 0;
        for (JsonNode item : result.path("items")) {
            String status = item.path("status").asText();
            if ("DONE".equals(status) || "KEPT".equals(status)) {
                done++;
            } else if ("FAILED".equals(status)) {
                failed++;
            }
            JsonNode shown = item.has("activity") ? item.path("activity") : item.path("source");
            String title = shown.path("title").isTextual() ? shown.path("title").asText() : item.path("topic").asText("");
            // Bài chưa xong của job còn chạy không phải lỗi: chỉ hiện lỗi khi job đã kết thúc.
            items.add(new Item(item.path("index").asInt(), item.path("module").asInt(), item.path(item.has("slot") ? "slot" : "lesson").asInt(), item.path("type").asText(), title, status,
                    over && "FAILED".equals(status) ? item.path("errorCode").asText("FAILED") : null));
        }
        JsonNode structure = "COURSE".equals(kind) ? params.path("outline") : "TRANSLATE".equals(kind) ? params.path("tree") : null;
        JsonNode outline = "OUTLINE".equals(kind) && result.has("outline") ? result.path("outline") : null;
        String applied = result.path("applied").asText(null);
        return new CourseJob(rs.getObject("id", UUID.class), kind, rs.getString("status"), outline, structure, items.size(), done, over ? failed : 0, items,
                "TRANSLATE".equals(kind) ? rs.getObject("course_id", UUID.class) : null, "TRANSLATE".equals(kind) ? params.path("targetLanguage").asText() : null,
                applied == null ? null : UUID.fromString(applied), rs.getString("error_code"), rs.getTimestamp("created_at").toInstant(), over ? finished.toInstant() : null);
    }

    // ── Tạo khoá ──────────────────────────────────────────────────────────────

    /**
     * Dựng khoá nháp từ kết quả job COURSE hay TRANSLATE đã xong, MỘT transaction. Gọi lại thì trả đúng khoá đã tạo (không tạo hai khoá).
     *
     * @throws ApiException 404 {@code JOB_NOT_FOUND}; 409 {@code JOB_NOT_READY}; và các lỗi của Studio ({@code CENTER_NOT_EDITABLE}, {@code MODULE_LIMIT}, {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}, {@code ACTIVITY_INVALID})
     */
    Applied apply(UUID centerId, UUID staffId, UUID jobId) {
        Applied result = tx.execute(status -> {
            record Row(String kind, String status, String params, String result) {
            }
            Row row = jdbc.sql("SELECT kind, status, params::text AS params, result::text AS result FROM ai_studio_jobs WHERE id = :id AND center_id = :center AND kind IN ('COURSE', 'TRANSLATE') FOR UPDATE")
                    .param("id", jobId).param("center", centerId).query((rs, i) -> new Row(rs.getString("kind"), rs.getString("status"), rs.getString("params"), rs.getString("result"))).optional()
                    .orElseThrow(StudioCourseService::notFound);
            if (!"DONE".equals(row.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "JOB_NOT_READY", "Công việc AI chưa xong.");
            }
            JsonNode p = read(row.params());
            ObjectNode r = (ObjectNode) read(row.result());
            if (r.hasNonNull("applied")) {
                return new Applied(UUID.fromString(r.path("applied").asText()), r.path("appliedActivities").asInt(), r.path("appliedSkipped").asInt());
            }
            int[] counts = new int[2];
            StudioDrafts.CourseDraft draft = "COURSE".equals(row.kind()) ? fromCourseJob(p, r, counts) : fromTranslateJob(p, r, counts);
            UUID courseId = drafts.createCourse(centerId, staffId, draft);
            r.put("applied", courseId.toString()).put("appliedActivities", counts[0]).put("appliedSkipped", counts[1]);
            jdbc.sql("UPDATE ai_studio_jobs SET result = CAST(:result AS jsonb) WHERE id = :id").param("result", r.toString()).param("id", jobId).update();
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.studio_course_apply", "ai_studio_job", jobId.toString(),
                    Map.of("kind", row.kind(), "courseId", courseId.toString(), "activities", counts[0], "skipped", counts[1]));
            return new Applied(courseId, counts[0], counts[1]);
        });
        return result;
    }

    private StudioDrafts.CourseDraft fromCourseJob(JsonNode p, JsonNode result, int[] counts) {
        Map<Integer, List<StudioDrafts.ActivityDraft>> byLesson = new LinkedHashMap<>();
        for (JsonNode item : result.path("items")) {
            if ("DONE".equals(item.path("status").asText())) {
                byLesson.computeIfAbsent(item.path("lesson").asInt(), k -> new ArrayList<>()).add(activity(item.path("activity"), false));
                counts[0]++;
            } else {
                counts[1]++;
            }
        }
        List<StudioDrafts.ModuleDraft> modules = new ArrayList<>();
        int lessonIndex = 0;
        for (JsonNode module : p.path("outline").path("modules")) {
            List<StudioDrafts.LessonDraft> lessons = new ArrayList<>();
            for (JsonNode lesson : module.path("lessons")) {
                // Job dựng từ mẫu (C2): gợi ý còn lại là các bài AI không soạn được (dạng ngoài năm dạng AI), để giáo viên tự làm trong Studio.
                JsonNode leftover = p.path("templatePlans").path(lessonIndex);
                lessons.add(new StudioDrafts.LessonDraft(lesson.path("title").asText(), "STANDARD", null, leftover.isArray() ? leftover : null,
                        byLesson.getOrDefault(lessonIndex++, List.of())));
            }
            modules.add(new StudioDrafts.ModuleDraft(module.path("title").asText(), lessons));
        }
        List<String> levels = new ArrayList<>();
        if (p.path("template").path("levels").isArray()) {
            p.path("template").path("levels").forEach(l -> levels.add(l.asText()));
        } else if (p.path("level").isTextual()) {
            levels.add(p.path("level").asText());
        }
        String world = p.path("template").path("world").asText(null);
        return new StudioDrafts.CourseDraft(p.path("outline").path("title").asText(), p.path("outline").path("description").asText(null), p.path("contentLanguage").asText("en"), levels, world, modules);
    }

    private StudioDrafts.CourseDraft fromTranslateJob(JsonNode p, JsonNode result, int[] counts) {
        JsonNode tree = p.path("tree");
        JsonNode items = result.path("items");
        List<StudioDrafts.ModuleDraft> modules = new ArrayList<>();
        for (JsonNode module : tree.path("modules")) {
            List<StudioDrafts.LessonDraft> lessons = new ArrayList<>();
            for (JsonNode lesson : module.path("lessons")) {
                List<StudioDrafts.ActivityDraft> activities = new ArrayList<>();
                int first = lesson.path("first").asInt();
                for (int i = first; i < first + lesson.path("count").asInt(); i++) {
                    JsonNode item = items.get(i);
                    boolean translated = item.has("activity");
                    // Bài chưa dịch được (AI lỗi): khoá mới giữ bản gốc, để cấu trúc đủ; giáo viên dịch tay.
                    activities.add(activity(translated ? item.path("activity") : item.path("source"), true));
                    counts[0]++;
                    if (!translated || "KEPT".equals(item.path("status").asText()) || "FAILED".equals(item.path("status").asText())) {
                        counts[1]++;
                    }
                }
                lessons.add(new StudioDrafts.LessonDraft(lesson.path("title").asText(), lesson.path("kind").asText("STANDARD"),
                        lesson.path("timeLimitMinutes").isInt() ? lesson.path("timeLimitMinutes").asInt() : null, null, activities));
            }
            modules.add(new StudioDrafts.ModuleDraft(module.path("title").asText(), lessons));
        }
        String target = p.path("targetLanguage").asText();
        String title = tree.path("title").asText() + " (" + target.toUpperCase(java.util.Locale.ROOT) + ")";
        List<String> levels = new ArrayList<>();
        tree.path("levels").forEach(l -> levels.add(l.asText()));
        return new StudioDrafts.CourseDraft(title.length() > CourseOutlines.MAX_TITLE ? title.substring(0, CourseOutlines.MAX_TITLE) : title, tree.path("description").asText(null), target, levels,
                tree.path("world").asText(null), modules);
    }

    private static StudioDrafts.ActivityDraft activity(JsonNode a, boolean withHint) {
        return new StudioDrafts.ActivityDraft(a.path("type").asText(), a.path("title").asText(), a.path("points").isInt() ? a.path("points").asInt() : null,
                a.path("section").isTextual() ? a.path("section").asText() : null, withHint && a.path("hintEnabled").asBoolean(false), a.path("content"));
    }

    // ── Dùng chung ────────────────────────────────────────────────────────────

    private void requireAi() {
        if (!jobs.status().available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_OFF", "Tính năng AI đang tắt.");
        }
    }

    private List<String> types(List<String> requested) {
        List<String> types = requested == null || requested.isEmpty() ? new ArrayList<>(new TreeSet<>(StudioJobService.TRANSLATE_TYPES)) : new ArrayList<>(new TreeSet<>(requested));
        for (String type : types) {
            if (!StudioJobService.COURSE_TYPES.contains(type)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "Chưa hỗ trợ sinh loại " + type + ". Hiện có: " + String.join(", ", new TreeSet<>(StudioJobService.COURSE_TYPES)) + ".");
            }
        }
        return types;
    }

    private UUID insert(UUID centerId, UUID staffId, String kind, UUID courseId, Map<String, Object> params, String source, ObjectNode result, String action, Map<String, Object> audited) {
        try {
            return tx.execute(status -> insertRow(centerId, staffId, kind, courseId, json.valueToTree(params), source, result, action, audited));
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
    }

    /** Trong transaction của người gọi. Nhật ký chỉ ghi số liệu, không ghi nội dung nguồn. */
    private UUID insertRow(UUID centerId, UUID staffId, String kind, UUID courseId, JsonNode params, String source, JsonNode result, String action, Map<String, Object> audited) {
        UUID id = jdbc.sql("""
                        INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, kind, params, source_text, result)
                        VALUES (:center, :staff, :course, :kind, CAST(:params AS jsonb), :source, CAST(:result AS jsonb)) RETURNING id""")
                .param("center", centerId).param("staff", staffId).param("course", courseId).param("kind", kind).param("params", params.toString()).param("source", source)
                .param("result", result.toString()).query(UUID.class).single();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, action, "ai_studio_job", id.toString(), audited);
        return id;
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON của job AI hỏng", e);
        }
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Không tìm thấy công việc AI.");
    }
}
