package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.StudioDrafts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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

    static final int MAX_ATTEMPTS = StudioJobStore.MAX_ATTEMPTS;

    private final StudioJobStore store;
    private final CourseJobRunner courseJobs;
    private final ReadAloudRunner readAloudJobs;
    private final ReadAloudJobs readAloudOrders;
    private final ObjectMapper json;
    private final AiGateway gateway;
    private final StudioDrafts drafts;
    private final RestartWait restarts;
    private final SourceImages images;

    StudioJobProcessor(StudioJobStore store, CourseJobRunner courseJobs, ReadAloudRunner readAloudJobs, ReadAloudJobs readAloudOrders, ObjectMapper json, AiGateway gateway, StudioDrafts drafts,
                       RestartWait restarts, SourceImages images) {
        this.store = store;
        this.courseJobs = courseJobs;
        this.readAloudJobs = readAloudJobs;
        this.readAloudOrders = readAloudOrders;
        this.json = json;
        this.gateway = gateway;
        this.drafts = drafts;
        this.restarts = restarts;
        this.images = images;
    }

    /** @return true nếu đã nhận và xử lý một job (thành công hay không) */
    boolean runOnce() {
        store.failPoisonJobs();
        // Trước khi nhận job: đơn giọng đọc nào có job đã kết thúc (kể cả bị dừng hay worker chết) đều được kết toán ở đây.
        readAloudOrders.settle();
        store.refundExtraRuns();
        Optional<StudioJobStore.Claimed> claimed = store.claim();
        if (claimed.isEmpty()) {
            return false;
        }
        StudioJobStore.Claimed job = claimed.get();
        try {
            if ("TTS".equals(job.kind())) {
                readAloudJobs.run(job);
            } else {
                // File của giáo viên được đọc lại kèm ảnh trước khi job gọi AI (bài lẻ, dàn bài, đề thi).
                Optional<StudioJobStore.Claimed> ready = images.attach(job);
                if (ready.isPresent() && "GENERATE".equals(job.kind())) {
                    run(ready.get());
                } else {
                    ready.ifPresent(courseJobs::run);
                }
            }
        } catch (StudioJobStore.LostClaim e) {
            log.warn("Job AI {} đã bị nhận lại ở lần khác, bỏ lần {}", job.id(), job.attempts());
        } catch (RuntimeException e) {
            // Chỉ id job và LOẠI lỗi: thông báo lỗi có thể trích nội dung nguồn của trung tâm.
            log.warn("Job AI {} lỗi (lần {}): {}", job.id(), job.attempts(), e.getClass().getSimpleName());
            store.retryOrFail(job, "FAILED", e.getClass().getSimpleName(), false);
        }
        if ("TTS".equals(job.kind())) {
            // Kết toán ngay, không đợi lượt sau: Studio thấy số credit hoàn và ký tự dư cùng lúc với kết quả.
            readAloudOrders.settle();
        }
        return true;
    }

    private void run(StudioJobStore.Claimed job) {
        JsonNode params = store.parse(job.params());
        ObjectNode result = (ObjectNode) store.parse(job.result());
        int done = 0;
        boolean permanent = true;
        String lastCode = "FAILED";
        boolean retrying = result.has(StudioJobStore.RETRYING);
        RestartWait.Run calls = restarts.start(job, result);
        for (JsonNode node : result.path("items")) {
            ObjectNode item = (ObjectNode) node;
            if ("DONE".equals(item.path("status").asText())) {
                done++;
                continue;
            }
            if (retrying && "FAILED".equals(item.path("status").asText())) {
                // Lượt sinh lại chỉ làm các bài giáo viên chọn (đang PENDING).
                continue;
            }
            if (retrying) {
                store.countRetry(job, result, item);
            }
            AiGateway.GeneratedActivity activity = null;
            String error = null;
            String detail = null;
            FailureHelp help = FailureHelp.NONE;
            try {
                // Sau mỗi bài đã ghi kết quả + gia hạn khoá; lời gọi AI không giữ transaction.
                activity = calls.call(() -> gateway.generateActivity(UUID.randomUUID(), input(params, item, job.source(), result.path("items"))));
            } catch (AiGatewayException e) {
                error = e.code();
                detail = e.detail();
                help = e.help();
            } catch (StudioJobStore.LostClaim e) {
                throw e;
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
                    ObjectNode saved = savedDraft(json, activity, content.get());
                    StudioJobStore.clearFailure(item);
                    item.put("status", "DONE");
                    item.set("activity", saved);
                    done++;
                }
            }
            if (error != null) {
                StudioJobStore.recordFailure(item, error, help);
                setDetail(item, detail);
                logRejected(log, job.id(), item, detail);
                lastCode = error;
                permanent &= StudioJobStore.permanent(error, help.reason());
            }
            store.save(job, result);
        }
        if (done > 0) {
            result.remove(StudioJobStore.RETRYING);
            // Còn bài lỗi thì giữ chữ nguồn cho lần sinh lại; AiMaintenance xoá sau một ngày.
            store.finish(job, result, "DONE", null, done < result.path("items").size());
        } else {
            store.retryOrFail(job, lastCode, lastCode, permanent);
        }
    }

    /**
     * Bản nháp để ghi vào {@code result}: phải lưu được bằng {@code activities/batch} (tên bài 1 đến 200 ký tự, điểm 0 đến 1000, phần tối đa 60): một bài vượt trần làm hỏng cả lô.
     * Dùng chung với {@link CourseJobRunner}.
     */
    static ObjectNode savedDraft(ObjectMapper json, AiGateway.GeneratedActivity activity, JsonNode content) {
        return savedDraft(json, activity, content, true);
    }

    /**
     * @param passagePointsFromQuestions true khi AI vừa sinh bài: PASSAGE và LISTENING lấy điểm = số câu con AI thực sự trả về (mỗi câu 1 điểm; AI có thể bỏ câu đúng/sai không chắc).
     *                                  false khi dịch khoá: giữ nguyên điểm của bài gốc, AI chỉ đổi chữ.
     */
    static ObjectNode savedDraft(ObjectMapper json, AiGateway.GeneratedActivity activity, JsonNode content, boolean passagePointsFromQuestions) {
        String title = activity.title().strip();
        title = title.isEmpty() ? "Bài " + activity.type() : title.length() > 200 ? title.substring(0, 200).strip() : title;
        ObjectNode saved = json.createObjectNode().put("type", activity.type()).put("title", title);
        Integer points = activity.points();
        if (passagePointsFromQuestions && ("PASSAGE".equals(activity.type()) || "LISTENING".equals(activity.type())) && content.path("questions").isArray() && !content.path("questions").isEmpty()) {
            points = content.path("questions").size();
        }
        if (points == null || points < 0 || points > 1000) {
            saved.putNull("points");
        } else {
            saved.put("points", points);
        }
        if (activity.section() == null || activity.section().isBlank() || activity.section().length() > 60) {
            saved.putNull("section");
        } else {
            saved.put("section", activity.section());
        }
        saved.set("content", content);
        return saved;
    }

    /** Chữ nguồn ngắn hơn chừng này mỗi bài thì không chia (đoạn quá ngắn không đủ chất liệu cho một bài). */
    static final int MIN_SEGMENT_CHARS = 1500;
    /** Ghi (hay xoá) {@code errorDetail} của một bài lỗi: câu kiểm tra đầu vào của ai-service, đã lọc ở {@code HttpAiGateway.validationDetail}. */
    static void setDetail(ObjectNode item, String detail) {
        if (detail == null) {
            item.remove("errorDetail");
        } else {
            item.put("errorDetail", detail);
        }
    }

    /** Ghi log (warn) khi ai-service từ chối một bài vì đầu vào sai, để người vận hành thấy tên trường mà không phải đọc DB. Không có chi tiết thì thôi. */
    static void logRejected(org.slf4j.Logger log, UUID jobId, JsonNode item, String detail) {
        if (detail != null) {
            log.warn("Job AI {} bài {} bị ai-service từ chối: {}", jobId, item.path("index").asInt(), detail);
        }
    }

    /** Trần của {@code instructions} bên ai-service (2.000 ký tự): ghép thêm ghi chú thì phải cắt phần của giáo viên, không để lượt bị 400. */
    static final int MAX_INSTRUCTIONS = 2000;

    /**
     * Mỗi bài là MỘT lần gọi độc lập: nếu cùng gửi cả nguồn, mọi bài đều chọn đúng phần nổi bật nhất của tài liệu. Nên bài thứ i của n nhận ĐOẠN thứ i của nguồn (chia theo
     * ranh giới dòng), và {@code instructions} thêm tiêu đề các bài đã có để AI chọn chủ đề khác.
     */
    private AiGateway.ActivityDraftInput input(JsonNode p, JsonNode item, String source, JsonNode items) {
        int total = items.size();
        int index = item.path("index").asInt();
        // Soạn lại bài lỗi: giáo viên có thể bỏ tài liệu hay chọn chủ đề khác cho RIÊNG bài này.
        String part = item.path("dropSource").asBoolean(false) ? null : segment(source, index, total);
        String topic = item.path("topic").isTextual() ? item.path("topic").asText() : text(p, "topic");
        List<String> used = new ArrayList<>();
        for (JsonNode other : items) {
            if ("DONE".equals(other.path("status").asText()) && other.path("activity").path("title").isTextual()) {
                used.add(other.path("activity").path("title").asText());
            }
        }
        String instructions = instructions(text(p, "instructions"), part != null && !part.equals(source) ? index + 1 : 0, total, used);
        AiGateway.ExamTask examTask = switch (item.path("type").asText()) {
            case "WRITING" -> examTask(text(p, "writingTask"));
            case "TALK" -> examTask(text(p, "talkTask"));
            default -> null;
        };
        // Đề của kỳ thi tiếng Anh luôn bằng tiếng Anh, dù tài liệu hay các bài khác trong lượt là tiếng Việt.
        String contentLanguage = examTask != null ? "en" : StudioJobService.contentLanguage(item.path("type").asText(), p);
        return new AiGateway.ActivityDraftInput(item.path("type").asText(), p.path("lessonKind").asText("STANDARD"), text(p, "subject"), text(p, "level"),
                p.path("learnerAge").isInt() ? p.path("learnerAge").asInt() : null, p.path("instructionLanguage").asText("en"), contentLanguage,
                topic, text(p, "objective"), part, instructions, p.path("points").isInt() ? p.path("points").asInt() : null, text(p, "section"), null, null, examTask)
                .withMedia(SourceImages.forPart(p.path("media"), part, source));
    }

    /** {@code RUBRIC/TASK_TYPE} thành dạng đề; null khi giáo viên không chọn. */
    static AiGateway.ExamTask examTask(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String[] parts = value.split("/", 2);
        return new AiGateway.ExamTask(parts[0], parts.length == 2 ? parts[1] : "");
    }

    /**
     * Đoạn thứ {@code index} (từ 0) trong {@code total} đoạn gần bằng nhau của {@code text}, ranh giới dời tới đầu dòng kế (không cắt giữa câu khi có xuống dòng). Nguồn quá
     * ngắn ({@link #MIN_SEGMENT_CHARS} mỗi đoạn) hoặc chỉ một bài thì giữ nguyên cả nguồn.
     */
    static String segment(String text, int index, int total) {
        if (text == null || total <= 1 || text.length() < (long) MIN_SEGMENT_CHARS * total) {
            return text;
        }
        int start = boundary(text, (int) ((long) text.length() * index / total));
        int end = index == total - 1 ? text.length() : boundary(text, (int) ((long) text.length() * (index + 1) / total));
        return text.substring(start, Math.max(start, end)).strip();
    }

    /**
     * Phần nguồn của một bài học: cắt theo {@code source_range {start, end}} trong nguồn giáo viên gửi (vị trí ký tự, ai-service trả kèm dàn bài) nếu có;
     * không có hay khoảng không hợp lệ thì quay về {@link #segment} như cũ. Khoảng vượt quá độ dài nguồn được kẹp lại, không làm hỏng job.
     */
    static String sourcePart(String text, JsonNode range, int index, int total) {
        if (text != null && range != null && range.isObject() && range.path("start").isIntegralNumber() && range.path("end").isIntegralNumber()) {
            int length = text.length();
            long rawStart = range.path("start").asLong();
            long rawEnd = range.path("end").asLong();
            int start = (int) Math.max(0, Math.min(length, rawStart));
            int end = (int) Math.max(0, Math.min(length, rawEnd));
            if (start < end) {
                String part = text.substring(start, end).strip();
                if (!part.isEmpty()) {
                    return part;
                }
            }
        }
        return segment(text, index, total);
    }

    /** Dời vị trí {@code at} tới ký tự ngay sau dòng xuống kế tiếp trong 400 ký tự; không có thì tới sau khoảng trắng kế tiếp trong 200 ký tự (không cắt giữa từ); không có nữa thì giữ nguyên. Vị trí 0 giữ 0. */
    private static int boundary(String text, int at) {
        if (at <= 0) {
            return 0;
        }
        int newline = text.indexOf('\n', at);
        if (newline >= 0 && newline - at <= 400) {
            return newline + 1;
        }
        int limit = Math.min(text.length(), at + 200);
        for (int i = at; i < limit; i++) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i + 1;
            }
        }
        return at;
    }

    /** {@code instructions} của giáo viên cộng ghi chú về đoạn nguồn và các bài đã có, cắt phần của giáo viên khi vượt {@link #MAX_INSTRUCTIONS}. */
    static String instructions(String teacher, int part, int total, List<String> usedTitles) {
        StringBuilder note = new StringBuilder();
        if (part > 0) {
            note.append("The source is one excerpt (part ").append(part).append(" of ").append(total).append(") of a longer document: write the activity about THIS excerpt only. ");
        }
        if (!usedTitles.isEmpty()) {
            String joined = String.join("; ", usedTitles);
            note.append("These activities already exist in this set, so pick a DIFFERENT topic and a different title: ").append(joined.length() > 600 ? joined.substring(0, 600) : joined).append('.');
        }
        String base = teacher == null ? "" : teacher.strip();
        if (note.isEmpty()) {
            return base.isEmpty() ? null : base;
        }
        int room = MAX_INSTRUCTIONS - note.length() - 1;
        if (base.length() > room) {
            base = base.substring(0, Math.max(0, room));
        }
        return (base.isEmpty() ? "" : base + " ") + note.toString().strip();
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).isTextual() ? node.path(field).asText() : null;
    }
}
