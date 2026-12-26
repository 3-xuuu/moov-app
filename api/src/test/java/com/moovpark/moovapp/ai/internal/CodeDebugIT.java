package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.content.internal.activity.CodeLeaks;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AI Code Debugger (B27): đi qua cùng cổng với gợi ý (công tắc riêng, phụ huynh, credit, hoàn khi lỗi), CHỈ giải thích lỗi, không đưa lời giải mẫu: lời giải mẫu không bao giờ
 * tới AI và câu trả lời chứa nó bị chặn. Cổng AI là {@code FakeAiGateway} bọc spy.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CodeDebugIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String SOLUTION = "total = sum(map(int, input().split()))\nprint(total)\n";
    private static final String CODE_TEXT = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cộng các số em được cho.\"}],\"language\":\"PYTHON\",\"timeLimitSeconds\":3,"
            + "\"tests\":[{\"id\":\"t1\",\"input\":\"2 3\",\"expected\":\"5\"},{\"id\":\"t2\",\"input\":\"40 2\",\"expected\":\"42\",\"hidden\":true}],\"sampleSolution\":\"" + SOLUTION.replace("\n", "\\n") + "\"}";
    private static final String MCQ = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Đề\"}],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    AiWallets wallets;
    @Autowired
    TransactionTemplate tx;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    UUID course;
    UUID code;
    UUID plain;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        // Test này kiểm cách trừ Kim cương ngay: tắt lượt miễn phí (AiFreeTurnsIT kiểm lúc bật).
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.free_turns_enabled'");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Python")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Cộng", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        code = activity(lesson, "CODE_TEXT", CODE_TEXT);
        plain = activity(lesson, "MCQ", MCQ);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 20, 20_000L, UUID.randomUUID()));
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.free_turns_enabled'");
    }

    @Test
    void theSwitchStartsOffAndTheStatusShowsTheCost() throws Exception {
        aiStatus(anna).andExpect(jsonPath("$.codeDebugEnabled").value(false)).andExpect(jsonPath("$.codeDebugCost").value(2));
        debug(anna, code, UUID.randomUUID(), "print(1)", "").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        assertThat(balance()).isEqualTo(20);
        verify(gateway, never()).codeDebug(any(), any());
        setSwitch(true);
        aiStatus(anna).andExpect(jsonPath("$.codeDebugEnabled").value(true));
    }

    @Test
    void anExplanationCostsCreditAndTheRequestIdMakesItIdempotent() throws Exception {
        jdbc.update("UPDATE enrollments SET ai_buddy_included = true, ai_buddy_daily_cap = 30 WHERE student_id = ?", anna.studentId());
        setSwitch(true);
        UUID request = UUID.randomUUID();
        debug(anna, code, request, "print(1 +)", "SyntaxError: invalid syntax").andExpect(status().isOk())
                .andExpect(jsonPath("$.explanation").value(org.hamcrest.Matchers.containsString("SyntaxError"))).andExpect(jsonPath("$.line").value(1)).andExpect(jsonPath("$.balance").value(18));
        // Gửi lại cùng mã (mạng lỗi): cùng kết quả, không gọi AI hay trừ credit lần hai.
        debug(anna, code, request, "print(1 +)", "SyntaxError: invalid syntax").andExpect(status().isOk()).andExpect(jsonPath("$.line").value(1)).andExpect(jsonPath("$.balance").value(18));
        verify(gateway, times(1)).codeDebug(any(), any());
        assertThat(balance()).isEqualTo(18);
        // Mã của em và lời giải mẫu: AI nhận đề, mã và lỗi; KHÔNG nhận lời giải mẫu. Nhật ký chỉ có tên bài, không có mã.
        ArgumentCaptor<AiGateway.CodeDebugInput> input = ArgumentCaptor.forClass(AiGateway.CodeDebugInput.class);
        verify(gateway).codeDebug(any(), input.capture());
        assertThat(input.getValue().language()).isEqualTo("PYTHON");
        assertThat(input.getValue().task()).contains("Cộng các số");
        assertThat(input.getValue().code()).isEqualTo("print(1 +)");
        assertThat(input.getValue().toString()).doesNotContain("sum(map");
        Map<String, Object> row = jdbc.queryForMap("SELECT feature, summary, credits, status, result::text AS result FROM ai_requests WHERE request_id = ?", request);
        assertThat(row.get("feature")).isEqualTo("CODE_DEBUG");
        assertThat((String) row.get("summary")).startsWith("Tìm lỗi mã:").doesNotContain("print(1 +)");
        assertThat((String) row.get("result")).doesNotContain("print(1 +)");
        assertThat(row.get("credits")).isEqualTo(2);
    }

    @Test
    void failedTestsAreLookedUpOnTheServerAndHiddenOrUnknownTestsNeverReachTheAi() throws Exception {
        setSwitch(true);
        ObjectNode failed = json.createObjectNode();
        failed.putArray("failedTests").addObject().put("testId", "t1").put("output", "23");
        failed.withArray("failedTests").addObject().put("testId", "t2").put("output", "402");
        failed.withArray("failedTests").addObject().put("testId", "nope").put("output", "x");
        failed.withArray("failedTests").addObject().put("testId", "t1").put("output", "again");
        debugWith(anna, code, UUID.randomUUID(), "print(23)", "", failed.get("failedTests")).andExpect(status().isOk());
        ArgumentCaptor<AiGateway.CodeDebugInput> input = ArgumentCaptor.forClass(AiGateway.CodeDebugInput.class);
        verify(gateway).codeDebug(any(), input.capture());
        // Đầu vào và đầu ra mong đợi do server tra; test ẩn (t2), mã lạ và mã lặp bị bỏ.
        assertThat(input.getValue().failedTests()).containsExactly(new AiGateway.FailedTest("2 3", "5", "23"));
        assertThat(input.getValue().toString()).doesNotContain("40 2").doesNotContain("42");
    }

    @Test
    void failedTestsAreOptionalCappedAndTheOutputIsClipped() throws Exception {
        setSwitch(true);
        debug(anna, code, UUID.randomUUID(), "print(1)", "").andExpect(status().isOk());
        ArgumentCaptor<AiGateway.CodeDebugInput> first = ArgumentCaptor.forClass(AiGateway.CodeDebugInput.class);
        verify(gateway).codeDebug(any(), first.capture());
        assertThat(first.getValue().failedTests()).isEmpty();
        // Đầu ra thật dài (tới trần của bộ chạy) được cắt còn 2 000 ký tự khi gửi cho AI.
        ObjectNode long5000 = json.createObjectNode();
        long5000.putArray("failedTests").addObject().put("testId", "t1").put("output", "9".repeat(5_000));
        debugWith(anna, code, UUID.randomUUID(), "print(2)", "", long5000.get("failedTests")).andExpect(status().isOk());
        ArgumentCaptor<AiGateway.CodeDebugInput> second = ArgumentCaptor.forClass(AiGateway.CodeDebugInput.class);
        verify(gateway, times(2)).codeDebug(any(), second.capture());
        assertThat(second.getValue().failedTests().get(0).actual()).hasSize(2_000);
        // Quá 5 phần tử, đầu ra quá trần, hay thiếu mã test: 400, không trừ credit.
        long balance = balance();
        ObjectNode six = json.createObjectNode();
        for (int i = 0; i < 6; i++) {
            six.withArray("failedTests").addObject().put("testId", "t1").put("output", "x");
        }
        debugWith(anna, code, UUID.randomUUID(), "print(3)", "", six.get("failedTests")).andExpect(status().isBadRequest());
        ObjectNode huge = json.createObjectNode();
        huge.putArray("failedTests").addObject().put("testId", "t1").put("output", "9".repeat(5_001));
        debugWith(anna, code, UUID.randomUUID(), "print(4)", "", huge.get("failedTests")).andExpect(status().isBadRequest());
        ObjectNode blank = json.createObjectNode();
        blank.putArray("failedTests").addObject().put("output", "x");
        debugWith(anna, code, UUID.randomUUID(), "print(5)", "", blank.get("failedTests")).andExpect(status().isBadRequest());
        assertThat(balance()).isEqualTo(balance);
    }

    @Test
    void anAnswerThatRevealsTheSampleSolutionIsBlockedAndTheCreditIsRefunded() throws Exception {
        setSwitch(true);
        UUID request = UUID.randomUUID();
        debug(anna, code, request, "x = 1", "fake-leak:Hãy viết:\ntotal = sum(map(int, input().split()))\nprint(total)").andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("AI_FAILED"));
        assertThat(balance()).isEqualTo(20);
        assertThat(jdbc.queryForMap("SELECT status, refunded, error_code FROM ai_requests WHERE request_id = ?", request)).containsEntry("status", "FAILED").containsEntry("refunded", true).containsEntry("error_code", "CODE_LEAK");
        // Lỗi của AI cũng hoàn credit.
        debug(anna, code, UUID.randomUUID(), "x = 1", "fake-fail").andExpect(status().isBadGateway());
        assertThat(balance()).isEqualTo(20);
    }

    @Test
    void onlyAProgrammingActivityOfAnEnrolledCourseAcceptsTheRequestAndTheCodeMustBeSane() throws Exception {
        setSwitch(true);
        debug(anna, plain, UUID.randomUUID(), "print(1)", "").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        debug(anna, UUID.randomUUID(), UUID.randomUUID(), "print(1)", "").andExpect(status().isNotFound());
        debug(bea, code, UUID.randomUUID(), "print(1)", "").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        debug(anna, code, UUID.randomUUID(), "   ", "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        debug(anna, code, UUID.randomUUID(), "x".repeat(20_001), "").andExpect(status().isBadRequest());
        debug(anna, code, UUID.randomUUID(), "print(1)", "e".repeat(2_001)).andExpect(status().isBadRequest());
        assertThat(balance()).isEqualTo(20);
        verify(gateway, never()).codeDebug(any(), any());
    }

    @Test
    void theParentCanSwitchItOff() throws Exception {
        setSwitch(true);
        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = false", anna.studentId());
        debug(anna, code, UUID.randomUUID(), "print(1)", "").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        assertThat(balance()).isEqualTo(20);
    }

    @Test
    void leakDetectionCatchesTheSolutionHoweverItIsFormattedButNotAHintAboutOneLine() {
        String solution = "a, b = map(int, input().split())  # đọc hai số\nprint(a + b)  # in tổng\n";
        // Khớp nguyên lời giải, bất kể khoảng trắng, hoa thường, chú thích hay dấu cách không ngắt.
        assertThat(CodeLeaks.leaks("Viết a,b=map(int,input().split()) print(a+b)", solution, "x", "")).isTrue();
        assertThat(CodeLeaks.leaks("A,\u00A0B = MAP(INT, INPUT().SPLIT())\nPRINT(A + B)", solution, "x", "")).isTrue();
        // Gợi ý một dòng (lỗi gần giống một dòng của lời giải) KHÔNG bị chặn: nếu không gần như mọi lượt bị hoàn credit.
        assertThat(CodeLeaks.leaks("Đổi dòng đầu thành a, b = map(int, input().split()) để chuyển sang số.", solution, "a, b = input().split()", "")).isFalse();
        // Dòng của em và dòng của đề (mã khởi đầu) không bị coi là lộ.
        String twoLines = "total = sum(map(int, input().split()))\nresult = total * 2 + offset\n";
        assertThat(CodeLeaks.leaks("Dòng này của em: total = sum(map(int, input().split()))", twoLines, "total = sum(map(int, input().split()))", "")).isFalse();
        assertThat(CodeLeaks.leaks("Bắt đầu từ def solve(numbers): rồi total = sum(numbers)", "def solve(numbers):\n    total = sum(numbers)\n    return total\n", "x", "def solve(numbers):")).isFalse();
        // Lời giải một dòng: khớp dòng đó là lộ. Lời giải hai dòng trở lên: khớp nguyên cả khối mới là lộ (một dòng đơn lẻ chỉ là gợi ý).
        assertThat(CodeLeaks.leaks("Em thử total = sum(map(int, input().split())) nhé", "total = sum(map(int, input().split()))", "x", "")).isTrue();
        assertThat(CodeLeaks.leaks("Em thử total = sum(map(int, input().split())) nhé", "total = sum(map(int, input().split()))\nprint(total)\n", "x", "")).isFalse();
        assertThat(CodeLeaks.leaks("Em thử total = sum(map(int, input().split()))\nprint(total) nhé", "total = sum(map(int, input().split()))\nprint(total)\n", "x", "")).isTrue();
        assertThat(CodeLeaks.leaks("Em chỉ cần print(a + b)", "print(a + b)", "x", "")).isTrue();
        assertThat(CodeLeaks.leaks("Em xem lại vòng lặp và kiểu dữ liệu", solution, "x", "")).isFalse();
        // Chú thích không tính.
        assertThat(CodeLeaks.leaks("# bước một: đọc số", "# bước một: đọc số\nprint(1)", "", "")).isFalse();
    }

    @Test
    void onceTheFreeTurnsAreGoneTheDebuggerNeedsAnAcceptedCost() throws Exception {
        setSwitch(true);
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.free_turns_enabled'");
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.free_daily'");
        try {
            UUID request = UUID.randomUUID();
            debug(anna, code, request, "print(1 +)", "SyntaxError").andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("AI_NEEDS_PAYMENT"))
                    .andExpect(jsonPath("$.details.cost").value(2)).andExpect(jsonPath("$.details.balance").value(20)).andExpect(jsonPath("$.details.freeDaily").value(0));
            verify(gateway, never()).codeDebug(any(), any());
            mvc.perform(post("/api/student/courses/" + course + "/activities/" + code + "/debug").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                            .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("requestId", request.toString()).put("code", "print(1 +)").put("error", "SyntaxError").put("acceptedCost", 2).toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(18));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'ai.free_daily'");
        }
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private long balance() {
        return wallets.balance(anna.studentId());
    }

    private void setSwitch(boolean on) {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'ai.code_debug_enabled'", String.valueOf(on));
    }

    private void resetSettings() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("ai.enabled", "true");
        defaults.put("ai.cooldown_seconds", "0");
        defaults.put("ai.daily_cap", "50");
        defaults.put("ai.cost_code_debug", "2");
        defaults.put("ai.ip_max_per_minute", "120");
        defaults.put("ai.ip_block_minutes", "30");
        defaults.put("ai.code_debug_enabled", "false");
        defaults.forEach((key, value) -> jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key));
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private ResultActions aiStatus(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/ai/status").header("X-Forwarded-Host", host("a")).cookie(by.cookies()));
    }

    private ResultActions debug(StudentFixtures.Browser by, UUID activityId, UUID requestId, String source, String error) throws Exception {
        return debugWith(by, activityId, requestId, source, error, null);
    }

    /** {@code failedTests} null thì thân không có trường đó (app cũ). */
    private ResultActions debugWith(StudentFixtures.Browser by, UUID activityId, UUID requestId, String source, String error, JsonNode failedTests) throws Exception {
        ObjectNode content = json.createObjectNode().put("requestId", requestId.toString()).put("code", source).put("error", error);
        if (failedTests != null) {
            content.set("failedTests", failedTests);
        }
        MockHttpServletRequestBuilder request = post("/api/student/courses/" + course + "/activities/" + activityId + "/debug").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(content.toString());
        return mvc.perform(request);
    }

    private UUID activity(UUID lessonId, String type, String contentJson) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        staff(post(base("/lessons/" + lessonId + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
