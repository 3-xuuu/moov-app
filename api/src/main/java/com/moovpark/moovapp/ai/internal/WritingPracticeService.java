package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.UUID;

/**
 * Em bấm "AI chấm bài" ở bài viết luyện tập: điểm chỉ để tham khảo, không ghi vào điểm hay tiến độ. Đi qua đủ các cổng của {@link AiPipeline} (công tắc riêng
 * {@code ai.writing_practice_enabled}, phụ huynh, trần ngày, trừ Kim cương {@code ai.cost_writing}). Chỉ đề Cambridge có cài đặt AI của giáo viên, và không chấm bài thuộc
 * đề thi (đề thi do giáo viên chấm). IELTS, TOEIC chưa mở cho học sinh vì máy chấm chưa qua nghiệm thu. Bài của em chỉ đi tới AI, không kèm tên hay mã học sinh.
 */
@Service
class WritingPracticeService {

    static final String FEATURE = "WRITING_PRACTICE";
    private static final String GRADED = "GRADED";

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
        return view(studentId, available, store.latestGraded(studentId, centerId, FEATURE, activityId).orElse(null));
    }

    /**
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, {@code ACTIVITY_NOT_FOUND} (không phải bài viết luyện tập chấm được), 403 {@code ENROLLMENT_EXPIRED}, 400
     *                      {@code WRITING_TEXT_INVALID} (trống hay quá dài); và các lỗi của {@link AiPipeline}
     */
    AiStudentController.AiWritingPracticeView grade(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, String text, String language, String clientIp) {
        int cost = settings.getInt("ai.cost_writing");
        AiPipeline.Ask probe = new AiPipeline.Ask(studentId, centerId, requestId, FEATURE, activityId, null, cost, clientIp);
        JsonNode stored = pipeline.replay(probe).orElse(null);
        if (stored == null) {
            PublishedCourses.WritingPracticeContext context = context(studentId, centerId, courseId, activityId);
            if (!gradable(context)) {
                throw notFound();
            }
            if (text == null || text.isBlank() || text.length() > WritingDraftService.MAX_ANSWER) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "WRITING_TEXT_INVALID", "Bài viết đang trống hoặc dài quá " + WritingDraftService.MAX_ANSWER + " ký tự.");
            }
            AiPipeline.Ask ask = new AiPipeline.Ask(studentId, centerId, requestId, FEATURE, activityId, "Chấm bài viết: " + context.title(), cost, clientIp);
            stored = pipeline.run(ask, job(requestId, context, text, "en".equals(language) ? "en" : "vi"));
        }
        return view(studentId, true, stored);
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
                return json.valueToTree(gateway.gradeWriting(requestId, input));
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

    private static boolean gradable(PublishedCourses.WritingPracticeContext context) {
        WritingGuide guide = context.guide();
        if ("EXAM".equals(context.lessonKind()) || guide == null || !guide.rubric().startsWith("CAMBRIDGE_")) {
            return false;
        }
        Boolean picture = WritingGuide.picture(guide.rubric(), guide.taskType());
        if (picture == null || context.prompt().length() > WritingDraftService.MAX_PROMPT) {
            return false;
        }
        return picture ? guide.visualFacts() != null && !guide.visualFacts().isBlank() : !context.prompt().isEmpty();
    }

    private AiStudentController.AiWritingPracticeView view(UUID studentId, boolean available, JsonNode stored) {
        AiGateway.AiWritingGrade grade = null;
        if (stored != null) {
            try {
                grade = json.treeToValue(stored, AiGateway.AiWritingGrade.class);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Không đọc được kết quả chấm viết đã lưu", e);
            }
        }
        return new AiStudentController.AiWritingPracticeView(available, settings.getInt("ai.cost_writing"), wallets.balance(studentId), grade == null ? null : AiStudentController.AiStudentWriting.of(grade));
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài viết chấm được.");
    }
}
