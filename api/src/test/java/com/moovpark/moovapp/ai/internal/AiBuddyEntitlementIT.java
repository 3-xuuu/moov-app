package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.Sb3Fixtures;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Quyền AI Buddy kèm gói (Nhóm 11, K4c) và đường HTTP của "Hỏi Buddy" (K12, {@link BuddyController}). Khoá thường: Buddy trừ {@code ai.cost_buddy} Kim cương, tính vào trần
 * {@code ai.daily_cap}. Khoá có quyền học kèm AI Buddy: 0 Kim cương, trần ngày RIÊNG (của gói hay {@code ai.buddy_included_daily_cap}) không dính {@code ai.daily_cap}.
 * Cổng AI là {@code FakeAiGateway} (test đặt {@code moovapp.ai.mode=fake}).
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiBuddyEntitlementIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String DESIGN = "{\"components\":[{\"id\":\"Nut1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]}";
    private static final String APP = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app có nút.\"}],\"design\":" + DESIGN + ",\"blocks\":[],"
            + "\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":1},\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"EXPL-secret\"}";

    private static final String STAGE = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo đi 10 bước.\"}],\"rubric\":{\"requiredSprites\":[\"mèo\"],\"requiredOpcodes\":[\"motion_movesteps\"],"
            + "\"requiredEvents\":[\"event_whenflagclicked\"],\"minBlocks\":3},\"explanation\":\"EXPL-STAGE-secret\"}";
    private static final String JR = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo đi 10 bước.\"}],\"rubric\":{\"minSprites\":2,\"minPages\":1,\"requiredOpcodes\":[\"onflag\",\"forward\"],\"minBlocks\":4},"
            + "\"explanation\":\"EXPL-JR-secret\"}";
    // File .aia của em có chữ riêng tư (số điện thoại, email, tên thành phần): chỉ phần cấu trúc được phép tới AI.
    private static final String SCM = "#|\n$JSON\n{\"authURL\":[\"ai2.appinventor.mit.edu\"],\"YaVersion\":\"208\",\"Source\":\"Form\",\"Properties\":{\"$Name\":\"Screen1\",\"$Type\":\"Form\",\"$Version\":\"27\","
            + "\"AppName\":\"BiMat\",\"Title\":\"Số của Na 0901234567\",\"$Components\":["
            + "{\"$Name\":\"NutCuaNa\",\"$Type\":\"Button\",\"$Version\":\"6\",\"Text\":\"Gọi Na 0901234567\"},"
            + "{\"$Name\":\"Nhan1\",\"$Type\":\"Label\",\"$Version\":\"5\",\"Text\":\"na@example.com\"}]}}\n|#";
    private static final String BKY = "<xml xmlns=\"http://www.w3.org/1999/xhtml\"><block type=\"component_event\" id=\"a\" x=\"10\" y=\"10\">"
            + "<mutation component_type=\"Button\" is_generic=\"false\" instance_name=\"NutCuaNa\" event_name=\"Click\"></mutation><field name=\"COMPONENT_SELECTOR\">NutCuaNa</field>"
            + "<statement name=\"DO\"><block type=\"component_set_get\" id=\"b\"><mutation component_type=\"Label\" set_or_get=\"set\" property_name=\"Text\" instance_name=\"Nhan1\"></mutation>"
            + "<value name=\"VALUE\"><block type=\"text\" id=\"c\"><field name=\"TEXT\">Số của Na 0901234567</field></block></value></block></statement></block></xml>";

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
    Cookie ownerA;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID project;
    UUID stage;
    UUID jr;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Xưởng App")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID lesson = lesson(module, "Làm app", "STANDARD");
        project = activity(lesson, "APP_BUILDER", APP);
        stage = activity(lesson, "BLOCK_STAGE", STAGE);
        jr = activity(lesson, "BLOCK_JR", JR);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 50, 50_000L, UUID.randomUUID()));
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Khoá thường: trừ Kim cương, trần chung ────────────────────────────────

    @Test
    void anOrdinaryCourseSpendsDiamondsAndCountsAgainstTheGeneralDailyCap() throws Exception {
        aiStatus().andExpect(status().isOk()).andExpect(jsonPath("$.buddyEnabled").value(true)).andExpect(jsonPath("$.buddyIncluded").value(false)).andExpect(jsonPath("$.buddyCost").value(2));

        ask(anna, UUID.randomUUID(), "Làm sao cho nút đổi chữ?").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(48)).andExpect(jsonPath("$.usesLeft").doesNotExist());
        assertThat(balance()).isEqualTo(48);
        assertThat(jdbc.queryForObject("SELECT credits FROM ai_requests WHERE feature = 'BUDDY'", Integer.class)).isEqualTo(2);

        // Trần chung ai.daily_cap áp dụng: đặt 1 thì lượt thứ hai bị chặn và không tốn gì.
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.daily_cap'");
        ask(anna, UUID.randomUUID(), "Câu hai").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_DAILY_CAP"));
        assertThat(balance()).isEqualTo(48);
    }

    // ── Khoá kèm AI Buddy: miễn Kim cương, trần riêng ─────────────────────────

    @Test
    void anIncludedCourseIsFreeAndUsesItsOwnDailyCapIgnoringTheGeneralOne() throws Exception {
        includeBuddy(2);
        // Trần chung đặt 1: nếu quyền kèm gói vẫn dính nó thì lượt thứ hai đã bị chặn.
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.daily_cap'");

        aiStatus().andExpect(jsonPath("$.buddyIncluded").value(true)).andExpect(jsonPath("$.buddyDailyCap").value(2)).andExpect(jsonPath("$.buddyUsesLeft").value(2));
        ask(anna, UUID.randomUUID(), "Lượt một").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50)).andExpect(jsonPath("$.usesLeft").value(1));
        ask(anna, UUID.randomUUID(), "Lượt hai").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50)).andExpect(jsonPath("$.usesLeft").value(0));
        assertThat(jdbc.queryForObject("SELECT coalesce(sum(credits), 0) FROM ai_requests WHERE feature = 'BUDDY'", Integer.class)).isZero();

        // Hết trần riêng: bị chặn, không tốn gì, và trạng thái nói còn 0.
        ask(anna, UUID.randomUUID(), "Lượt ba").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_DAILY_CAP"));
        assertThat(balance()).isEqualTo(50);
        aiStatus().andExpect(jsonPath("$.buddyUsesLeft").value(0));
    }

    @Test
    void theDefaultCapComesFromTheSettingWhenTheProductDoesNotSetOne() throws Exception {
        includeBuddy(null);
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'ai.buddy_included_daily_cap'");
        aiStatus().andExpect(jsonPath("$.buddyDailyCap").value(3)).andExpect(jsonPath("$.buddyUsesLeft").value(3));
    }

    @Test
    void anAiFailureOnAnIncludedCourseGivesTheUseBackAndChargesNothing() throws Exception {
        includeBuddy(1);
        ask(anna, UUID.randomUUID(), "fake-fail em hỏi").andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
        assertThat(balance()).isEqualTo(50);
        // Lượt hỏng đã trả lại hạn mức: lượt duy nhất của em hôm nay còn nguyên.
        aiStatus().andExpect(jsonPath("$.buddyUsesLeft").value(1));
        ask(anna, UUID.randomUUID(), "Lượt thật").andExpect(status().isOk());
    }

    @Test
    void theSameRequestIdReplaysTheStoredAnswerWithoutUsingAnotherTurn() throws Exception {
        includeBuddy(5);
        UUID requestId = UUID.randomUUID();
        String first = ask(anna, requestId, "Một câu hỏi").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String again = ask(anna, requestId, "Một câu hỏi").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(again).path("answer").asText()).isEqualTo(json.readTree(first).path("answer").asText());
        assertThat(again).contains("\"usesLeft\":4");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_requests WHERE feature = 'BUDDY'", Integer.class)).isEqualTo(1);
    }

    @Test
    void theFlagMeansNothingOnceTheEnrollmentHasExpired() throws Exception {
        includeBuddy(5);
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour'");
        ask(anna, UUID.randomUUID(), "Hết hạn rồi").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        // Hạn đã hết thì trạng thái cũng không còn nhận gói.
        aiStatus().andExpect(jsonPath("$.buddyIncluded").value(false));
    }

    @Test
    void parentAndPlatformSwitchesStillApplyToAnIncludedCourse() throws Exception {
        includeBuddy(5);
        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = false", anna.studentId());
        ask(anna, UUID.randomUUID(), "Phụ huynh tắt").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));

        jdbc.update("UPDATE student_parent_settings SET ai_enabled = true WHERE student_id = ?", anna.studentId());
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.buddy_enabled'");
        ask(anna, UUID.randomUUID(), "Nền tảng tắt Buddy").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
    }

    // ── HTTP của BuddyController ──────────────────────────────────────────────

    @Test
    void theEndpointsRequireASessionAndAnEnrolledStudent() throws Exception {
        mvc.perform(post(buddyUrl(course, project)).header("X-Forwarded-Host", host()).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(body(UUID.randomUUID(), "Xin chào")))
                .andExpect(status().isUnauthorized());

        StudentFixtures.Browser bob = students.login("student2@example.com", null);
        ask(bob, UUID.randomUUID(), "Em chưa có khoá").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        // Khoá không có hay bài không phải bài dự án: cùng 404, không nói khoá nào tồn tại.
        mvc.perform(post(buddyUrl(UUID.randomUUID(), project)).header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), "Khoá lạ"))).andExpect(status().isNotFound());
        mvc.perform(post(buddyUrl(course, UUID.randomUUID())).header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), "Bài lạ"))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        assertThat(balance()).isEqualTo(50);
    }

    @Test
    void aBadQuestionIsRefusedBeforeAnythingIsSpent() throws Exception {
        ask(anna, UUID.randomUUID(), "   ").andExpect(status().is4xxClientError());
        ask(anna, UUID.randomUUID(), "Gọi em theo số 0912 345 678 nhé").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BUDDY_CONTACT_REFUSED"));
        assertThat(balance()).isEqualTo(50);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_requests WHERE feature = 'BUDDY' AND status = 'DONE'", Integer.class)).isZero();
    }

    @Test
    void uploadedFilesAreCheckedAndNeverStored() throws Exception {
        UUID requestId = UUID.randomUUID();
        // Không phải .aia (không là zip): 400, hoàn mọi thứ.
        mvc.perform(multipart(buddyUrl(course, project) + "/upload?requestId=" + requestId + "&question=" + enc("Sao app không chạy?")).file(new MockMultipartFile("file", "app.aia", "application/octet-stream", "không phải zip".getBytes()))
                .header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BUDDY_FILE_INVALID"));
        // File rỗng.
        mvc.perform(multipart(buddyUrl(course, project) + "/upload?requestId=" + UUID.randomUUID() + "&question=" + enc("File rỗng")).file(new MockMultipartFile("file", "app.aia", "application/octet-stream", new byte[0]))
                .header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isBadRequest());
        // Thiếu câu hỏi trên query: 400, không đụng tới file.
        mvc.perform(multipart(buddyUrl(course, project) + "/upload?requestId=" + UUID.randomUUID()).file(new MockMultipartFile("file", "app.aia", "application/octet-stream", new byte[] {1}))
                .header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isBadRequest());
        assertThat(balance()).isEqualTo(50);
    }

    @Test
    void screenshotsAreOffByDefault() throws Exception {
        mvc.perform(multipart(buddyUrl(course, project) + "/image?requestId=" + UUID.randomUUID() + "&question=" + enc("Xem ảnh giúp em")).file(new MockMultipartFile("image", "a.png", "image/png", new byte[] {1, 2, 3}))
                .header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUDDY_IMAGE_OFF"));
        assertThat(balance()).isEqualTo(50);
    }

    // ── File và ảnh hợp lệ: chỉ tóm tắt cấu trúc tới AI, không lưu gì ───────────

    @Test
    void aValidAiaReachesTheAiOnlyAsAStructureSummary() throws Exception {
        byte[] aia = zip(Map.of("youngandroidproject/project.properties", "name=BiMat\n".getBytes(StandardCharsets.UTF_8),
                "src/appinventor/ai_na/BiMat/Screen1.scm", SCM.getBytes(StandardCharsets.UTF_8), "src/appinventor/ai_na/BiMat/Screen1.bky", BKY.getBytes(StandardCharsets.UTF_8)));
        long mediaBefore = jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class);

        upload("/upload", project, "file", "bimat.aia", "application/octet-stream", aia, "Sao nút không đổi chữ?").andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").isNotEmpty()).andExpect(jsonPath("$.balance").value(48));

        AiGateway.BuddyInput sent = sentToTheAi();
        assertThat(sent.tool()).isEqualTo("APP_BUILDER");
        // Dấu cách của câu hỏi ở query string (`+` hay `%20`) không được biến thành dấu cộng.
        assertThat(sent.question()).isEqualTo("Sao nút không đổi chữ?");
        assertThat(sent.image()).isNull();
        assertThat(sent.projectSummary().path("componentTypes").toString()).contains("Button").contains("Label");
        assertThat(sent.projectSummary().path("events").toString()).contains("Button.Click");
        assertThat(sent.projectSummary().path("blocks").asInt()).isPositive();
        // Không có số điện thoại, email, tên thành phần, tên app hay chữ em gõ trong thứ gửi đi (câu hỏi của em thì có: đó là câu em hỏi).
        String all = sent.projectSummary().toString() + sent.rubric();
        assertThat(all).doesNotContain("0901234567").doesNotContain("na@example.com").doesNotContain("NutCuaNa").doesNotContain("BiMat").doesNotContain("EXPL-secret");
        // File không được lưu ở đâu.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class)).isEqualTo(mediaBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_projects", Long.class)).isZero();
    }

    @Test
    void queryStringsReadPlusAsASpaceAndPercentTwoBAsAPlus() {
        org.springframework.mock.web.MockHttpServletRequest request = new org.springframework.mock.web.MockHttpServletRequest();
        // Trình duyệt dạng form (URLSearchParams) gửi dấu cách là `+`; dấu cộng thật phải là %2B.
        request.setQueryString("question=Sao+n%C3%BAt+1%2B1+%3F&requestId=abc");
        Map<String, String> query = AiStudentController.query(request);
        assertThat(query.get("question")).isEqualTo("Sao nút 1+1 ?");
        assertThat(query.get("requestId")).isEqualTo("abc");
    }

    @Test
    void aValidSb3IsSummarisedWithoutSpriteNamesAndTheJrToolDoesNotTakeFiles() throws Exception {
        byte[] sb3 = Sb3Fixtures.project(List.of("MèoCủaNa"), Map.of("event_whenflagclicked", 1, "motion_movesteps", 2));
        upload("/upload", stage, "file", "meo.sb3", "application/octet-stream", sb3, "Con mèo không đi?").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(48));

        AiGateway.BuddyInput sent = sentToTheAi();
        assertThat(sent.tool()).isEqualTo("BLOCK_STAGE");
        String summary = sent.projectSummary().toString();
        assertThat(summary).contains("motion_movesteps").doesNotContain("MèoCủaNa").doesNotContain("EXPL-STAGE-secret");

        // Sân khấu Bé không có định dạng file nhận vào: 409, không tốn gì.
        upload("/upload", jr, "file", "meo.sb3", "application/octet-stream", sb3, "Tải lên Jr").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUDDY_UPLOAD_NOT_SUPPORTED"));
        assertThat(balance()).isEqualTo(48);
    }

    @Test
    void aScreenshotIsRedrawnCountsSeveralUsesAndIsNeverKept() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.buddy_image_enabled'");
        byte[] png = png(64, 48);

        // Ảnh tính ai.buddy_image_uses (3) lượt: 3 x 2 = 6 Kim cương.
        upload("/image", project, "image", "man-hinh.png", "image/png", png, "Màn hình của em sao rồi?").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(44));
        assertThat(jdbc.queryForObject("SELECT credits FROM ai_requests WHERE feature = 'BUDDY'", Integer.class)).isEqualTo(6);
        AiGateway.BuddyInput sent = sentToTheAi();
        assertThat(sent.image()).isNotNull();
        assertThat(sent.image().mediaType()).isEqualTo("image/png");
        // Ảnh gửi đi là ảnh VẼ LẠI: vẫn đọc được thành ảnh PNG.
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(sent.image().bytes()))).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class)).isZero();

        // File không phải ảnh, hay quá cỡ: bị từ chối, không tốn gì.
        upload("/image", project, "image", "gia.png", "image/png", "không phải ảnh".getBytes(StandardCharsets.UTF_8), "Ảnh giả").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BUDDY_IMAGE_INVALID"));
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'ai.buddy_image_max_bytes'");
        upload("/image", project, "image", "to.png", "image/png", noisyPng(), "Ảnh to").andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("BUDDY_IMAGE_TOO_LARGE"));
        assertThat(balance()).isEqualTo(44);
    }

    @Test
    void aScreenshotOnAnIncludedCourseUsesSeveralOfTheDailyTurns() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.buddy_image_enabled'");
        includeBuddy(4);
        upload("/image", project, "image", "man-hinh.png", "image/png", png(64, 48), "Xem giúp em").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50)).andExpect(jsonPath("$.usesLeft").value(1));
        // Còn 1 lượt mà ảnh cần 3: bị chặn, và 1 lượt còn lại không bị mất.
        upload("/image", project, "image", "man-hinh.png", "image/png", png(64, 48), "Xem tiếp").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_DAILY_CAP"));
        aiStatus().andExpect(jsonPath("$.buddyUsesLeft").value(1));
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    /** Quyền học của Anna kèm AI Buddy; {@code cap} null là theo setting. */
    private void includeBuddy(Integer cap) {
        jdbc.update("UPDATE enrollments SET ai_buddy_included = true, ai_buddy_daily_cap = ? WHERE student_id = ?", cap, anna.studentId());
    }

    private static String host() {
        return "center-a.app.moovpark.com";
    }

    private static String enc(String s) {
        return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String buddyUrl(UUID courseId, UUID activityId) {
        return "/api/student/courses/" + courseId + "/activities/" + activityId + "/buddy";
    }

    private ResultActions upload(String path, UUID activityId, String part, String filename, String type, byte[] bytes, String question) throws Exception {
        // Câu hỏi là biến của mẫu URL: MockMvc tự mã hoá (dấu cách thành %20, ? thành %3F). Ghép sẵn chuỗi đã mã hoá thì bị mã hoá hai lần.
        return mvc.perform(multipart(buddyUrl(course, activityId) + path + "?requestId={id}&question={q}", UUID.randomUUID(), question).file(new MockMultipartFile(part, filename, type, bytes))
                .header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies()));
    }

    private AiGateway.BuddyInput sentToTheAi() {
        ArgumentCaptor<AiGateway.BuddyInput> captor = ArgumentCaptor.forClass(AiGateway.BuddyInput.class);
        verify(gateway).buddy(any(), captor.capture());
        return captor.getValue();
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : new LinkedHashMap<>(entries).entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** Ảnh nhiễu nén không nhỏ đi được: vài KB, để thử trần cỡ file (ảnh đồng màu nén còn dưới 100 byte). */
    private static byte[] noisyPng() throws IOException {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        java.util.Random random = new java.util.Random(7);
        for (int x = 0; x < 64; x++) {
            for (int y = 0; y < 64; y++) {
                image.setRGB(x, y, random.nextInt(0x1000000));
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    private static byte[] png(int width, int height) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }

    private String body(UUID requestId, String question) throws Exception {
        return json.writeValueAsString(Map.of("requestId", requestId.toString(), "question", question));
    }

    private ResultActions ask(StudentFixtures.Browser by, UUID requestId, String question) throws Exception {
        return mvc.perform(post(buddyUrl(course, project)).header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content(body(requestId, question)));
    }

    private ResultActions aiStatus() throws Exception {
        return mvc.perform(get("/api/student/ai/status?courseId=" + course).header("X-Forwarded-Host", host()).cookie(anna.cookies()));
    }

    private int balance() {
        return wallets.balance(anna.studentId());
    }

    private void resetSettings() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("ai.enabled", "true");
        defaults.put("ai.buddy_enabled", "true");
        defaults.put("ai.buddy_image_enabled", "false");
        defaults.put("ai.cooldown_seconds", "0");
        defaults.put("ai.daily_cap", "50");
        defaults.put("ai.cost_buddy", "2");
        defaults.put("ai.buddy_included_daily_cap", "30");
        defaults.put("ai.ip_max_per_minute", "120");
        defaults.put("ai.buddy_uploads_per_hour", "20");
        defaults.put("ai.buddy_upload_max_bytes", "10485760");
        defaults.put("ai.buddy_image_max_bytes", "2097152");
        defaults.put("ai.buddy_image_uses", "3");
        defaults.forEach((key, value) -> jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key));
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private UUID lesson(UUID module, String title, String kind) throws Exception {
        JsonNode tree = body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        JsonNode lessons = tree.at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private UUID activity(UUID lessonId, String type, String contentJson) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài dự án");
        request.put("content", json.readTree(contentJson));
        staff(post(base("/lessons/" + lessonId + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
