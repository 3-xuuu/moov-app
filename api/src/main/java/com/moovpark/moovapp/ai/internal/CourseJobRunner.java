package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.ListeningScripts;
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
 *   <li>{@code EXAM} (Nhóm 12): sinh ngân hàng câu của MỘT đề thi theo kế hoạch độ khó đã xếp; mỗi câu một lần gọi AI, câu trùng đề bài với câu đã có bị bỏ.</li>
 *   <li>{@code TRANSLATE}: dịch tên (khoá, mô tả, chương, bài học) rồi từng bài của khoá nguồn; bài chưa dịch được (loại chưa hỗ trợ, AI lỗi) vẫn nằm trong {@code result} để khoá giữ bản
 *   gốc.</li>
 * </ul>
 */
@Component
class CourseJobRunner {

    private static final Logger log = LoggerFactory.getLogger(CourseJobRunner.class);
    /**
     * Trần một lượt gọi ai-service ({@code texts/translate}): số ô và số ký tự chữ gốc. Bên đó tách lượt gọi model ở 40 ô và 6.000 ký tự, mọi lượt model chung một hạn 55 giây: gửi quá thì dễ quá
     * giờ và mất cả lượt. Ô dài hơn 6.000 ký tự đi một mình.
     */
    static final int TITLES_PER_CALL = 40;
    static final int TITLE_CHARS_PER_CALL = 6_000;

    private final StudioJobStore store;
    private final ObjectMapper json;
    private final AiGateway gateway;
    private final StudioDrafts drafts;
    private final RestartWait restarts;

    CourseJobRunner(StudioJobStore store, ObjectMapper json, AiGateway gateway, StudioDrafts drafts, RestartWait restarts) {
        this.store = store;
        this.json = json;
        this.gateway = gateway;
        this.drafts = drafts;
        this.restarts = restarts;
    }

    void run(StudioJobStore.Claimed job) {
        switch (job.kind()) {
            case "OUTLINE" -> outline(job);
            case "COURSE" -> content(job);
            case "TRANSLATE" -> translate(job);
            case "EXAM" -> exam(job);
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
                p.path("instructionLanguage").asText("en"), p.path("contentLanguage").asText("en"), text(p, "topic"), text(p, "objective"), job.source(), outlineInstructions(p),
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
            ObjectNode raw = json.valueToTree(generated);
            // Giáo viên đã đặt tên khoá thì dùng đúng tên đó (qua cùng luật làm sạch của dàn bài), không lấy tên AI nghĩ.
            if (text(p, "courseTitle") != null) {
                raw.put("title", text(p, "courseTitle"));
            }
            // Soạn thêm vào một chương có sẵn: các bài học đi vào chương đó nên dàn bài mang đúng tên của nó.
            if (p.path("target").path("moduleTitle").isTextual() && raw.path("modules").path(0) instanceof ObjectNode module) {
                module.put("title", p.path("target").path("moduleTitle").asText());
            }
            outline = CourseOutlines.normalize(json, raw, Set.copyOf(types), input.activities());
        } catch (CourseOutlines.Invalid e) {
            // Dàn bài AI sai luật (thiếu bài, loại lạ): thử lại có thể ra bản khác, không phải lỗi vĩnh viễn.
            store.retryOrFail(job, "INVALID_OUTPUT", "INVALID_OUTPUT", false);
            return;
        }
        result.set("outline", outline);
        store.finish(job, result, "DONE", null, true);
    }

    /** Soạn tiếp vào khoá đã có: danh sách chương, bài học đã có đứng trước lời dặn, chỉ ở bước lập dàn bài (từng bài tập đã có chủ đề riêng nên không cần). */
    private static String outlineInstructions(JsonNode p) {
        String existing = text(p, "existing");
        String notes = text(p, "instructions");
        return existing == null ? notes : notes == null ? existing : existing + "\n" + notes;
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
        boolean retrying = result.has(StudioJobStore.RETRYING);
        RestartWait.Run calls = restarts.start(job, result);
        // Đợt trước của cùng lượt đã làm tới đâu: bài hỏng trước mốc này không gọi lại trong lượt này.
        int from = result.path(StudioJobStore.CURSOR).asInt(0);
        result.remove(StudioJobStore.CURSOR);
        int made = 0;
        for (int at = 0; at < items.size(); at++) {
            ObjectNode item = (ObjectNode) items.get(at);
            if ("DONE".equals(item.path("status").asText())) {
                done++;
                continue;
            }
            boolean failedForGood = "FAILED".equals(item.path("status").asText())
                    && StudioJobStore.permanent(item.path("errorCode").asText(), item.path("errorReason").asText(null));
            if (at < from) {
                if (!retrying && "FAILED".equals(item.path("status").asText())) {
                    lastCode = item.path("errorCode").asText(lastCode);
                    permanent &= failedForGood;
                }
                continue;
            }
            if ("FAILED".equals(item.path("status").asText()) && (retrying || failedForGood)) {
                // Lượt sinh lại chỉ làm các bài giáo viên chọn (đang PENDING); lượt thử lại của job bỏ qua bài gọi lại cũng hỏng như cũ.
                continue;
            }
            // ai-service vắng mặt lâu hơn một lần khởi động lại: các bài còn lại (vẫn PENDING) để lượt sau.
            if (calls.over()) {
                break;
            }
            int lessonIndex = item.path("lesson").asInt();
            JsonNode lesson = lessonsInfo.path(lessonIndex);
            boolean examLesson = lesson.path("exam").asBoolean(false);
            // Bài kiểm tra cuối chương không chiếm một phần nguồn riêng: nó ôn lại phần nguồn của các bài học trong chương. Chỉ bài học thường chia nguồn với nhau.
            int regularTotal = 0;
            int regularIndex = 0;
            for (int i = 0; i < totalLessons; i++) {
                if (!lessonsInfo.path(i).path("exam").asBoolean(false)) {
                    regularTotal++;
                    if (i < lessonIndex) {
                        regularIndex++;
                    }
                }
            }
            // Câu thứ mấy của bài kiểm tra: mỗi câu đọc một đoạn khác nhau của từng bài học.
            int turn = 0;
            int turns = 0;
            for (JsonNode other : items) {
                if (examLesson && other.path("lesson").asInt() == lessonIndex) {
                    turn += other.path("index").asInt() < item.path("index").asInt() ? 1 : 0;
                    turns++;
                }
            }
            String part = examLesson ? chapterSource(job.source(), lessonsInfo, lesson.path("module").asInt(), regularTotal, turn, turns)
                    : StudioJobProcessor.sourcePart(job.source(), lesson.path("source_range"), regularIndex, regularTotal);
            if (item.path("dropSource").asBoolean(false)) {
                part = null;
            }
            List<String> used = new ArrayList<>();
            for (JsonNode other : items) {
                if (other.path("lesson").asInt() == lessonIndex && "DONE".equals(other.path("status").asText())) {
                    used.add(other.path("activity").path("title").asText());
                }
            }
            String teacher = examLesson ? difficultyNote("medium") + (text(p, "instructions") == null ? "" : " " + text(p, "instructions")) : text(p, "instructions");
            String instructions = StudioJobProcessor.instructions(teacher, !examLesson && part != null && !part.equals(job.source()) ? regularIndex + 1 : 0, regularTotal, used);
            AiGateway.ActivityDraftInput input = new AiGateway.ActivityDraftInput(item.path("type").asText(), examLesson ? "EXAM" : "STANDARD", text(p, "subject"), text(p, "level"),
                    p.path("learnerAge").isInt() ? p.path("learnerAge").asInt() : null, p.path("instructionLanguage").asText("en"), StudioJobService.contentLanguage(item.path("type").asText(), p),
                    item.path("topic").asText(), text(lesson, "objective"), part, instructions, null, null, examLesson ? "MEDIUM" : null, examLesson ? avoid(items, lessonIndex) : null)
                    .withMedia(SourceImages.forPart(p.path("media"), part, job.source()));
            if (retrying) {
                store.countRetry(job, result, item);
            }
            String error = null;
            AiGateway.GeneratedActivity activity = null;
            String detail = null;
            FailureHelp help = FailureHelp.NONE;
            boolean unavailable = false;
            try {
                activity = calls.call(() -> gateway.generateActivity(UUID.randomUUID(), input));
            } catch (AiGatewayException e) {
                error = e.code();
                detail = e.detail();
                help = e.help();
                unavailable = e.unavailable();
            } catch (StudioJobStore.LostClaim e) {
                throw e;
            } catch (RuntimeException e) {
                log.warn("Job tạo khoá {} bài {} lỗi: {}", job.id(), item.path("index").asInt(), e.getClass().getSimpleName());
                error = "FAILED";
            }
            if (activity != null) {
                Optional<JsonNode> normalized = drafts.normalize(activity.type(), activity.content());
                if (normalized.isEmpty() || !activity.type().equals(item.path("type").asText())) {
                    error = "INVALID_OUTPUT";
                } else {
                    StudioJobStore.clearFailure(item);
                    item.put("status", "DONE");
                    item.set("activity", StudioJobProcessor.savedDraft(json, activity, normalized.get()));
                    done++;
                }
            }
            if (unavailable) {
                // Bài chưa được soạn lần nào: giữ PENDING chứ không phải bài hỏng.
                lastCode = error;
                permanent = false;
                if (retrying) {
                    StudioJobStore.refundRetry(item);
                }
            } else if (error != null) {
                StudioJobStore.recordFailure(item, error, help);
                StudioJobProcessor.setDetail(item, detail);
                StudioJobProcessor.logRejected(log, job.id(), item, detail);
                lastCode = error;
                permanent &= StudioJobStore.permanent(error, help.reason());
            }
            made++;
            if (made >= CALLS_PER_SLICE && !calls.over() && hasMore(items, at + 1, retrying)) {
                store.nextSlice(job, result, at + 1);
                return;
            }
            saveProgress(job, result, items.size(), made);
        }
        // Đợt nối tiếp luôn ghi lại lần cuối, để mốc của đợt trước không còn trong result khi job được thử lại.
        if (from > 0 || items.size() > SAVE_EVERY_ITEM_UP_TO) {
            store.save(job, result);
        }
        boolean waiting = false;
        for (JsonNode node : items) {
            waiting |= "PENDING".equals(node.path("status").asText());
        }
        if (waiting && !store.lastTry(job)) {
            store.retryOrFail(job, lastCode, lastCode, false);
            return;
        }
        if (waiting) {
            for (JsonNode node : items) {
                if ("PENDING".equals(node.path("status").asText())) {
                    StudioJobStore.recordFailure((ObjectNode) node, "UPSTREAM_ERROR", FailureHelp.NONE);
                }
            }
            store.save(job, result);
        }
        if (done > 0) {
            result.remove(StudioJobStore.RETRYING);
            // Còn bài lỗi thì giữ chữ nguồn cho lần sinh lại; AiMaintenance hay lúc áp dụng sẽ xoá.
            store.finish(job, result, "DONE", null, done < items.size());
        } else {
            store.retryOrFail(job, lastCode, lastCode, permanent);
        }
    }

    /** Số lần gọi AI của một đợt. Job lớn hơn trả về hàng đợi sau mỗi đợt: chỉ có một worker, không để một khoá 2.500 bài tập giữ nó nhiều giờ. */
    static final int CALLS_PER_SLICE = 25;
    /** Job tới cỡ này ghi tiến độ sau từng bài; lớn hơn thì ghi mỗi {@link #SAVE_STEP} bài, vì mỗi lần ghi là chép lại cả {@code result} hàng MB. */
    private static final int SAVE_EVERY_ITEM_UP_TO = 500;
    private static final int SAVE_STEP = 5;

    private void saveProgress(StudioJobStore.Claimed job, ObjectNode result, int size, int made) {
        if (size <= SAVE_EVERY_ITEM_UP_TO || made % SAVE_STEP == 0) {
            store.save(job, result);
        }
    }

    /** Sau vị trí {@code from} còn bài nào cần gọi AI trong lượt này không. */
    private static boolean hasMore(ArrayNode items, int from, boolean retrying) {
        for (int i = from; i < items.size(); i++) {
            JsonNode item = items.get(i);
            String status = item.path("status").asText();
            if (!"DONE".equals(status) && !("FAILED".equals(status)
                    && (retrying || StudioJobStore.permanent(item.path("errorCode").asText(), item.path("errorReason").asText(null))))) {
                return true;
            }
        }
        return false;
    }

    /** Trần chữ nguồn gửi kèm mỗi câu của bài kiểm tra cuối chương: phần nguồn của cả chương có thể rất dài. */
    static final int CHAPTER_SOURCE_MAX = 200_000;
    /** Trần lớn nhất của {@code ai.studio_source_max_chars}: chữ chương cộng tài liệu không vượt mức ai-service đã nhận. */
    private static final int SOURCE_CEILING = 500_000;
    private static final String CHAPTER_NOTE = " The source includes lessons already taught in this course: write a NEW question that tests them, and never copy a question or its options from the source.";

    /**
     * Nguồn của bài kiểm tra cuối chương = các phần nguồn của những bài học thường trong chương đó (cùng cách chia như lúc sinh bài), trong trần {@link #CHAPTER_SOURCE_MAX} chia đều cho các bài.
     * Bài dài hơn phần được chia thì câu thứ {@code turn} (từ 0, trong {@code turns} câu) đọc đoạn thứ {@code turn} của bài: cả đề đi từ đầu tới cuối bài thay vì chỉ hỏi đoạn đầu. Null nếu không có nguồn.
     */
    static String chapterSource(String source, JsonNode lessonsInfo, int module, int regularTotal, int turn, int turns) {
        if (source == null) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        int regular = 0;
        for (JsonNode info : lessonsInfo) {
            if (info.path("exam").asBoolean(false)) {
                continue;
            }
            if (info.path("module").asInt(-1) == module) {
                String segment = StudioJobProcessor.sourcePart(source, info.path("source_range"), regular, regularTotal);
                if (segment != null && !segment.isBlank()) {
                    parts.add(segment.strip());
                }
            }
            regular++;
        }
        // Bài không có source_range trong nguồn ngắn nhận CẢ nguồn: các phần giống hệt nhau chỉ gửi một lần, không thì mỗi bản chỉ còn một mẩu.
        parts = new ArrayList<>(parts.stream().distinct().toList());
        int[] take = StudioJobService.shares(parts, CHAPTER_SOURCE_MAX);
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);
            int raw = turns > 1 ? (int) ((long) (part.length() - take[i]) * turn / (turns - 1)) : 0;
            // Lùi về đầu từ để AI không đọc nửa chữ, giữ nguyên điểm cuối nên không mất chữ nào; chữ không có khoảng trắng thì thôi sau 200 ký tự.
            int from = raw;
            while (from > Math.max(0, raw - 200) && !Character.isWhitespace(part.charAt(from - 1))) {
                from--;
            }
            // Không bắt đầu giữa cặp surrogate (emoji, ký hiệu toán ngoài BMP).
            if (from > 0 && Character.isLowSurrogate(part.charAt(from))) {
                from--;
            }
            parts.set(i, StudioJobService.cut(part.substring(from), take[i] + raw - from));
        }
        return parts.isEmpty() ? null : String.join("\n\n", parts);
    }

    // ── Ngân hàng câu của một đề thi ──────────────────────────────────────────

    /** Lời dặn độ khó gửi tới AI qua {@code instructions} (ai-service chưa có trường {@code difficulty}: xem {@code docs/AI_SERVICE_YEU_CAU_SINH_BAI_VA_HINT.md} mục 7). Đặt ĐẦU chỉ dẫn để không bị cắt khi chỉ dẫn quá dài. */
    static String difficultyNote(String difficulty) {
        String base = "Write a self-contained exam question that never refers to other questions or to \"the text above\". ";
        return base + switch (difficulty) {
            case "easy" -> "Difficulty EASY: test recall or recognition of one basic fact, one step, no tricky wording.";
            case "hard" -> "Difficulty HARD: test multi-step reasoning or telling apart close options, with plausible wrong answers.";
            default -> "Difficulty MEDIUM: test understanding or applying one idea in a new situation, at most two steps.";
        };
    }

    private static String stem(String text) {
        return text == null ? "" : text.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    /** Chữ của chính câu hỏi (đề bài hay đoạn chữ có chỗ trống), để so trùng: tên bài chỉ là nhãn ngắn và hay lặp ("Present simple quiz"). Không có thì dùng cả nội dung. */
    static String questionText(JsonNode content) {
        StringBuilder text = new StringBuilder();
        JsonNode prompt = content.path("prompt");
        if (prompt.isArray()) {
            prompt.forEach(block -> text.append(block.path("markdown").asText("")).append(' '));
        } else if (prompt.isTextual()) {
            text.append(prompt.asText());
        }
        if (content.path("text").isTextual()) {
            text.append(content.path("text").asText());
        }
        return text.isEmpty() ? content.toString() : text.toString();
    }

    private void exam(StudioJobStore.Claimed job) {
        JsonNode p = store.parse(job.params());
        ObjectNode result = (ObjectNode) store.parse(job.result());
        ArrayNode items = (ArrayNode) result.path("items");
        int total = items.size();
        boolean retrying = result.has(StudioJobStore.RETRYING);
        int done = 0;
        boolean permanent = true;
        String lastCode = "FAILED";
        int streak = 0;
        RestartWait.Run calls = restarts.start(job, result);
        for (JsonNode node : items) {
            ObjectNode item = (ObjectNode) node;
            if ("DONE".equals(item.path("status").asText())) {
                done++;
                continue;
            }
            // Lượt soạn lại chỉ làm các câu giáo viên chọn (đang PENDING).
            if (retrying && "FAILED".equals(item.path("status").asText())) {
                continue;
            }
            // Ba lần liền cùng một lỗi của nhà cung cấp: dừng lượt này, các câu còn lại thử lại ở lượt sau (không gọi nốt hàng trăm lần vô ích).
            if (streak >= 3) {
                break;
            }
            int index = item.path("index").asInt();
            String part = item.path("dropSource").asBoolean(false) ? null : StudioJobProcessor.segment(job.source(), index, total);
            List<String> used = new ArrayList<>();
            for (JsonNode other : items) {
                if ("DONE".equals(other.path("status").asText())) {
                    used.add(other.path("activity").path("title").asText());
                }
            }
            // Câu gắn với một chương thì AI nhận chữ của chương đó, kèm đoạn tài liệu tải lên (nếu có).
            String chapter = item.path("chapter").isInt() ? p.path("exam").path("chapters").path(item.path("chapter").asInt()).path("text").asText(null) : null;
            String material = chapter == null ? part : part == null ? chapter : chapter + "\n\n" + StudioJobService.cut(part, SOURCE_CEILING - chapter.length() - 2);
            String teacher = difficultyNote(item.path("difficulty").asText()) + (chapter == null ? "" : CHAPTER_NOTE) + (text(p, "instructions") == null ? "" : " " + text(p, "instructions"));
            String instructions = StudioJobProcessor.instructions(teacher, part != null && !part.equals(job.source()) ? index + 1 : 0, total, used);
            // ai-service không nhận SPEAKING cho đề thi nên xin như câu của bài học (bài SPEAKING vào đề vẫn hợp lệ ở moov-app); máy chấm nói chỉ chấm tiếng Anh.
            boolean speaking = "SPEAKING".equals(item.path("type").asText());
            // Phần Viết có dạng đề: ai-service soạn đúng dạng và trả aiGuide, nhờ đó bài nộp được AI chấm nháp.
            String writingTask = "WRITING".equals(item.path("type").asText()) && item.path("part").isInt()
                    ? p.path("exam").path("parts").path(item.path("part").asInt()).path("writingTask").asText(null) : null;
            AiGateway.ExamTask examTask = writingTask == null ? null : new AiGateway.ExamTask(writingTask.split("/", 2)[0], writingTask.split("/", 2)[1]);
            AiGateway.ActivityDraftInput input = new AiGateway.ActivityDraftInput(item.path("type").asText(), speaking ? "STANDARD" : "EXAM", text(p, "subject"), text(p, "level"),
                    p.path("learnerAge").isInt() ? p.path("learnerAge").asInt() : null, p.path("instructionLanguage").asText("en"), speaking || examTask != null ? "en" : p.path("contentLanguage").asText("en"),
                    item.path("topic").isTextual() ? item.path("topic").asText() : text(p, "topic"), text(p, "objective"), material, instructions, null, null, item.path("difficulty").asText("medium").toUpperCase(java.util.Locale.ROOT), avoid(items, -1), examTask)
                    .withMedia(SourceImages.forPart(p.path("media"), part, job.source()));
            if (retrying) {
                store.countRetry(job, result, item);
            }
            String error = null;
            AiGateway.GeneratedActivity activity = null;
            String detail = null;
            FailureHelp help = FailureHelp.NONE;
            boolean unavailable = false;
            try {
                activity = calls.call(() -> gateway.generateActivity(UUID.randomUUID(), input));
            } catch (AiGatewayException e) {
                unavailable = e.unavailable();
                error = e.code();
                detail = e.detail();
                help = e.help();
            } catch (StudioJobStore.LostClaim e) {
                throw e;
            } catch (RuntimeException e) {
                log.warn("Job tạo đề {} câu {} lỗi: {}", job.id(), index, e.getClass().getSimpleName());
                error = "FAILED";
            }
            if (activity != null) {
                Optional<JsonNode> normalized = drafts.normalize(activity.type(), activity.content());
                if (normalized.isEmpty() || !activity.type().equals(item.path("type").asText())) {
                    error = "INVALID_OUTPUT";
                } else if (duplicate(items, normalized.get())) {
                    // Ngân hàng không có hai câu cùng đề bài: câu trùng bỏ đi (nhóm đó ít hơn một câu, luật bốc tự co lại lúc dựng đề).
                    error = "DUPLICATE";
                } else {
                    StudioJobStore.clearFailure(item);
                    item.put("status", "DONE");
                    item.set("activity", StudioJobProcessor.savedDraft(json, activity, normalized.get()));
                    done++;
                }
            }
            if (error != null) {
                StudioJobStore.recordFailure(item, error, help);
                StudioJobProcessor.setDetail(item, detail);
                StudioJobProcessor.logRejected(log, job.id(), item, detail);
                // Chưa gọi được AI thì không tính là một lượt soạn lại của giáo viên.
                if (retrying && unavailable) {
                    StudioJobStore.refundRetry(item);
                }
                // Chỉ lỗi của nhà cung cấp mới nối thành chuỗi: câu bị loại vì không hợp lệ, trùng hay AI soạn không nổi dạng đó là chuyện của từng câu.
                boolean ownFault = Set.of("DUPLICATE", "INVALID_OUTPUT").contains(error) || FailureHelp.TYPE_FAILED.equals(help.reason());
                streak = ownFault ? 0 : error.equals(lastCode) ? streak + 1 : 1;
                lastCode = error;
                permanent &= StudioJobStore.permanent(error, help.reason());
            } else {
                streak = 0;
            }
            store.save(job, result);
        }
        // Câu lỗi TẠM (dịch vụ AI lỗi, hết giờ) hay chưa kịp gọi thì thử lại cả job ở lượt sau (giữ câu đã xong); câu bị loại vì không hợp lệ hay trùng thì không đáng gọi lại.
        boolean retryable = false;
        for (JsonNode node : items) {
            String status = node.path("status").asText();
            String code = node.path("errorCode").asText("");
            if ("PENDING".equals(status) || !retrying && "FAILED".equals(status) && !Set.of("DUPLICATE", "INVALID_OUTPUT").contains(code)
                    && !StudioJobStore.permanent(code, node.path("errorReason").asText(null))) {
                retryable = true;
            }
        }
        if (done > 0 && !(retryable && !store.lastTry(job))) {
            result.remove(StudioJobStore.RETRYING);
            // Còn câu lỗi thì giữ chữ nguồn cho lần soạn lại; AiMaintenance hay lúc áp dụng sẽ xoá.
            store.finish(job, result, "DONE", null, done < total);
        } else {
            store.retryOrFail(job, lastCode, lastCode, done == 0 && permanent);
        }
    }

    /** Đề bài các câu ĐÃ có (mới nhất trước; {@code lessonIndex} >= 0 chỉ lấy bài học đó; tối đa {@link AiGateway#MAX_AVOID}) để AI không viết lại; gateway cắt mỗi câu còn {@link AiGateway#MAX_AVOID_CHARS} ký tự Unicode. */
    private static List<String> avoid(JsonNode items, int lessonIndex) {
        List<String> out = new ArrayList<>();
        for (int i = items.size() - 1; i >= 0 && out.size() < AiGateway.MAX_AVOID; i--) {
            JsonNode item = items.get(i);
            if (!"DONE".equals(item.path("status").asText()) || lessonIndex >= 0 && item.path("lesson").asInt() != lessonIndex) {
                continue;
            }
            String text = questionText(item.path("activity").path("content")).strip();
            if (!text.isEmpty()) {
                out.add(text); // gateway cắt độ dài (theo ký tự Unicode)
            }
        }
        return out;
    }

    private static boolean duplicate(ArrayNode items, JsonNode content) {
        String stem = stem(questionText(content));
        for (JsonNode other : items) {
            if (!"DONE".equals(other.path("status").asText())) {
                continue;
            }
            JsonNode saved = other.path("activity").path("content");
            if (content.equals(saved) || !stem.isEmpty() && stem.equals(stem(questionText(saved)))) {
                return true;
            }
        }
        return false;
    }

    // ── Dịch khoá ─────────────────────────────────────────────────────────────

    private void translate(StudioJobStore.Claimed job) {
        JsonNode p = store.parse(job.params());
        ObjectNode result = (ObjectNode) store.parse(job.result());
        String target = p.path("targetLanguage").asText();
        if (!result.has(StudioJobStore.CURSOR)) {
            translateTitles(job, p, result, target);
        }
        int done = 0;
        boolean permanent = true;
        String lastCode = "FAILED";
        RestartWait.Run calls = restarts.start(job, result);
        ArrayNode items = (ArrayNode) result.path("items");
        int from = result.path(StudioJobStore.CURSOR).asInt(0);
        result.remove(StudioJobStore.CURSOR);
        int made = 0;
        for (int at = 0; at < items.size(); at++) {
            ObjectNode item = (ObjectNode) items.get(at);
            String status = item.path("status").asText();
            if ("DONE".equals(status) || "KEPT".equals(status)) {
                done++;
                continue;
            }
            if (at < from) {
                if ("FAILED".equals(status)) {
                    lastCode = item.path("errorCode").asText(lastCode);
                    permanent &= StudioJobStore.PERMANENT.contains(lastCode);
                }
                continue;
            }
            ObjectNode source = (ObjectNode) item.path("source");
            String type = source.path("type").asText();
            if (!StudioJobService.TRANSLATE_TYPES.contains(type)) {
                // Loại ai-service chưa dịch được (bài đọc, đáp số, hội thoại, bài viết, luyện nói): giữ bản gốc trong khoá mới, báo "giữ nguyên".
                item.put("status", "KEPT").remove("errorCode");
                item.remove("errorDetail");
                item.set("activity", item.remove("source"));
                done++;
                store.save(job, result);
                continue;
            }
            AiGateway.GeneratedActivity translated = null;
            String error = null;
            String detail = null;
            boolean project = ProjectTexts.isProjectType(type);
            try {
                // Bài dự án (K9b): CHỈ đề bài và lời giải thích rời khỏi server; dự án mẫu, rubric, id, media ở lại.
                translated = calls.call(() -> gateway.translateActivity(UUID.randomUUID(), target, p.path("sourceLanguage").asText(null), type, source.path("title").asText(),
                        project ? ProjectTexts.projection(source.path("content")) : forTranslation(source.path("content"))));
            } catch (AiGatewayException e) {
                error = e.code();
                detail = e.detail();
            } catch (StudioJobStore.LostClaim e) {
                throw e;
            } catch (RuntimeException e) {
                log.warn("Job dịch khoá {} bài {} lỗi: {}", job.id(), item.path("index").asInt(), e.getClass().getSimpleName());
                error = "FAILED";
            }
            if (translated != null) {
                // Bài dự án: ghép chữ dịch vào BẢN GỐC (ProjectTexts.overlay bỏ mọi trường khác AI trả) rồi mới qua codec; đề lệch cấu trúc thì từ chối.
                boolean shapeOk = !project || ProjectTexts.sameShape(source.path("content").path("prompt"), translated.content().path("prompt"));
                JsonNode raw = project ? ProjectTexts.overlay(source.path("content"), translated.content()) : translated.content().deepCopy();
                // Bài nghe: lời băng dịch rồi thì file cũ đọc sai chữ.
                ListeningScripts.alignAudio(source.path("content"), raw);
                Optional<JsonNode> content = !shapeOk ? Optional.empty() : drafts.normalize(type, raw);
                if (content.isEmpty() || !type.equals(translated.type())) {
                    error = "INVALID_OUTPUT";
                } else {
                    // Khoá ngoại ngữ: chữ em học giữ nguyên bản gốc, chỉ lấy tên và lời giải thích đã dịch (AI vẫn dịch cả bài, rồi ta bỏ phần chữ em học).
                    // Bài dự án luôn chỉ-hướng-dẫn dù khoá thuộc môn nào (đã ghép vào bản gốc ở trên).
                    JsonNode finalContent = !project && "INSTRUCTIONS".equals(p.path("scope").asText()) ? instructionsOnly(source.path("content"), content.get()) : content.get();
                    // Điểm, phần, Auto-Hint giữ của bài gốc: AI chỉ dịch chữ.
                    AiGateway.GeneratedActivity merged = new AiGateway.GeneratedActivity(type, translated.title(),
                            source.path("points").isInt() ? source.path("points").asInt() : null, source.path("section").isTextual() ? source.path("section").asText() : null, finalContent);
                    ObjectNode saved = StudioJobProcessor.savedDraft(json, merged, finalContent, false);
                    saved.put("hintEnabled", source.path("hintEnabled").asBoolean(false));
                    item.put("status", "DONE").remove("errorCode");
                    item.remove("errorDetail");
                    item.remove("source");
                    item.set("activity", saved);
                    done++;
                }
            }
            if (error != null) {
                item.put("status", "FAILED").put("errorCode", error);
                StudioJobProcessor.setDetail(item, detail);
                StudioJobProcessor.logRejected(log, job.id(), item, detail);
                lastCode = error;
                permanent &= StudioJobStore.PERMANENT.contains(error);
            }
            made++;
            if (made >= CALLS_PER_SLICE && at + 1 < items.size()) {
                store.nextSlice(job, result, at + 1);
                return;
            }
            saveProgress(job, result, items.size(), made);
        }
        // Đợt nối tiếp luôn ghi lại lần cuối, để mốc của đợt trước không còn trong result khi job được thử lại.
        if (from > 0 || items.size() > SAVE_EVERY_ITEM_UP_TO) {
            store.save(job, result);
        }
        if (done > 0) {
            store.finish(job, result, "DONE", null, false);
        } else {
            store.retryOrFail(job, lastCode, lastCode, permanent);
        }
    }

    /**
     * Dịch các ô chữ rời đã chọn lúc nhận job ({@code params.titles}: tên khoá, mô tả, chương, bài học, lời mở đầu, giới thiệu khoá còn trống) vào {@code result.titles} ({@code key → bản dịch}); {@code apply} ghi chúng vào ô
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
        for (List<AiGateway.TextItem> chunk : textChunks(left)) {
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

    /** Chia các ô thành từng lượt gọi, giữ thứ tự, mỗi lượt không quá {@link #TITLES_PER_CALL} ô và {@link #TITLE_CHARS_PER_CALL} ký tự. */
    static List<List<AiGateway.TextItem>> textChunks(List<AiGateway.TextItem> items) {
        List<List<AiGateway.TextItem>> chunks = new ArrayList<>();
        int from = 0;
        int chars = 0;
        for (int i = 0; i < items.size(); i++) {
            int length = items.get(i).text().length();
            if (i > from && (i - from == TITLES_PER_CALL || chars + length > TITLE_CHARS_PER_CALL)) {
                chunks.add(items.subList(from, i));
                from = i;
                chars = 0;
            }
            chars += length;
        }
        if (from < items.size()) {
            chunks.add(items.subList(from, items.size()));
        }
        return chunks;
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

    /** Cài đặt AI chấm bài viết là của giáo viên, băm lời băng là của moov-app: không phải chữ để dịch nên không gửi ra ngoài. Bản gốc vẫn giữ. */
    private static JsonNode forTranslation(JsonNode content) {
        if (!content.has("aiGuide") && !content.has("audioScriptHash")) {
            return content;
        }
        ObjectNode copy = content.deepCopy();
        copy.remove("aiGuide");
        copy.remove("audioScriptHash");
        return copy;
    }
}
