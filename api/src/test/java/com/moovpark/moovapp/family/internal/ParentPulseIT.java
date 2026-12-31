package com.moovpark.moovapp.family.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.CourseTranslations;
import com.moovpark.moovapp.ai.ParentPulseAi;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Parent Pulse (Nhóm 11, K7a): email RIÊNG của phụ huynh (nhập ở chế độ phụ huynh, che khi đọc lại), thư theo sự kiện (xong chặng, thi thử) gộp thành MỘT thư, tối đa một thư mỗi ngày,
 * không gửi bù sự kiện trước lúc đồng ý, rút đồng ý thì dừng.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ParentPulseIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]}";
    private static final String APP = "{\"prompt\":[" + TEXT + "],\"design\":" + DESIGN + ",\"blocks\":[],\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[],\"minBlocks\":0},"
            + "\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"x\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\"}]}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    @Autowired ParentPulseJob job;
    @MockitoSpyBean ParentPulseAi parentPulseAi;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie ownerA;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID lessonId;
    UUID lessonQuestion;
    UUID mockLesson;
    UUID mockQ;
    UUID appLesson;
    UUID appActivity;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key IN ('exam.starts_per_hour', 'parent.contact_changes_per_hour')");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Sân khấu Khối")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lessonId = lessonIn(module, "Bài 1", "STANDARD");
        lessonQuestion = activity(lessonId, "MCQ", MCQ);
        appLesson = lessonIn(module, "Làm app", "STANDARD");
        appActivity = activity(appLesson, "APP_BUILDER", APP);
        mockLesson = lessonIn(module, "Thi thử 1", "EXAM");
        mockQ = activity(mockLesson, "MCQ", MCQ);
        examConfig(mockLesson, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"MOCK\"}");
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        enroll(anna, centerA);
        jdbc.update("DELETE FROM email_outbox");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'parent.pulse_ai_enabled'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'parent.contact_changes_per_hour'");
    }

    @Test
    void aiSummaryRunsForEveryCenterWhileTheFlagAndTheAiSwitchAreOn() throws Exception {
        putContact("parent@example.com", "vi").andExpect(status().isOk());
        submitLesson();

        // Công tắc tổng AI tắt: thư giữ mẫu cũ, không gọi AI (dù cờ Parent Pulse AI bật mặc định).
        assertThat(job.runOnce(Instant.now())).isEqualTo(1);
        JsonNode off = json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class));
        assertThat(off.has("aiSummary")).isFalse();
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE parent_pulse_state SET last_sent_at = last_sent_at - interval '25 hours'");

        // Cờ Parent Pulse AI tắt (công tắc tổng bật): vẫn không gọi AI.
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'parent.pulse_ai_enabled'");
        takeMock(true);
        assertThat(job.runOnce(Instant.now())).isEqualTo(1);
        JsonNode flagOff = json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class));
        assertThat(flagOff.has("aiSummary")).isFalse();
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE parent_pulse_state SET last_sent_at = last_sent_at - interval '25 hours'");

        // Cả hai bật: trung tâm nào cũng có tóm tắt AI; nội dung AI không gửi email/tên học sinh.
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'parent.pulse_ai_enabled'");
        takeMock(false);
        assertThat(job.runOnce(Instant.now())).isEqualTo(1);
        JsonNode on = json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class));
        assertThat(on.get("aiSummary").asText()).isNotBlank();
        assertThat(on.get("aiStrength1").asText()).isNotBlank();
        assertThat(on.get("aiNext1").asText()).isNotBlank();
        String all = on.toString();
        assertThat(all).doesNotContain("student1@example.com").doesNotContain("parent@example.com");
    }

    @Test
    void theParentEmailIsMaskedNeedsParentModeAndWithdrawingConsentRemovesIt() throws Exception {
        mvc.perform(get("/api/student/parent/contact").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        getContact().andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false));
        putContact("not-an-email", "vi").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PARENT_EMAIL_INVALID"));
        putContact("a b@example.com", "vi").andExpect(status().isBadRequest());
        putContact("parent@example.com", "de").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PARENT_LOCALE_INVALID"));
        putContact("Parent@Example.com", "vi").andExpect(status().isOk()).andExpect(jsonPath("$.maskedEmail").value("p***@example.com"))
                .andExpect(jsonPath("$.configured").value(true));
        getContact().andExpect(jsonPath("$.locale").value("vi")).andExpect(jsonPath("$.email").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'parent.contact_set' AND payload::text LIKE '%example%'", Long.class)).isZero();
        mvc.perform(delete("/api/student/parent/contact").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isNoContent());
        getContact().andExpect(jsonPath("$.configured").value(false));
    }

    @Test
    void eventsAreGroupedIntoOneEmailInTheParentsLanguageWithAtMostOnePerDay() throws Exception {
        assertThat(job.runOnce(Instant.now())).isZero(); // chưa có email phụ huynh
        putContact("parent@example.com", "vi").andExpect(status().isOk());
        // Làm xong bài học (chặng xong) trước khi job chạy lần đầu: tính vì xảy ra SAU lúc đồng ý.
        submitLesson();
        takeMock(true);
        assertThat(job.runOnce(Instant.now())).isEqualTo(1);
        List<Map<String, Object>> mails = jdbc.queryForList("SELECT to_email, template, locale, payload::text AS payload FROM email_outbox");
        assertThat(mails).hasSize(1);
        assertThat(mails.get(0)).containsEntry("to_email", "parent@example.com").containsEntry("template", "parent-pulse").containsEntry("locale", "vi");
        JsonNode payload = json.readTree((String) mails.get(0).get("payload"));
        assertThat(payload.get("ev1").asText()).contains("Chặng 1");
        assertThat(payload.get("ev2").asText()).contains("Thi thử").contains("100%");
        assertThat(payload.has("ev3")).isFalse();
        assertThat(payload.get("tip").asText()).isNotBlank();
        // Link chạy thử sản phẩm của con: mã hoá trong hàng đợi, giải mã ra link ở host của trung tâm, mở được không cần đăng nhập.
        assertThat(payload.get("play1Url").asText()).startsWith("enc:");
        String playUrl = outbox.revealValue("play1Url", payload.get("play1Url").asText());
        assertThat(playUrl).contains("center-a.app.moovpark.com/play/");
        assertThat(payload.get("play1Title").asText()).isEqualTo("Bài tập");
        String token = playUrl.substring(playUrl.lastIndexOf('/') + 1);
        mvc.perform(get("/api/public/project-shares/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("APP"));
        assertThat(payload.get("appUrl").asText()).contains("center-a.app.moovpark.com");

        // Đã gửi: chạy lại không gửi lại; sự kiện mới trong cùng ngày bị hoãn rồi gửi ở lượt sau 24 giờ.
        assertThat(job.runOnce(Instant.now())).isZero();
        takeMock(false);
        assertThat(job.runOnce(Instant.now())).isZero();
        jdbc.update("DELETE FROM email_outbox");
        // Một ngày trôi qua: lùi mốc gửi cuối thay vì tua đồng hồ (tua đồng hồ làm mốc quét nhảy tới tương lai và bỏ lỡ sự kiện thật).
        jdbc.update("UPDATE parent_pulse_state SET last_sent_at = last_sent_at - interval '25 hours'");
        assertThat(job.runOnce(Instant.now())).isEqualTo(1);
        JsonNode second = json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class));
        assertThat(second.get("ev1").asText()).contains("Thi thử").contains("0%");
        assertThat(second.has("ev2")).isFalse();
        assertThat(job.runOnce(Instant.now())).isZero(); // vừa gửi: chưa tới hạn một thư mỗi ngày

        // Đổi sang tiếng Anh và đổi email: mốc đồng ý mới, không gửi bù; sự kiện sau đó đi theo ngôn ngữ mới.
        jdbc.update("DELETE FROM email_outbox");
        putContact("other@example.com", "en").andExpect(status().isOk());
        assertThat(job.runOnce(Instant.now())).isZero(); // mốc quét về lúc đồng ý mới: các sự kiện cũ không gửi bù
        takeMock(true);
        jdbc.update("UPDATE parent_pulse_state SET last_sent_at = last_sent_at - interval '25 hours'");
        assertThat(job.runOnce(Instant.now())).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT to_email, locale FROM email_outbox")).containsEntry("to_email", "other@example.com").containsEntry("locale", "en");
    }

    @Test
    void theAiSummaryNamesTheCourseInTheEmailsLanguage() throws Exception {
        CourseTranslations.publish(jdbc, course, Map.of("en", "Block stage", "fr", "Scène à blocs"));
        // Con dùng app tiếng Pháp, phụ huynh đọc thư tiếng Anh: thư theo tiếng của phụ huynh.
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", anna.studentId());
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        putContact("parent@example.com", "en").andExpect(status().isOk());
        takeMock(true);

        assertThat(job.runOnce(Instant.now())).isEqualTo(1);

        ArgumentCaptor<ParentPulseAi.Request> sent = ArgumentCaptor.forClass(ParentPulseAi.Request.class);
        verify(parentPulseAi).summarize(any(), sent.capture());
        assertThat(sent.getValue().courseTitle()).isEqualTo("Block stage");
    }

    @Test
    void withdrawingConsentStopsTheEmailsAndEventsBeforeConsentAreNeverSentLater() throws Exception {
        submitLesson();
        takeMock(true);
        putContact("parent@example.com", "vi").andExpect(status().isOk());
        assertThat(job.runOnce(Instant.now())).isZero(); // mọi sự kiện đều có TRƯỚC lúc đồng ý
        takeMock(true);
        mvc.perform(delete("/api/student/parent/contact").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isNoContent());
        jdbc.update("UPDATE parent_pulse_state SET last_sent_at = last_sent_at - interval '25 hours'");
        assertThat(job.runOnce(Instant.now())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isZero();
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private void submitLesson() throws Exception {
        // Em lưu rồi nộp dự án app của chặng: bài học xong, và có sản phẩm để gửi link chạy thử.
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + appActivity + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"design\":" + DESIGN + ",\"blocks\":[]}")).andExpect(status().isOk());
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + appActivity + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"design\":" + DESIGN + ",\"blocks\":[]}}")).andExpect(status().isOk());
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + lessonQuestion + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"a\"]}}")).andExpect(status().isOk());
    }

    private void takeMock(boolean right) throws Exception {
        JsonNode state = body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + mockLesson + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies())).andExpect(status().isOk()));
        UUID attempt = UUID.fromString(state.get("attemptId").asText());
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + mockQ).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"optionIds\":[\"" + (right ? "a" : "b") + "\"]}}")).andExpect(status().isNoContent());
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
    }

    private ResultActions getContact() throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/api/student/parent/contact").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).cookie(unlocked(anna)));
    }

    private ResultActions putContact(String email, String locale) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.put("/api/student/parent/contact").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).cookie(unlocked(anna))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email, "locale", locale))));
    }

    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }

    private void examConfig(UUID lessonId, String body) throws Exception {
        mvc.perform(MockMvcRequestBuilders.put(base("/lessons/" + lessonId + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    private UUID lessonIn(UUID module, String title, String kind) throws Exception {
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", kind)).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
    }

    private UUID activity(UUID lessonId, String type, String contentJson) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        request.put("points", 1);
        staff(post(base("/lessons/" + lessonId + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses" + (path.isEmpty() ? "" : "/" + course + path);
    }

    private Cookie owner(StaffFixtures fixtures, UUID center, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(center, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private void enroll(StudentFixtures.Browser student, UUID center) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
