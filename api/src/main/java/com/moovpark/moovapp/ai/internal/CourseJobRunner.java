package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseOutlines;
import com.moovpark.moovapp.content.ProjectTexts;
import com.moovpark.moovapp.content.StudioDrafts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Worker của ba loại job cả khoá (B19b), chạy trong {@link StudioJobProcessor} sau khi {@link StudioJobStore} đã nhận job. Cùng nguyên tắc với sinh bài: lời gọi AI nằm NGOÀI transaction, kết quả ghi
 * ngay từng bài nên lần thử lại chỉ gọi tiếp các bài chưa xong (không trả tiền AI hai lần), lỗi bất ngờ ở một bài không làm mất các bài đã xong.
 * <ul>
 *   <li>{@code OUTLINE}: MỘT lần gọi lập dàn bài; chữ nguồn được giữ lại cho bước sinh bài.</li>
 *   <li>{@code COURSE}: sinh từng bài tập theo kế hoạch của dàn bài đã sửa; mỗi bài học nhận ĐOẠN nguồn của riêng nó ({@link StudioJobProcessor#segment}).</li>
 *   <li>{@code TRANSLATE}: dịch tên (khoá, mô tả, chương, bài học) rồi từng bài của khoá nguồn; bài chưa dịch được (loại chưa hỗ trợ, AI lỗi) vẫn nằm trong {@code result} để khoá giữ bản
 *   gốc.</li>
 * </ul>
 */
@Component
class CourseJobRunner {

    private static final Logger log = LoggerFactory.getLogger(CourseJobRunner.class);
    /** Số ô tên mỗi lượt gọi ai-service ({@code texts/translate}), bằng một lượt gọi model bên đó. */
    static final int TITLES_PER_CALL = 40;

    private final StudioJobStore store;
    private final ObjectMapper json;
    private final AiGateway gateway;
    private final StudioDrafts drafts;

    CourseJobRunner(StudioJobStore store, ObjectMapper json, AiGateway gateway, StudioDrafts drafts) {
        this.store = store;
        this.json = json;
        this.gateway = gateway;
        this.drafts = drafts;
    }

    void run(StudioJobStore.Claimed job) {
        switch (job.kind()) {
            case "OUTLINE" -> outline(job);
            case "COURSE" -> content(job);
            case "TRANSLATE" -> translate(job);
            default -> throw new IllegalStateException("Loại job AI lạ: " + job.kind());
        }
    }

    // ── Dàn bài ───────────────────────────────────────────────────────────────

    private void outline(StudioJobStore.Claimed job) {
        JsonNode p = store.parse(job.params());
        ObjectNode result = (ObjectNode) store.parse(job.result());
        List<String> types = new ArrayList<>();
        p.path("activityTypes").forEach(t -> types.add(t.asText()));
        AiGateway.OutlineInput input = new AiGateway.OutlineInput(text(p, "subject"), text(p, "level"), p.path("learnerAge").isInt() ? p.path("learnerAge").asInt() : null,
                p.path("instructionLanguage").asText("en"), p.path("contentLanguage").asText("en"), text(p, "topic"), text(p, "objective"), job.source(), text(p, "instructions"),
                sizes(p), types);
        AiGateway.GeneratedOutline generated;
        try {
            generated = gateway.generateOutline(UUID.randomUUID(), input);
        } catch (AiGatewayException e) {
            store.retryOrFail(job, e.code(), e.code(), StudioJobStore.PERMANENT.contains(e.code()));
            return;
        }
        ObjectNode outline;
        try {
            // Trần của MỘT lượt soạn là số bài tập đã yêu cầu (đã qua hạn mức lúc nhận), không phải trần nền tảng.
            outline = CourseOutlines.normalize(json, json.valueToTree(generated), Set.copyOf(types), input.activities());
        } catch (CourseOutlines.Invalid e) {
            // Dàn bài AI sai luật (thiếu bài, loại lạ): thử lại có thể ra bản khác, không phải lỗi vĩnh viễn.
            store.retryOrFail(job, "INVALID_OUTPUT", "INVALID_OUTPUT", false);
            return;
        }
        result.set("outline", outline);
        store.finish(job, result, "DONE", null, true);
    }

    /** Quy mô từng chương của job dàn bài; job tạo trước khi có quy mô từng chương chỉ có ba số đều. */
    private static List<AiGateway.ModuleSize> sizes(JsonNode p) {
        List<AiGateway.ModuleSize> sizes = new ArrayList<>();
        if (p.path("moduleSizes").isArray()) {
            p.path("moduleSizes").forEach(m -> sizes.add(new AiGateway.ModuleSize(m.path("lessons").asInt(), m.path("activitiesPerLesson").asInt())));
        } else {
            for (int m = 0; m < p.path("modules").asInt(); m++) {
                sizes.add(new AiGateway.ModuleSize(p.path("lessonsPerModule").asInt(), p.path("activitiesPerLesson").asInt()));
            }
        }
        return sizes;
    }

    // ── Sinh từng bài của cả khoá ─────────────────────────────────────────────

    private void content(StudioJobStore.Claimed job) {
        JsonNode p = store.parse(job.params());
        ObjectNode result = (ObjectNode) store.parse(job.result());
        JsonNode lessonsInfo = p.path("lessons");
        int totalLessons = lessonsInfo.size();
        int done = 0;
        boolean permanent = true;
        String lastCode = "FAILED";
        ArrayNode items = (ArrayNode) result.path("items");
        for (JsonNode node : items) {
            ObjectNode item = (ObjectNode) node;
            if ("DONE".equals(item.path("status").asText())) {
                done++;
                continue;
            }
            int lessonIndex = item.path("lesson").asInt();
            JsonNode lesson = lessonsInfo.path(lessonIndex);
            String part = StudioJobProcessor.segment(job.source(), lessonIndex, totalLessons);
            List<String> used = new ArrayList<>();
            for (JsonNode other : items) {
                if (other.path("lesson").asInt() == lessonIndex && "DONE".equals(other.path("status").asText())) {
                    used.add(other.path("activity").path("title").asText());
                }
            }
            String instructions = StudioJobProcessor.instructions(text(p, "instructions"), part != null && !part.equals(job.source()) ? lessonIndex + 1 : 0, totalLessons, used);
            AiGateway.ActivityDraftInput input = new AiGateway.ActivityDraftInput(item.path("type").asText(), "STANDARD", text(p, "subject"), text(p, "level"),
                    p.path("learnerAge").isInt() ? p.path("learnerAge").asInt() : null, p.path("instructionLanguage").asText("en"), p.path("contentLanguage").asText("en"),
                    item.path("topic").asText(), text(lesson, "objective"), part, instructions, null, null);
            String error = null;
            AiGateway.GeneratedActivity activity = null;
            try {
                activity = gateway.generateActivity(UUID.randomUUID(), input);
            } catch (AiGatewayException e) {
                error = e.code();
            } catch (RuntimeException e) {
                log.warn("Job tạo khoá {} bài {} lỗi: {}", job.id(), item.path("index").asInt(), e.getClass().getSimpleName());
                error = "FAILED";
            }
            if (activity != null) {
                Optional<JsonNode> normalized = drafts.normalize(activity.type(), activity.content());
                if (normalized.isEmpty() || !activity.type().equals(item.path("type").asText())) {
                    error = "INVALID_OUTPUT";
                } else {
                    item.put("status", "DONE").remove("errorCode");
                    item.set("activity", StudioJobProcessor.savedDraft(json, activity, normalized.get()));
                    done++;
                }
            }
            if (error != null) {
                item.put("status", "FAILED").put("errorCode", error);
                lastCode = error;
                permanent &= StudioJobStore.PERMANENT.contains(error);
            }
            store.save(job, result);
        }
        if (done > 0) {
            store.finish(job, result, "DONE", null, false);
        } else {
            store.retryOrFail(job, lastCode, lastCode, permanent);
        }
    }

    // ── Dịch khoá ─────────────────────────────────────────────────────────────

    private void translate(StudioJobStore.Claimed job) {
        JsonNode p = store.parse(job.params());
        ObjectNode result = (ObjectNode) store.parse(job.result());
        String target = p.path("targetLanguage").asText();
        translateTitles(job, p, result, target);
        int done = 0;
        boolean permanent = true;
        String lastCode = "FAILED";
        for (JsonNode node : result.path("items")) {
            ObjectNode item = (ObjectNode) node;
            String status = item.path("status").asText();
            if ("DONE".equals(status) || "KEPT".equals(status)) {
                done++;
                continue;
            }
            ObjectNode source = (ObjectNode) item.path("source");
            String type = source.path("type").asText();
            if (!StudioJobService.TRANSLATE_TYPES.contains(type)) {
                // Loại ai-service chưa dịch được (bài đọc, đáp số, hội thoại, bài viết, luyện nói): giữ bản gốc trong khoá mới, báo "giữ nguyên".
                item.put("status", "KEPT").remove("errorCode");
                item.set("activity", item.remove("source"));
                done++;
                store.save(job, result);
                continue;
            }
            AiGateway.GeneratedActivity translated = null;
            String error = null;
            boolean project = ProjectTexts.isProjectType(type);
            try {
                // Bài dự án (K9b): CHỈ đề bài và lời giải thích rời khỏi server; dự án mẫu, rubric, id, media ở lại.
                translated = gateway.translateActivity(UUID.randomUUID(), target, type, source.path("title").asText(),
                        project ? ProjectTexts.projection(source.path("content")) : source.path("content"));
            } catch (AiGatewayException e) {
                error = e.code();
            } catch (RuntimeException e) {
                log.warn("Job dịch khoá {} bài {} lỗi: {}", job.id(), item.path("index").asInt(), e.getClass().getSimpleName());
                error = "FAILED";
            }
            if (translated != null) {
                // Bài dự án: ghép chữ dịch vào BẢN GỐC (ProjectTexts.overlay bỏ mọi trường khác AI trả) rồi mới qua codec; đề lệch cấu trúc thì từ chối.
                boolean shapeOk = !project || ProjectTexts.sameShape(source.path("content").path("prompt"), translated.content().path("prompt"));
                Optional<JsonNode> content = !shapeOk ? Optional.empty()
                        : drafts.normalize(type, project ? ProjectTexts.overlay(source.path("content"), translated.content()) : translated.content());
                if (content.isEmpty() || !type.equals(translated.type())) {
                    error = "INVALID_OUTPUT";
                } else {
                    // Khoá ngoại ngữ: chữ em học giữ nguyên bản gốc, chỉ lấy tên và lời giải thích đã dịch (AI vẫn dịch cả bài, rồi ta bỏ phần chữ em học).
                    // Bài dự án luôn chỉ-hướng-dẫn dù khoá thuộc môn nào (đã ghép vào bản gốc ở trên).
                    JsonNode finalContent = !project && "INSTRUCTIONS".equals(p.path("scope").asText()) ? instructionsOnly(source.path("content"), content.get()) : content.get();
                    // Điểm, phần, Auto-Hint giữ của bài gốc: AI chỉ dịch chữ.
                    AiGateway.GeneratedActivity merged = new AiGateway.GeneratedActivity(type, translated.title(),
                            source.path("points").isInt() ? source.path("points").asInt() : null, source.path("section").isTextual() ? source.path("section").asText() : null, finalContent);
                    ObjectNode saved = StudioJobProcessor.savedDraft(json, merged, finalContent);
                    saved.put("hintEnabled", source.path("hintEnabled").asBoolean(false));
                    item.put("status", "DONE").remove("errorCode");
                    item.remove("source");
                    item.set("activity", saved);
                    done++;
                }
            }
            if (error != null) {
                item.put("status", "FAILED").put("errorCode", error);
                lastCode = error;
                permanent &= StudioJobStore.PERMANENT.contains(error);
            }
            store.save(job, result);
        }
        if (done > 0) {
            store.finish(job, result, "DONE", null, false);
        } else {
            store.retryOrFail(job, lastCode, lastCode, permanent);
        }
    }

    /**
     * Dịch các ô tên đã chọn lúc nhận job ({@code params.titles}: tên khoá, mô tả, chương, bài học còn trống) vào {@code result.titles} ({@code key → bản dịch}); {@code apply} ghi chúng vào ô
     * còn trống. Lần chạy lại chỉ dịch ô chưa có. Lượt lỗi không làm hỏng job: ô đó để trống, giáo viên dịch tay hoặc dịch lại.
     */
    private void translateTitles(StudioJobStore.Claimed job, JsonNode p, ObjectNode result, String target) {
        JsonNode wanted = p.path("titles");
        if (!wanted.isArray() || wanted.isEmpty()) {
            return;
        }
        ObjectNode translated = result.path("titles").isObject() ? (ObjectNode) result.path("titles") : result.putObject("titles");
        List<AiGateway.TextItem> left = new ArrayList<>();
        for (JsonNode title : wanted) {
            if (!translated.has(title.path("key").asText())) {
                left.add(new AiGateway.TextItem(title.path("key").asText(), title.path("text").asText(), title.path("max").asInt(200)));
            }
        }
        for (int from = 0; from < left.size(); from += TITLES_PER_CALL) {
            List<AiGateway.TextItem> chunk = left.subList(from, Math.min(left.size(), from + TITLES_PER_CALL));
            try {
                gateway.translateTexts(UUID.randomUUID(), target, chunk).forEach(t -> translated.put(t.key(), t.text()));
            } catch (AiGatewayException e) {
                log.warn("Job dịch khoá {}: lượt dịch tên lỗi {}", job.id(), e.code());
            } catch (RuntimeException e) {
                log.warn("Job dịch khoá {}: lượt dịch tên lỗi {}", job.id(), e.getClass().getSimpleName());
            }
            store.save(job, result);
        }
    }

    /** Nội dung gốc, chỉ thay {@code explanation} bằng bản đã dịch (nếu có): phần hướng dẫn của bài, còn chữ em học giữ nguyên. */
    private static JsonNode instructionsOnly(JsonNode base, JsonNode translated) {
        ObjectNode merged = base.deepCopy();
        if (translated.path("explanation").isTextual() && !translated.path("explanation").asText().isBlank()) {
            merged.put("explanation", translated.path("explanation").asText());
        }
        return merged;
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).isTextual() ? node.path(field).asText() : null;
    }
}
