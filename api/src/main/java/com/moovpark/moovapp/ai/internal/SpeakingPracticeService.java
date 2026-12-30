package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.TalkTasks;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.student.ParentSettings;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Em bấm "AI chấm bài nói" sau khi nói xong một câu tự do ({@code TALK}) trong bài học thường: điểm chỉ để tham khảo, không ghi vào điểm hay tiến độ. Đi qua đủ các cổng của
 * {@link AiPipeline} (công tắc riêng {@code ai.speaking_practice_enabled}, phụ huynh, trần ngày, giá theo hệ {@code ai.cost_speaking_toeic|cambridge|ielts}, tặng
 * {@code ai.free_speaking_per_code} bài mỗi mã trả tiền). IELTS, TOEIC cần bật thêm {@code ai.speaking_practice_ielts_toeic_enabled}. Âm thanh chỉ đi từ request tới AI, không lưu
 * và không log; bản chữ nằm trong kết quả của lượt, chỉ em đó đọc lại được, nhật ký phụ huynh chỉ ghi tên bài.
 */
@Service
class SpeakingPracticeService {

    static final String FEATURE = "SPEAKING_PRACTICE";
    static final String IELTS_TOEIC_SWITCH = "ai.speaking_practice_ielts_toeic_enabled";
    private static final String GRADED = "GRADED";
    private static final Set<String> IELTS_TOEIC = Set.of("IELTS_ACADEMIC", "IELTS_GENERAL", "TOEIC_SW");
    private static final String RUBRIC = "rubric";
    /** Trần của ai-service cho {@code prompt_text} và {@code visual_facts}. */
    private static final int MAX_PROMPT = 2_000;
    /** Em được nói tối đa {@code talkSeconds}; thêm vài giây cho độ trễ dừng ghi của trình duyệt. */
    static final int SPARE_SECONDS = 5;
    /**
     * Trần cỡ file theo thời lượng: 32 kB mỗi giây (256 kbps, dư cho opus và AAC của trình duyệt), thêm phần đầu file. Câu dài nhất (180 giây) khoảng 6 MB; Caddy mở 7 MB cho đúng
     * đường dẫn này.
     */
    static final int BYTES_PER_SECOND = 32_000;
    private static final int HEADER_BYTES = 65_536;

    private final AiPipeline pipeline;
    private final AiRequestStore store;
    private final AiGateway gateway;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final ParentSettings parents;
    private final PlatformSettings settings;
    private final AiWallets wallets;
    private final ObjectMapper json;

    SpeakingPracticeService(AiPipeline pipeline, AiRequestStore store, AiGateway gateway, StudentEnrollments enrollments, PublishedCourses published, ParentSettings parents,
                            PlatformSettings settings, AiWallets wallets, ObjectMapper json) {
        this.pipeline = pipeline;
        this.store = store;
        this.gateway = gateway;
        this.enrollments = enrollments;
        this.published = published;
        this.parents = parents;
        this.settings = settings;
        this.wallets = wallets;
        this.json = json;
    }

    /** Nút có hiện không, giá, số dư và kết quả đã chấm gần nhất của câu (đã trả Kim cương thì xem lại được, kể cả khi công tắc đã tắt). */
    AiStudentController.AiSpeakingPracticeView view(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        PublishedCourses.SpeakingPracticeContext context = context(studentId, centerId, courseId, activityId);
        boolean available = gradable(context) && pipeline.enabled(FEATURE) && parents.rules(studentId).aiEnabled();
        return view(studentId, available, cost(context.rubric()), store.latestGraded(studentId, centerId, FEATURE, activityId).orElse(null));
    }

    /**
     * @param durationMs độ dài giọng nói app đo, null nếu không gửi
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, {@code ACTIVITY_NOT_FOUND} (không phải câu nói chấm được), 403 {@code ENROLLMENT_EXPIRED}; 400 {@code AUDIO_INVALID},
     *                      {@code AUDIO_TOO_LONG}; 413 {@code AUDIO_TOO_LARGE}; 422 {@code TALK_NOT_HEARD}, {@code SPEECH_UNREADABLE}; và các lỗi của {@link AiPipeline}
     */
    AiStudentController.AiSpeakingPracticeView grade(HttpServletRequest request, UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, Integer durationMs,
                                                     String language, Integer acceptedCost, String clientIp) {
        AiPipeline.Ask probe = new AiPipeline.Ask(studentId, centerId, requestId, FEATURE, activityId, null, 0, clientIp);
        JsonNode stored = pipeline.replay(probe).orElse(null);
        if (stored == null) {
            PublishedCourses.SpeakingPracticeContext context = context(studentId, centerId, courseId, activityId);
            if (!gradable(context)) {
                throw notFound();
            }
            AiPipeline.Ask ask = new AiPipeline.Ask(studentId, centerId, requestId, FEATURE, activityId, "Chấm bài nói: " + context.title(), cost(context.rubric()), clientIp)
                    .withAcceptedCost(acceptedCost);
            stored = pipeline.run(ask, job(request, requestId, context, durationMs, UiLanguages.normalize(language)));
        }
        // Gửi lại cùng mã thì dạng đề là của lượt đã lưu, không phải của đề hiện tại.
        return view(studentId, true, cost(stored.path(RUBRIC).asText(null)), stored);
    }

    private AiPipeline.Job<AiGateway.SpeakingInput> job(HttpServletRequest request, UUID requestId, PublishedCourses.SpeakingPracticeContext context, Integer durationMs, String language) {
        return new AiPipeline.Job<>() {
            @Override
            public AiGateway.SpeakingInput prepare() {
                // Multipart chỉ được phân tích ở đây, SAU các cổng quyền và hạn mức (UploadedFile).
                int seconds = context.talkSeconds() + SPARE_SECONDS;
                AudioFiles.Audio audio = AudioFiles.read(UploadedFile.require(request, "audio"), seconds * BYTES_PER_SECOND + HEADER_BYTES, seconds, durationMs);
                boolean picture = Boolean.TRUE.equals(TalkTasks.picture(context.rubric(), context.taskType()));
                return new AiGateway.SpeakingInput(context.rubric(), context.taskType(), promptText(context.prompt(), context.info()), picture ? context.visualFacts().strip() : null, language, audio.bytes(), audio.contentType());
            }

            @Override
            public JsonNode call(AiGateway.SpeakingInput input) {
                ObjectNode result = json.valueToTree(gateway.gradeSpeaking(requestId, input));
                return result.put(RUBRIC, input.rubric());
            }

            /** Không chấm được (sai ngôn ngữ, chỉ đọc lại đề...) thì em không mất Kim cương hay lượt. */
            @Override
            public boolean worthless(JsonNode finished) {
                return !GRADED.equals(finished.path("status").asText());
            }
        };
    }

    /**
     * Đề gửi cho máy chấm, trong trần {@link #MAX_PROMPT} của hợp đồng. Thông tin cho sẵn (lịch, bảng giá) đứng trước vì thiếu nó thì câu trả lời đúng cũng bị chấm sai; nó dài quá thì bị cắt, chừa
     * cho câu hỏi ít nhất nửa trần.
     */
    static String promptText(String prompt, String info) {
        if (prompt.isEmpty() && info.isEmpty()) {
            return "Talk about the picture.";
        }
        if (prompt.isEmpty() || info.isEmpty()) {
            return StudioJobService.cut(prompt + info, MAX_PROMPT);
        }
        String question = StudioJobService.cut(prompt, Math.max(MAX_PROMPT / 2, MAX_PROMPT - info.length() - 2));
        return StudioJobService.cut(info, MAX_PROMPT - question.length() - 2) + "\n\n" + question;
    }

    private PublishedCourses.SpeakingPracticeContext context(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        return published.speakingPracticeContext(centerId, courseId, activityId).orElseThrow(SpeakingPracticeService::notFound);
    }

    /** Đề thi không có {@code TALK}, vẫn chặn ở đây phòng dữ liệu cũ. Đề dựa trên tranh cần mô tả tranh của giáo viên, đề trả lời theo thông tin cho sẵn cần thông tin đó bằng chữ: AI không xem ảnh. */
    private boolean gradable(PublishedCourses.SpeakingPracticeContext context) {
        Boolean picture = TalkTasks.picture(context.rubric(), context.taskType());
        if ("EXAM".equals(context.lessonKind()) || picture == null || !open(context.rubric())) {
            return false;
        }
        if (TalkTasks.TOEIC_RESPOND_WITH_INFO.equals(context.taskType()) && context.info().isEmpty()) {
            return false;
        }
        String facts = context.visualFacts();
        return picture ? facts != null && !facts.isBlank() && facts.length() <= MAX_PROMPT : !context.prompt().isEmpty() || !context.info().isEmpty();
    }

    /** Hệ thi của câu đã mở cho học sinh chưa (công tắc chung {@code ai.speaking_practice_enabled} xét riêng ở {@link AiPipeline}). */
    private boolean open(String rubric) {
        return rubric.startsWith("CAMBRIDGE_") || (IELTS_TOEIC.contains(rubric) && settings.getBoolean(IELTS_TOEIC_SWITCH));
    }

    private int cost(String rubric) {
        String system = "TOEIC_SW".equals(rubric) ? "toeic" : rubric != null && rubric.startsWith("IELTS_") ? "ielts" : "cambridge";
        return settings.getInt("ai.cost_speaking_" + system);
    }

    private AiStudentController.AiSpeakingPracticeView view(UUID studentId, boolean available, int cost, JsonNode stored) {
        AiStudentController.AiStudentSpeaking result = null;
        if (stored != null) {
            ObjectNode copy = stored.deepCopy();
            JsonNode rubric = copy.remove(RUBRIC);
            try {
                result = AiStudentController.AiStudentSpeaking.of(json.treeToValue(copy, AiGateway.AiSpeakingGrade.class), rubric == null ? null : rubric.asText());
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Không đọc được kết quả chấm nói đã lưu", e);
            }
        }
        return new AiStudentController.AiSpeakingPracticeView(available, cost, wallets.balance(studentId), result,
                pipeline.freeTurnsOn() ? pipeline.speakingLeft(studentId) : 0);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy câu nói chấm được.");
    }
}
