package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.AiaInspector;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.Sb3Inspector;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.workshop.SavedProjects;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * "Hỏi Buddy" (Nhóm 11, K12): em hỏi một câu về dự án của mình ở bài Sân khấu Bé, Sân khấu Khối hay Xưởng App và AI Buddy góp ý. Mở rộng gợi ý H1: cùng đường {@link AiPipeline} (tính năng {@code BUDDY},
 * công tắc {@code ai.buddy_enabled}, phụ huynh cho phép, IP, giờ nghỉ, trần ngày, trừ {@code ai.cost_buddy} credit hay miễn khi khoá kèm AI Buddy, hoàn khi lỗi).
 *
 * <p>Ba nguồn của cùng một lượt ({@link Mode}): bản dự án ĐÃ LƯU trong app; file {@code .sb3} (Sân khấu Khối) hay {@code .aia} (Xưởng App) làm ngoài app, đọc trong bộ nhớ và KHÔNG lưu ở đâu
 * ({@link Sb3Inspector}, {@link AiaInspector}); ảnh chụp màn hình (setting {@code ai.buddy_image_enabled}, mặc định TẮT), vẽ lại để bỏ siêu dữ liệu, xoá ngay sau lượt, tính {@code ai.buddy_image_uses} lượt.</p>
 *
 * <p>AI CHỈ nhận: câu hỏi của em (đã qua {@link BuddyQuestions}), tóm tắt CẤU TRÚC khối (số lần mỗi opcode, loại thành phần, sự kiện, tiêu chí đạt hay chưa; không file dự án, lời giải, tên nhân vật, tên thành phần hay
 * chữ em gõ), rubric công khai và tối đa {@value #MAX_HISTORY} lượt trước. Câu trả lời bị cắt theo {@value #MAX_ANSWER} ký tự và bị chặn (lượt FAILED, hoàn credit) nếu lặp lại lời giải thích của giáo viên
 * ({@link PublishedCourses.BuddyContext#leaks}): quy tắc 6 của AGENTS.md.</p>
 */
@Service
class BuddyService {

    static final int MAX_HISTORY = 2;
    static final int MAX_ANSWER = 1_200;
    /** Trần ảnh gửi ai-service (`buddyImage` bên đó: 2 MB sau giải mã). */
    static final int MAX_SENT_IMAGE = 2 * 1024 * 1024;

    enum Mode {
        /** Bản đã lưu trong app. */
        PROJECT,
        /** File làm ngoài app ({@code .sb3}, {@code .aia}). */
        FILE,
        /** Ảnh chụp màn hình. */
        IMAGE
    }

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final AiRequestStore store;
    private final StudentEnrollments enrollments;
    private final StudentLanguages languages;
    private final PublishedCourses published;
    private final SavedProjects saved;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AiWallets wallets;
    private final ObjectMapper json;

    BuddyService(AiPipeline pipeline, AiGateway gateway, AiRequestStore store, StudentEnrollments enrollments, StudentLanguages languages, PublishedCourses published, SavedProjects saved,
                 PlatformSettings settings, RateLimiter limiter, AiWallets wallets, ObjectMapper json) {
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.store = store;
        this.enrollments = enrollments;
        this.languages = languages;
        this.published = published;
        this.saved = saved;
        this.settings = settings;
        this.limiter = limiter;
        this.wallets = wallets;
        this.json = json;
    }

    /** Thứ đã chuẩn bị SAU các cổng: ngữ cảnh bài, tóm tắt cấu trúc, lượt trước, ảnh (nếu có). */
    private record Prepared(PublishedCourses.BuddyContext context, JsonNode summary, List<AiGateway.BuddyTurn> history, AiGateway.BuddyImage image) {
    }

    /**
     * @param request chỉ dùng với {@link Mode#FILE} và {@link Mode#IMAGE}: multipart được phân tích SAU các cổng quyền và hạn mức ({@link UploadedFile})
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code ACTIVITY_NOT_FOUND} (không phải bài dự án, hay thuộc đề thi), 400 {@code BUDDY_QUESTION_INVALID},
     *                      {@code BUDDY_CONTACT_REFUSED}, {@code BUDDY_FILE_INVALID}, {@code BUDDY_IMAGE_INVALID}, 409 {@code BUDDY_IMAGE_OFF}, {@code BUDDY_UPLOAD_NOT_SUPPORTED}, 413
     *                      {@code BUDDY_FILE_TOO_LARGE}, {@code BUDDY_IMAGE_TOO_LARGE}, 429 {@code RATE_LIMITED}; và các lỗi của {@link AiPipeline}
     */
    AiStudentController.AiBuddyView ask(HttpServletRequest request, Mode mode, UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, String rawQuestion, String clientIp) {
        int uses = mode == Mode.IMAGE ? Math.max(1, settings.getInt("ai.buddy_image_uses")) : 1;
        int cost = settings.getInt("ai.cost_buddy") * uses;
        AiPipeline.Ask probe = new AiPipeline.Ask(studentId, centerId, requestId, "BUDDY", activityId, null, cost, clientIp, courseId, uses);
        JsonNode stored = pipeline.replay(probe).orElse(null);
        if (stored == null) {
            String question = BuddyQuestions.clean(rawQuestion, settings.getInt("ai.buddy_question_max_chars"));
            StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
            if (!entitlement.activeAt(Instant.now())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
            }
            StudentLanguages.Served served = languages.served(centerId, studentId, courseId, entitlement.language(), null);
            PublishedCourses.BuddyContext context = published.buddyContext(centerId, courseId, activityId, served.lang())
                    .filter(c -> !"EXAM".equals(c.lessonKind()))
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài dự án."));
            if (mode == Mode.IMAGE && !settings.getBoolean("ai.buddy_image_enabled")) {
                throw new ApiException(HttpStatus.CONFLICT, "BUDDY_IMAGE_OFF", "Buddy chưa xem được ảnh chụp.");
            }
            if (mode == Mode.FILE && !"BLOCK_STAGE".equals(context.type()) && !"APP_BUILDER".equals(context.type())) {
                throw new ApiException(HttpStatus.CONFLICT, "BUDDY_UPLOAD_NOT_SUPPORTED", "Bài này không nhận file tải lên: chỉ Sân khấu Khối (.sb3) và Xưởng App (.aia).");
            }
            String label = switch (mode) {
                case PROJECT -> "Hỏi Buddy: ";
                case FILE -> "Hỏi Buddy (dự án tải lên): ";
                case IMAGE -> "Hỏi Buddy (ảnh chụp): ";
            };
            AiPipeline.Ask ask = new AiPipeline.Ask(studentId, centerId, requestId, "BUDDY", activityId, label + question, cost, clientIp, courseId, uses);
            String answerLanguage = served.code() == null ? "vi" : served.code();
            stored = pipeline.run(ask, job(request, mode, studentId, centerId, courseId, activityId, requestId, question, answerLanguage, served.lang(), context));
        }
        return new AiStudentController.AiBuddyView(requestId, stored.path("answer").asText(), wallets.balance(studentId), pipeline.buddyQuota(studentId, centerId, courseId).map(AiPipeline.BuddyQuota::left).orElse(null));
    }

    private AiPipeline.Job<Prepared> job(HttpServletRequest request, Mode mode, UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, String question,
                                         String answerLanguage, String contentLanguage, PublishedCourses.BuddyContext context) {
        return new AiPipeline.Job<>() {
            @Override
            public Prepared prepare() {
                JsonNode summary;
                AiGateway.BuddyImage image = null;
                switch (mode) {
                    case PROJECT -> summary = savedSummary();
                    case FILE -> summary = uploadedSummary();
                    default -> {
                        // Ảnh chụp: tóm tắt từ bản đã lưu (nếu có), ảnh là thông tin thêm.
                        summary = savedSummary();
                        image = image();
                    }
                }
                return new Prepared(context, summary, store.buddyTurns(studentId, centerId, activityId, MAX_HISTORY), image);
            }

            /** Bản đã lưu của em, hay "chưa lưu gì" (không có số khối giả). */
            private JsonNode savedSummary() {
                Optional<JsonNode> answer = saved.answer(studentId, centerId, activityId, context.type());
                if (answer.isEmpty()) {
                    return json.createObjectNode().put("saved", false);
                }
                return published.projectHintSummary(centerId, courseId, activityId, answer.get(), contentLanguage).orElseGet(() -> json.createObjectNode().put("saved", false));
            }

            private MultipartFile part(String name) {
                // Multipart chỉ được phân tích ở đây, SAU các cổng quyền và hạn mức (UploadedFile): request bị chặn không bắt máy chủ ghi file tạm.
                return UploadedFile.require(request, name);
            }

            private byte[] bytes(MultipartFile file, int max, String code) {
                // Kiểm cỡ TRƯỚC getBytes: file khổng lồ không bị đọc vào bộ nhớ.
                if (file.getSize() > max) {
                    throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, code, "File quá lớn: tối đa " + max / (1024 * 1024) + " MB.");
                }
                if (file.isEmpty()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, code.equals("BUDDY_FILE_TOO_LARGE") ? "BUDDY_FILE_INVALID" : "BUDDY_IMAGE_INVALID", "File rỗng.");
                }
                try {
                    return file.getBytes();
                } catch (IOException e) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, code.equals("BUDDY_FILE_TOO_LARGE") ? "BUDDY_FILE_INVALID" : "BUDDY_IMAGE_INVALID", "Không đọc được file.");
                }
            }

            private JsonNode uploadedSummary() {
                limiter.check(RateLimiter.key("buddy-upload:student", studentId + ":" + centerId), settings.getInt("ai.buddy_uploads_per_hour"), Duration.ofHours(1));
                byte[] file = bytes(part("file"), settings.getInt("ai.buddy_upload_max_bytes"), "BUDDY_FILE_TOO_LARGE");
                try {
                    if ("BLOCK_STAGE".equals(context.type())) {
                        Sb3Inspector.Facts facts = Sb3Inspector.inspect(new ByteArrayInputStream(file), file.length);
                        // Cùng đường với dự án lưu trong app: server chỉ giữ số đếm và id cố định (không tên sprite).
                        return published.projectHintSummary(centerId, courseId, activityId, json.valueToTree(facts), contentLanguage)
                                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài dự án."));
                    }
                    return aiaSummary(AiaInspector.inspect(new ByteArrayInputStream(file), file.length));
                } catch (Sb3Inspector.Invalid e) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "BUDDY_FILE_INVALID", e.getMessage());
                } catch (AiaInspector.Invalid e) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "BUDDY_FILE_INVALID", e.getMessage());
                }
            }

            private AiGateway.BuddyImage image() {
                limiter.check(RateLimiter.key("buddy-upload:student", studentId + ":" + centerId), settings.getInt("ai.buddy_uploads_per_hour"), Duration.ofHours(1));
                byte[] upload = bytes(part("image"), settings.getInt("ai.buddy_image_max_bytes"), "BUDDY_IMAGE_TOO_LARGE");
                byte[] png = BuddyImages.reencode(upload);
                // ai-service nhận ảnh tối đa 2 MB sau giải mã; PNG vẽ lại của ảnh nhiều chi tiết có thể lớn hơn ảnh gốc nén JPEG: báo ngay thay vì để AI từ chối rồi hoàn credit.
                if (png.length > MAX_SENT_IMAGE) {
                    throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "BUDDY_IMAGE_TOO_LARGE", "Ảnh chụp quá nhiều chi tiết. Em chụp lại một phần màn hình nhé.");
                }
                return new AiGateway.BuddyImage("image/png", png);
            }

            /** Tóm tắt của file .aia theo hình dạng tóm tắt dự án Xưởng App của H1 ({@code componentTypes}, {@code events}, {@code blocks}, {@code checks}), cộng số đếm theo loại. */
            private JsonNode aiaSummary(AiaInspector.Summary summary) {
                ObjectNode out = json.createObjectNode();
                out.put("blocks", summary.blocks());
                out.put("screens", summary.screens());
                var types = out.putArray("componentTypes");
                summary.components().keySet().forEach(types::add);
                ObjectNode counts = out.putObject("components");
                summary.components().forEach(counts::put);
                var events = out.putArray("events");
                summary.events().forEach(events::add);
                ObjectNode blockTypes = out.putObject("blockTypes");
                summary.blockTypes().forEach(blockTypes::put);
                if (summary.blockTree() != null && summary.blockTree().isObject()) {
                    out.set("block_tree", summary.blockTree());
                }
                var checks = out.putArray("checks");
                JsonNode rubric = context.content().path("rubric");
                for (JsonNode type : rubric.path("requiredComponents")) {
                    checks.addObject().put("kind", "component").put("name", type.asText()).put("ok", summary.components().containsKey(type.asText()));
                }
                for (JsonNode event : rubric.path("requiredEvents")) {
                    checks.addObject().put("kind", "event").put("name", event.asText()).put("ok", summary.events().contains(event.asText()));
                }
                if (rubric.path("minBlocks").asInt(0) > 0) {
                    checks.addObject().put("kind", "blocks").put("name", rubric.path("minBlocks").asText()).put("ok", summary.blocks() >= rubric.path("minBlocks").asInt());
                }
                return out;
            }

            @Override
            public JsonNode call(Prepared prepared) {
                AiGateway.BuddyInput input = new AiGateway.BuddyInput(prepared.context().type(), answerLanguage, question, prepared.summary(), prepared.context().content().path("rubric"),
                        prepared.history(), prepared.image());
                String answer = gateway.buddy(requestId, input);
                answer = answer == null ? "" : answer.strip();
                if (answer.isEmpty()) {
                    throw new AiGatewayException("EMPTY_ANSWER", "AI trả câu trả lời rỗng");
                }
                if (answer.length() > MAX_ANSWER) {
                    answer = answer.substring(0, MAX_ANSWER);
                }
                if (prepared.context().leaks(answer)) {
                    throw new AiGatewayException("BUDDY_LEAK", "Câu trả lời lặp lại lời giải thích của giáo viên");
                }
                ObjectNode result = json.createObjectNode();
                result.put("question", question);
                result.put("answer", answer);
                return result;
            }
        };
    }
}
