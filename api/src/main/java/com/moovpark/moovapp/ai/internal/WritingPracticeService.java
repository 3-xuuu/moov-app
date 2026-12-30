package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.student.ParentSettings;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.code.StudentEnrollments;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Em bấm "AI chấm bài" ở bài viết luyện tập: điểm chỉ để tham khảo, không ghi vào điểm hay tiến độ. Đi qua đủ các cổng của {@link AiPipeline} (công tắc riêng
 * {@code ai.writing_practice_enabled}, phụ huynh, trần ngày, giá theo hệ {@code ai.cost_writing_toeic|cambridge|ielts}, V175 tặng
 * {@code ai.free_writing_per_code} bài mỗi mã trả tiền). Chỉ bài có cài đặt AI của giáo viên, và không chấm bài thuộc
 * đề thi (đề thi do giáo viên chấm). IELTS, TOEIC cần bật thêm {@code ai.writing_practice_ielts_toeic_enabled} (mặc định tắt) vì máy chấm chưa qua nghiệm thu.
 * Bài của em chỉ đi tới AI, không kèm tên hay mã học sinh.
 */
@Service
class WritingPracticeService {

    static final String FEATURE = "WRITING_PRACTICE";
    private static final String GRADED = "GRADED";
    private static final String IELTS_TOEIC_SWITCH = "ai.writing_practice_ielts_toeic_enabled";
    private static final Set<String> IELTS_TOEIC = Set.of("IELTS_ACADEMIC", "IELTS_GENERAL", "TOEIC_SW");
    /** Dạng đề cất kèm kết quả đã lưu: app cần biết hệ để hiện điểm, và giáo viên có thể đổi đề sau khi em đã chấm. */
    private static final String RUBRIC = "rubric";

    private final AiPipeline pipeline;
    private final AiRequestStore store;
    private final AiGateway gateway;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final ParentSettings parents;
    private final PlatformSettings settings;
    private final AiWallets wallets;
    private final ObjectMapper json;

    WritingPracticeService(AiPipeline pipeline, AiRequestStore store, AiGateway gateway, StudentEnrollments enrollments, PublishedCourses published, ParentSettings parents,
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

    /** Nút có hiện không, giá, số dư và kết quả đã chấm gần nhất của bài (đã trả Kim cương thì xem lại được, kể cả khi công tắc đã tắt). */
    AiStudentController.AiWritingPracticeView view(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        PublishedCourses.WritingPracticeContext context = context(studentId, centerId, courseId, activityId);
        boolean available = gradable(context) && pipeline.enabled(FEATURE) && parents.rules(studentId).aiEnabled();
        String rubric = context.guide() == null ? null : context.guide().rubric();
        return view(studentId, available, cost(rubric), store.latestGraded(studentId, centerId, FEATURE, activityId).orElse(null));
    }

    /**
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, {@code ACTIVITY_NOT_FOUND} (không phải bài viết luyện tập chấm được), 403 {@code ENROLLMENT_EXPIRED}, 400
     *                      {@code WRITING_TEXT_INVALID} (trống hay quá dài); và các lỗi của {@link AiPipeline}
     */
    AiStudentController.AiWritingPracticeView grade(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, String text, String language, Integer acceptedCost, String clientIp) {
        AiPipeline.Ask probe = new AiPipeline.Ask(studentId, centerId, requestId, FEATURE, activityId, null, 0, clientIp);
        JsonNode stored = pipeline.replay(probe).orElse(null);
        if (stored == null) {
            PublishedCourses.WritingPracticeContext context = context(studentId, centerId, courseId, activityId);
            if (!gradable(context)) {
                throw notFound();
            }
            if (text == null || text.isBlank() || text.length() > WritingDraftService.MAX_ANSWER) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "WRITING_TEXT_INVALID", "Bài viết đang trống hoặc dài quá " + WritingDraftService.MAX_ANSWER + " ký tự.");
            }
            AiPipeline.Ask ask = new AiPipeline.Ask(studentId, centerId, requestId, FEATURE, activityId, "Chấm bài viết: " + context.title(), cost(context.guide().rubric()), clientIp).withAcceptedCost(acceptedCost);
            stored = pipeline.run(ask, job(requestId, context, text, UiLanguages.normalize(language)));
        }
        // Kết quả lưu không ghi dạng đề là Cambridge.
        return view(studentId, true, cost(stored.path(RUBRIC).asText(null)), stored);
    }

    private AiPipeline.Job<AiGateway.WritingInput> job(UUID requestId, PublishedCourses.WritingPracticeContext context, String text, String language) {
        return new AiPipeline.Job<>() {
            @Override
            public AiGateway.WritingInput prepare() {
                WritingGuide guide = context.guide();
                boolean picture = Boolean.TRUE.equals(WritingGuide.picture(guide.rubric(), guide.taskType()));
                List<String> points = guide.contentPoints() == null ? List.of() : guide.contentPoints().stream().filter(p -> !p.isBlank()).map(String::strip).toList();
                String prompt = context.prompt().isEmpty() ? "Write about the picture." : context.prompt();
                return new AiGateway.WritingInput(guide.rubric(), guide.taskType(), prompt, points, picture ? guide.visualFacts().strip() : null, text, language, null);
            }

            @Override
            public JsonNode call(AiGateway.WritingInput input) {
                ObjectNode result = json.valueToTree(gateway.gradeWriting(requestId, input));
                return result.put(RUBRIC, input.rubric());
            }

            /** Bài quá ngắn hay lạc đề thì AI không cho điểm: em không mất Kim cương. */
            @Override
            public boolean worthless(JsonNode finished) {
                return !GRADED.equals(finished.path("status").asText());
            }
        };
    }

    private PublishedCourses.WritingPracticeContext context(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        return published.writingPracticeContext(centerId, courseId, activityId).orElseThrow(WritingPracticeService::notFound);
    }

    private boolean gradable(PublishedCourses.WritingPracticeContext context) {
        WritingGuide guide = context.guide();
        if ("EXAM".equals(context.lessonKind()) || guide == null || !open(guide.rubric())) {
            return false;
        }
        Boolean picture = WritingGuide.picture(guide.rubric(), guide.taskType());
        if (picture == null || context.prompt().length() > WritingDraftService.MAX_PROMPT) {
            return false;
        }
        return picture ? guide.visualFacts() != null && !guide.visualFacts().isBlank() : !context.prompt().isEmpty();
    }

    /** Hệ thi của đề đã mở cho học sinh chưa (công tắc chung {@code ai.writing_practice_enabled} xét riêng ở {@link AiPipeline}). */
    private boolean open(String rubric) {
        return rubric.startsWith("CAMBRIDGE_") || (IELTS_TOEIC.contains(rubric) && settings.getBoolean(IELTS_TOEIC_SWITCH));
    }

    private int cost(String rubric) {
        String system = "TOEIC_SW".equals(rubric) ? "toeic" : rubric != null && rubric.startsWith("IELTS_") ? "ielts" : "cambridge";
        return settings.getInt("ai.cost_writing_" + system);
    }

    private AiStudentController.AiWritingPracticeView view(UUID studentId, boolean available, int cost, JsonNode stored) {
        AiStudentController.AiStudentWriting result = null;
        if (stored != null) {
            ObjectNode copy = stored.deepCopy();
            // Kết quả lưu trước khi có IELTS, TOEIC không có dạng đề: đều là Cambridge.
            JsonNode rubric = copy.remove(RUBRIC);
            try {
                result = AiStudentController.AiStudentWriting.of(json.treeToValue(copy, AiGateway.AiWritingGrade.class), rubric == null ? null : rubric.asText());
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Không đọc được kết quả chấm viết đã lưu", e);
            }
        }
        return new AiStudentController.AiWritingPracticeView(available, cost, wallets.balance(studentId), result,
                pipeline.freeTurnsOn() ? pipeline.writingLeft(studentId) : 0);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài viết chấm được.");
    }
}
