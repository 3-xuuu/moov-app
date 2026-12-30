package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * AI Code Debugger (B27): giải thích lỗi trong mã Python hay JavaScript của em và chỉ ra dòng lỗi. Đi qua {@link AiPipeline} như gợi ý (công tắc {@code ai.code_debug_enabled},
 * phụ huynh cho phép, hạn mức, trừ {@code ai.cost_code_debug} credit, hoàn khi lỗi). CHỈ giải thích, không đưa lời giải: lời giải mẫu của bài KHÔNG gửi cho AI, và câu trả lời chứa
 * lời giải mẫu (cả hay một dòng đáng kể của nó, trừ dòng em đã viết) bị chặn (lượt FAILED, hoàn credit): quy tắc 6 của AGENTS.md. Mã của em chỉ đi tới AI, KHÔNG lưu ở nhật ký.
 */
@Service
class CodeDebugService {

    /** Tối đa của mã em gửi (trùng {@code ActivityContent.CodeText.MAX_CODE}) và của thông báo lỗi. */
    static final int MAX_CODE = 20_000;
    static final int MAX_ERROR = 2_000;
    /** Test trượt gửi kèm tối đa bấy nhiêu; đầu ra thật gửi cho AI cắt còn {@link #MAX_ACTUAL} (cùng cỡ đầu vào và đầu ra mong đợi), nhưng app có thể gửi tới {@link #MAX_RUN_OUTPUT} (trần đầu ra của bộ chạy). */
    static final int MAX_FAILED_TESTS = 5;
    static final int MAX_ACTUAL = 2_000;
    static final int MAX_RUN_OUTPUT = 5_000;

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final StudentEnrollments enrollments;
    private final StudentLanguages languages;
    private final PublishedCourses published;
    private final PlatformSettings settings;
    private final AiWallets wallets;
    private final ObjectMapper json;

    CodeDebugService(AiPipeline pipeline, AiGateway gateway, StudentEnrollments enrollments, PublishedCourses published, PlatformSettings settings, AiWallets wallets, ObjectMapper json, StudentLanguages languages) {
        this.languages = languages;
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.enrollments = enrollments;
        this.published = published;
        this.settings = settings;
        this.wallets = wallets;
        this.json = json;
    }

    /**
     * @param error thông báo lỗi lúc chạy, hoặc rỗng khi mã chạy được mà đầu ra sai
     * @param failedTests test em đang trượt (null hay rỗng nếu chưa có): chỉ tra theo mã trong các test KHÔNG ẨN của bài, mã lạ hay của test ẩn bị bỏ
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code ACTIVITY_NOT_FOUND} (không phải bài lập trình bằng chữ), 400
     *                      {@code CODE_INVALID} (mã trống hay quá dài); và các lỗi của {@link AiPipeline}
     */
    AiStudentController.AiCodeDebugView debug(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, String code, String error, List<AiStudentController.AiFailedRun> failedTests, Integer acceptedCost, String clientIp) {
        int cost = settings.getInt("ai.cost_code_debug");
        AiPipeline.Ask probe = new AiPipeline.Ask(studentId, centerId, requestId, "CODE_DEBUG", activityId, null, cost, clientIp);
        JsonNode stored = pipeline.replay(probe).orElse(null);
        if (stored == null) {
            String title = validate(studentId, centerId, courseId, activityId, code);
            AiPipeline.Ask ask = new AiPipeline.Ask(studentId, centerId, requestId, "CODE_DEBUG", activityId, "Tìm lỗi mã: " + title, cost, clientIp).withAcceptedCost(acceptedCost);
            stored = pipeline.run(ask, job(studentId, centerId, courseId, activityId, requestId, code, error == null ? "" : error, failedTests == null ? List.of() : failedTests));
        }
        JsonNode line = stored.path("line");
        return new AiStudentController.AiCodeDebugView(requestId, stored.path("explanation").asText(), line.isInt() ? line.asInt() : null, wallets.balance(studentId));
    }

    /** @return tên bài (làm tóm tắt cho phụ huynh) */
    private String validate(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String code) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        PublishedCourses.CodeDebugContext context = published.codeDebugContext(centerId, courseId, activityId, languages.of(centerId, studentId, courseId, entitlement.language()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài lập trình."));
        if ("EXAM".equals(context.lessonKind())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài lập trình.");
        }
        if (code == null || code.isBlank() || code.length() > MAX_CODE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CODE_INVALID", "Mã bắt buộc và tối đa " + MAX_CODE + " ký tự.");
        }
        return context.title();
    }

    /**
     * Ghép mã test em báo trượt với test không ẩn của bài. Đầu vào và đầu ra mong đợi lấy ở server (app không gửi, nên không giả được); test ẩn không có trong
     * {@code context.tests()} nên không bao giờ tới AI. Mỗi test một lần, giữ thứ tự app gửi, tối đa {@link #MAX_FAILED_TESTS}.
     */
    private static List<AiGateway.FailedTest> failedTests(PublishedCourses.CodeDebugContext context, List<AiStudentController.AiFailedRun> runs) {
        Map<String, PublishedCourses.VisibleTest> visible = new HashMap<>();
        context.tests().forEach(test -> visible.put(test.id(), test));
        Set<String> seen = new HashSet<>();
        List<AiGateway.FailedTest> out = new ArrayList<>();
        for (AiStudentController.AiFailedRun run : runs) {
            PublishedCourses.VisibleTest test = visible.get(run.testId());
            if (test == null || !seen.add(test.id()) || out.size() == MAX_FAILED_TESTS) {
                continue;
            }
            String actual = run.output() == null ? "" : run.output();
            out.add(new AiGateway.FailedTest(test.input(), test.expected(), actual.length() > MAX_ACTUAL ? actual.substring(0, MAX_ACTUAL) : actual));
        }
        return out;
    }

    private AiPipeline.Job<PublishedCourses.CodeDebugContext> job(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID requestId, String code, String error,
                                                                         List<AiStudentController.AiFailedRun> failedRuns) {
        return new AiPipeline.Job<>() {
            @Override
            public PublishedCourses.CodeDebugContext prepare() {
                // Đọc lại sau các cổng: lời giải mẫu chỉ phục vụ việc chặn lộ ở server, không đi tới AI.
                return published.codeDebugContext(centerId, courseId, activityId, languages.of(centerId, studentId, courseId)).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài lập trình."));
            }

            @Override
            public JsonNode call(PublishedCourses.CodeDebugContext context) {
                String clipped = error.length() > MAX_ERROR ? error.substring(0, MAX_ERROR) : error;
                AiGateway.CodeDebugResult result = gateway.codeDebug(requestId, new AiGateway.CodeDebugInput(context.language(), context.task(), code, clipped, failedTests(context, failedRuns),
                        languages.served(centerId, studentId, courseId).code()));
                String explanation = result.explanation() == null ? "" : result.explanation().strip();
                if (explanation.isEmpty()) {
                    throw new AiGatewayException("EMPTY_EXPLANATION", "AI trả giải thích rỗng");
                }
                if (context.leaks(explanation, code)) {
                    throw new AiGatewayException("CODE_LEAK", "Giải thích chứa lời giải mẫu");
                }
                ObjectNode out = json.createObjectNode();
                out.put("explanation", explanation);
                int lines = code.split("\\R", -1).length;
                // Dòng ngoài mã của em là AI nhầm: bỏ, vẫn giữ lời giải thích.
                if (result.line() != null && result.line() >= 1 && result.line() <= lines) {
                    out.put("line", result.line());
                }
                return out;
            }
        };
    }
}
