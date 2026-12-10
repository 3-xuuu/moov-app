package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Xưởng App (B28): dự án mẫu, tự lưu có kiểm version (409), kiểm chặt JSON, dữ liệu tách theo học sinh và trung tâm, mã chạy thử MV-XXXX (hết hạn, của đúng em, giới hạn),
 * luồng SSE gửi bản mới khi em lưu, giáo viên xem chỉ đọc, và nộp bài chấm rubric.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WorkshopIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}},{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":null,\"props\":{\"Text\":\"0\"}}]}";
    private static final String CLICK = "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"đã bấm\"}}]}]";
    private static final String CONTENT = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app có nút.\"}],\"design\":" + DESIGN + ",\"blocks\":[],"
            + "\"rubric\":{\"requiredComponents\":[\"Button\",\"Label\"],\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":2},\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"EXPL-APP-secret\"}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    StudentFixtures.Browser dan;
    UUID course;
    UUID app;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID a = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, a, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID b = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);
        dan = students.login("student3@example.com", null);

        course = UUID.fromString(body(staff("a", ownerA, post("/api/admin/courses"), Map.of("title", "App")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff("a", ownerA, post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "App đầu tay", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "APP_BUILDER");
        request.put("title", "App có nút");
        request.put("content", json.readTree(CONTENT));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        app = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        for (StudentFixtures.Browser student : new StudentFixtures.Browser[]{anna, bea}) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, course);
        }
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theProjectStartsFromTheTemplateAndAutosaveChecksTheVersion() throws Exception {
        project(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.design.components[0].id").value("Button1"));
        save(anna, "a", 0, DESIGN, CLICK).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        project(anna, "a").andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.blocks[0].component").value("Button1"));
        save(anna, "a", 1, DESIGN, "[]").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        // Hai máy cùng sửa từ version 2: máy thứ hai (còn giữ version 2 cũ) bị 409 và không ghi đè.
        save(anna, "a", 2, DESIGN, CLICK).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        save(anna, "a", 2, DESIGN, "[]").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_VERSION_CONFLICT"));
        // Lưu lần đầu hai lần (version 0 khi đã có): cũng 409.
        save(anna, "a", 0, DESIGN, "[]").andExpect(status().isConflict());
        project(anna, "a").andExpect(jsonPath("$.version").value(3)).andExpect(jsonPath("$.blocks[0].component").value("Button1"));
    }

    @Test
    void theProjectIsCheckedStrictlyAndNothingInvalidIsStored() throws Exception {
        save(anna, "a", 0, DESIGN, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"http_get\",\"url\":\"https://x\"}]}]").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_INVALID"));
        save(anna, "a", 0, "{\"components\":[{\"id\":\"I1\",\"type\":\"Image\",\"props\":{\"Picture\":\"" + UUID.randomUUID() + "\"}}]}", "[]").andExpect(status().isBadRequest());
        // Quá lớn (hơn 200 KB) bị chặn trước khi lưu.
        save(anna, "a", 0, DESIGN, "[{\"type\":\"declare\",\"name\":\"a\",\"value\":{\"type\":\"text\",\"value\":\"" + "x".repeat(250_000) + "\"}}]").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_projects", Long.class)).isZero();
        // Trường lạ bị bỏ khi lưu.
        save(anna, "a", 0, DESIGN, CLICK.replace("\"event\":\"Click\"", "\"event\":\"Click\",\"evil\":\"x\"")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT blocks::text FROM app_projects", String.class)).doesNotContain("evil");
    }

    @Test
    void aProjectWithSeveralScreensIsStoredAndReadBackAndAnOldOneGainsScreen1() throws Exception {
        String design = "{\"screens\":[\"Screen1\",\"Screen2\"],\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"screen\":\"Screen1\",\"parent\":null,\"props\":{}},"
                + "{\"id\":\"Label2\",\"type\":\"Label\",\"screen\":\"Screen2\",\"parent\":null,\"props\":{}}]}";
        String blocks = "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"open_screen\",\"screen\":\"Screen2\"}]},"
                + "{\"type\":\"event\",\"component\":\"Screen2\",\"event\":\"Initialize\",\"body\":[{\"type\":\"close_screen\"}]}]";
        save(anna, "a", 0, design, blocks).andExpect(status().isOk());
        project(anna, "a").andExpect(jsonPath("$.design.screens[1]").value("Screen2")).andExpect(jsonPath("$.design.components[1].screen").value("Screen2"))
                .andExpect(jsonPath("$.blocks[0].body[0].type").value("open_screen")).andExpect(jsonPath("$.blocks[1].body[0].type").value("close_screen"));
        // Mở màn không có thì lỗi 400 và dự án đang lưu không đổi.
        save(anna, "a", 1, design, blocks.replace("\"screen\":\"Screen2\"}]}", "\"screen\":\"Screen5\"}]}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROJECT_INVALID"));
        project(anna, "a").andExpect(jsonPath("$.version").value(1));
        // Dự án cũ (không có screens, không có screen trên thành phần) vẫn lưu được và được chuẩn hoá thành một màn Screen1.
        save(anna, "a", 1, DESIGN, "[]").andExpect(status().isOk());
        project(anna, "a").andExpect(jsonPath("$.design.screens.length()").value(1)).andExpect(jsonPath("$.design.screens[0]").value("Screen1")).andExpect(jsonPath("$.design.components[0].screen").value("Screen1"));
    }

    @Test
    void projectsAreSeparatedByStudentAndCenterAndNeedAnEnrolment() throws Exception {
        save(anna, "a", 0, DESIGN, CLICK).andExpect(status().isOk());
        project(bea, "a").andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.blocks").isEmpty());
        project(dan, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        save(dan, "a", 0, DESIGN, "[]").andExpect(status().isNotFound());
        // Em đăng nhập ở trung tâm khác (host b) không thấy khoá của trung tâm a.
        project(anna, "b").andExpect(status().isNotFound());
        // Hết hạn học thì không sửa tiếp được.
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE student_id = ?", anna.studentId());
        save(anna, "a", 1, DESIGN, "[]").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
    }

    @Test
    void sensorsAreOffUntilTheParentTurnsThemOn() throws Exception {
        // K9a: mặc định TẮT; chỉ là công tắc đồng ý (dữ liệu cảm biến chạy ở máy em); mỗi em một công tắc.
        sensors(anna).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        jdbc.update("INSERT INTO student_parent_settings (student_id, sensors_enabled) VALUES (?, true)", anna.studentId());
        sensors(anna).andExpect(jsonPath("$.enabled").value(true));
        sensors(bea).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get("/api/student/workshop/sensors").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    private ResultActions sensors(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/workshop/sensors").header("X-Forwarded-Host", host("a")).cookie(by.cookies()));
    }

    @Test
    void aPreviewCodeOpensOnlyThatStudentsProjectAndExpires() throws Exception {
        String code = createCode(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.matchesPattern("MV-[2-9A-HJKMNP-Z]{4}"))).andReturn().getResponse().getContentAsString();
        String value = json.readTree(code).get("code").asText();
        // Em khác, mã sai, mã hết hạn: đều 404 như nhau.
        events(bea, "a", value).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PREVIEW_CODE_INVALID"));
        events(anna, "a", "MV-ZZZZ").andExpect(status().isNotFound());
        events(anna, "b", value).andExpect(status().isNotFound());
        jdbc.update("UPDATE app_preview_codes SET expires_at = now() - interval '1 minute'");
        events(anna, "a", value).andExpect(status().isNotFound());
        // Giới hạn 5 mã còn sống.
        jdbc.update("DELETE FROM app_preview_codes");
        for (int i = 0; i < 5; i++) {
            createCode(anna, "a").andExpect(status().isOk());
        }
        createCode(anna, "a").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("PREVIEW_CODE_LIMIT"));
        createCode(bea, "a").andExpect(status().isOk());
        createCode(dan, "a").andExpect(status().isNotFound());
    }

    @Test
    void theSecondDeviceReceivesTheProjectAndEveryNewSave() throws Exception {
        save(anna, "a", 0, DESIGN, CLICK).andExpect(status().isOk());
        String value = json.readTree(createCode(anna, "a").andReturn().getResponse().getContentAsString()).get("code").asText();
        MvcResult stream = mvc.perform(get("/api/student/app-preview/" + value + "/events").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(stream.getResponse().getHeader("Cache-Control")).isEqualTo("no-store, no-transform");
        assertThat(awaitContent(stream, "\"version\":1")).contains("event:state").contains("\"component\":\"Button1\"").contains("\"assets\":[]");
        save(anna, "a", 1, DESIGN, "[]").andExpect(status().isOk());
        assertThat(awaitContent(stream, "\"version\":2")).contains("\"blocks\":[]");
    }

    @Test
    void teachersSeeProjectsReadOnlyAndOnlyOfTheirOwnCenter() throws Exception {
        save(anna, "a", 0, DESIGN, CLICK).andExpect(status().isOk());
        mvc.perform(get("/api/admin/app-projects/" + app).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].studentId").value(anna.studentId().toString()));
        mvc.perform(get("/api/admin/app-projects/" + app + "/students/" + anna.studentId()).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.blocks[0].event").value("Click"));
        mvc.perform(get("/api/admin/app-projects/" + app + "/students/" + bea.studentId()).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isNotFound());
        // Trung tâm B không đọc được dự án của trung tâm A.
        mvc.perform(get("/api/admin/app-projects/" + app).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/admin/app-projects/" + app + "/students/" + anna.studentId()).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/app-projects/" + app).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void submittingScoresTheRubricAndTheTemplateNeverLeaksTheExplanation() throws Exception {
        String delivered = mvc.perform(get("/api/student/courses/" + course + "/lessons/" + jdbc.queryForObject("SELECT lesson_id FROM activities WHERE id = ?", UUID.class, app)).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activities[0].type").value("APP_BUILDER")).andExpect(jsonPath("$.activities[0].content.rubric.minBlocks").value(2))
                .andExpect(jsonPath("$.activities[0].content.design.components[0].id").value("Button1")).andReturn().getResponse().getContentAsString();
        assertThat(delivered).doesNotContain("EXPL-APP").doesNotContain("explanation");
        String answer = "{\"design\":" + DESIGN + ",\"blocks\":" + CLICK + "}";
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + app + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + answer + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(1.0)).andExpect(jsonPath("$.feedback.checks.length()").value(4)).andExpect(jsonPath("$.feedback.explanation").value("EXPL-APP-secret"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE student_id = ? AND center_id = ? AND badge = 'CODE_APP'", Long.class, anna.studentId(), centerA)).isEqualTo(1);
        String partial = "{\"design\":" + DESIGN + ",\"blocks\":[]}";
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + app + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + partial + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(0.5));
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + app + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"design\":{\"components\":[{\"id\":\"X\",\"type\":\"WebViewer\"}]},\"blocks\":[]}}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private ResultActions project(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(get("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions save(StudentFixtures.Browser by, String suffix, int version, String design, String blocks) throws Exception {
        return mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + ",\"design\":" + design + ",\"blocks\":" + blocks + "}"));
    }

    private ResultActions createCode(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + app + "/preview-codes").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions events(StudentFixtures.Browser by, String suffix, String code) throws Exception {
        return mvc.perform(get("/api/student/app-preview/" + code + "/events").header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()).accept(MediaType.TEXT_EVENT_STREAM));
    }

    /** Nội dung luồng SSE tới khi có {@code marker} (tối đa 30 giây: máy CI chậm khi chạy cả bộ test, 5 giây từng làm test đỏ ngẫu nhiên; lúc đạt thì trả ngay). */
    private static String awaitContent(MvcResult stream, String marker) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        String content = "";
        while (System.currentTimeMillis() < deadline) {
            content = stream.getResponse().getContentAsString();
            if (content.contains(marker)) {
                return content;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Không thấy " + marker + " trong luồng: " + content);
    }

    private ResultActions staff(String suffix, Cookie owner, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
