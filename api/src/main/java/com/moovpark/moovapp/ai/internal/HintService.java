package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.learning.StudentAttempts;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Gợi ý Auto-Hint (B18). Chỉ cho bài tập giáo viên đã bật gợi ý, ngoài đề thi, và chỉ KHI lần nộp gần nhất của em sai. Gợi ý đi theo bước ({@code ai.hint_max_steps}),
 * mỗi bước lộ nhiều hơn bước trước; mỗi bước là một lượt (trừ credit). Đáp án đúng chỉ gửi cho AI ở server, và gợi ý nào chứa nguyên đáp án bị chặn (lượt FAILED, hoàn
 * credit): quy tắc 6 của AGENTS.md, không lộ đáp án.
 */
@Service
class HintService {

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final AiRequestStore store;
    private final StudentEnrollments enrollments;
    private final StudentLanguages languages;
    private final PublishedCourses published;
    private final StudentAttempts attempts;
    private final PlatformSettings settings;
    private final AiWallets wallets;
    private final ObjectMapper json;

    HintService(AiPipeline pipeline, AiGateway gateway, AiRequestStore store, StudentEnrollments enrollments, PublishedCourses published, StudentAttempts attempts,
                PlatformSettings settings, AiWallets wallets, ObjectMapper json, StudentLanguages languages) {
        this.languages = languages;
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.store = store;
        this.enrollments = enrollments;
        this.published = published;
        this.attempts = attempts;
        this.settings = settings;
        this.wallets = wallets;
        this.json = json;
    }

    /** @param answer câu trả lời gửi AI: câu trả lời sai của em, hay với bài dự án là tóm tắt khối và tiêu chí ({@link PublishedCourses#projectHintSummary}) */
    /** @param language ngôn ngữ chữ em đang học ({@code vi}, {@code en}): gợi ý viết theo nó, không cố định tiếng Việt */
    private record Prepared(PublishedCourses.HintContext context, JsonNode answer, List<String> previous, String language) {
    }

    /** Loại bài cho xin gợi ý trước khi nộp (ai-service nhận {@code student_answer} rỗng). Bài dự án không có ở đây: gợi ý nói chỗ còn thiếu nên cần dự án em đã nộp. */
    static final java.util.Set<String> EARLY_TYPES = java.util.Set.of("MCQ", "FILL_BLANK", "NUMERIC", "MATCH", "ORDER", "PASSAGE", "DIALOGUE");

    /**
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code ACTIVITY_NOT_FOUND}, 409 {@code HINT_NOT_AVAILABLE} (bài không bật gợi ý hoặc
     *                      thuộc đề thi), 409 {@code HINT_NEEDS_WRONG_ATTEMPT}, 409 {@code HINT_LIMIT} (hết bước), 409 {@code HINT_STEP_INVALID}; và các lỗi của
     *                      {@link AiPipeline}
     */
    AiStudentController.AiHintView hint(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, int step, Integer acceptedCost, String clientIp) {
        int cost = settings.getInt("ai.cost_hint");
        AiPipeline.Ask probe = new AiPipeline.Ask(studentId, centerId, requestId, "HINT", activityId, null, cost, clientIp);
        JsonNode stored = pipeline.replay(probe).orElse(null);
        if (stored == null) {
            stored = pipeline.run(withSummary(probe, validate(studentId, centerId, courseId, activityId, step)).withAcceptedCost(acceptedCost), job(studentId, centerId, activityId, requestId, step, courseId));
        }
        int max = settings.getInt("ai.hint_max_steps");
        int given = stored.path("step").asInt();
        return new AiStudentController.AiHintView(requestId, given, stored.path("hint").asText(), Math.max(0, max - given), wallets.balance(studentId));
    }

    /** Các gợi ý em đã nhận cho bài này (app dựng lại bảng gợi ý khi làm lại bài hay mở lại bài) và số bước còn lại. Không gọi AI, không trừ credit. */
    AiStudentController.AiHintsGivenView given(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        StudentEnrollments.Entitlement owned = enrollments.find(studentId, centerId, courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        published.hintContext(centerId, courseId, activityId, null, languages.of(centerId, studentId, courseId, owned.language())).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập."));
        List<String> hints = store.previousHints(studentId, centerId, activityId);
        return new AiStudentController.AiHintsGivenView(hints, Math.max(0, settings.getInt("ai.hint_max_steps") - hints.size()));
    }

    /** Kiểm tra bài tập và điều kiện xin gợi ý. @return tên bài (làm tóm tắt cho phụ huynh) */
    private String validate(UUID studentId, UUID centerId, UUID courseId, UUID activityId, int step) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        StudentAttempts.LastAttempt last = attempts.last(studentId, centerId, activityId).orElse(null);
        PublishedCourses.HintContext context = published.hintContext(centerId, courseId, activityId, last == null ? null : last.answer(), languages.of(centerId, studentId, courseId, entitlement.language()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập."));
        if (!context.hintAvailable()) {
            throw new ApiException(HttpStatus.CONFLICT, "HINT_NOT_AVAILABLE", "Bài này không có gợi ý.");
        }
        // Câu hỏi (mọi loại trong EARLY_TYPES): xin gợi ý ngay từ đầu, chưa cần nộp. Bài dự án vẫn đợi bài làm sai.
        boolean early = last == null && EARLY_TYPES.contains(context.type());
        if (!early && (last == null || last.fraction() >= 1.0)) {
            throw new ApiException(HttpStatus.CONFLICT, "HINT_NEEDS_WRONG_ATTEMPT", "Em hãy thử làm bài trước. Gợi ý chỉ có khi em làm chưa đúng.");
        }
        if (last != null && last.fraction() >= 1.0) {
            throw new ApiException(HttpStatus.CONFLICT, "HINT_NEEDS_WRONG_ATTEMPT", "Em đã làm đúng rồi, không cần gợi ý.");
        }
        int done = store.doneHints(studentId, centerId, activityId);
        if (done >= settings.getInt("ai.hint_max_steps")) {
            throw new ApiException(HttpStatus.CONFLICT, "HINT_LIMIT", "Em đã dùng hết các gợi ý của bài này.");
        }
        if (step != done + 1) {
            throw new ApiException(HttpStatus.CONFLICT, "HINT_STEP_INVALID", "Gợi ý kế tiếp là bước " + (done + 1) + ".");
        }
        return "Gợi ý: " + context.title();
    }

    private static AiPipeline.Ask withSummary(AiPipeline.Ask ask, String summary) {
        return ask.withSummary(summary);
    }

    private AiPipeline.Job<Prepared> job(UUID studentId, UUID centerId, UUID activityId, UUID requestId, int step, UUID courseId) {
        return new AiPipeline.Job<>() {
            @Override
            public Prepared prepare() {
                // Đọc lại sau các cổng: ngữ cảnh (kèm đáp án đúng, câu trả lời của em) chỉ đi từ đây tới AI, không ra khỏi server.
                StudentAttempts.LastAttempt last = attempts.last(studentId, centerId, activityId).orElse(null);
                StudentLanguages.Served served = languages.served(centerId, studentId, courseId);
                PublishedCourses.HintContext context = published.hintContext(centerId, courseId, activityId, last == null ? null : last.answer(), served.lang())
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập."));
                if (last == null && !EARLY_TYPES.contains(context.type())) {
                    throw new ApiException(HttpStatus.CONFLICT, "HINT_NEEDS_WRONG_ATTEMPT", "Em hãy thử làm bài trước. Gợi ý chỉ có khi em làm chưa đúng.");
                }
                // Bài dự án (H1): gửi tóm tắt khối và tiêu chí còn thiếu THAY cho câu trả lời (file dự án, chữ em gõ không đi tới AI).
                JsonNode answer = context.project()
                        ? published.projectHintSummary(centerId, courseId, activityId, last.answer(), served.lang()).orElseThrow(
                                () -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập."))
                        : (last == null ? null : context.answer());
                // Bản xuất bản cũ không ghi ngôn ngữ (code null): giữ tiếng Việt như trước.
                return new Prepared(context, answer, store.previousHints(studentId, centerId, activityId), served.code() == null ? "vi" : served.code());
            }

            @Override
            public JsonNode call(Prepared prepared) {
                PublishedCourses.HintContext c = prepared.context();
                AiGateway.HintInput input = new AiGateway.HintInput(prepared.language(), c.type(), c.title(), c.content(), prepared.answer(), prepared.previous(), step);
                String hint = gateway.hint(requestId, input).strip();
                if (hint.isEmpty()) {
                    throw new AiGatewayException("EMPTY_HINT", "AI trả gợi ý rỗng");
                }
                if (c.leaks(hint)) {
                    throw new AiGatewayException("HINT_LEAK", "Gợi ý chứa đáp án");
                }
                ObjectNode result = json.createObjectNode();
                result.put("hint", hint);
                result.put("step", step);
                return result;
            }
        };
    }
}
