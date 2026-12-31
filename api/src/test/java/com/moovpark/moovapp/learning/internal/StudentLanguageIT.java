package com.moovpark.moovapp.learning.internal;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Học sinh chọn ngôn ngữ học của khoá nhiều ngôn ngữ (V84): mặc định theo ngôn ngữ app của em, em đổi được bất cứ lúc nào, chữ phát và chấm theo ngôn ngữ đã chọn, tiến độ giữ nguyên,
 * lần thi chốt ngôn ngữ lúc bắt đầu, và em không đổi được ngôn ngữ khoá không có hay khoá không phải của mình.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StudentLanguageIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String MCQ_EN = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Which is a cat?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Dog\",\"correct\":false}],\"multiple\":false}";
    private static final String MCQ_VI = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Con nào là mèo?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Mèo\",\"correct\":true},{\"id\":\"b\",\"text\":\"Chó\",\"correct\":false}],\"multiple\":false}";
    private static final String FILL_EN = "{\"text\":\"The {{1}} sat.\",\"blanks\":[{\"answers\":[\"cat\"],\"caseSensitive\":false}]}";
    private static final String FILL_VI = "{\"text\":\"Con {{1}} ngồi.\",\"blanks\":[{\"answers\":[\"mèo\"],\"caseSensitive\":false}]}";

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
    Cookie ownerA;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser ben;
    UUID course;
    UUID single;
    UUID lesson;
    UUID exam;
    UUID mcq;
    UUID fill;
    UUID examFill;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("anna@example.com", null);
        ben = students.login("ben@example.com", null);

        course = createCourse("English A1");
        String base = "/api/admin/courses/" + course;
        UUID module = UUID.fromString(body(staff(post(base + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = lesson(base, module, "Animals", "STANDARD");
        exam = lesson(base, module, "Mock", "EXAM");
        mcq = activity(base, lesson, "MCQ", MCQ_EN);
        fill = activity(base, lesson, "FILL_BLANK", FILL_EN);
        examFill = activity(base, exam, "FILL_BLANK", FILL_EN);
        staff(post(base + "/languages"), Map.of("language", "vi")).andExpect(status().isCreated());
        translate(base, mcq, "Câu hỏi", MCQ_VI);
        translate(base, fill, "Con mèo", FILL_VI);
        translate(base, examFill, "Con mèo thi", FILL_VI);
        staff(post(base + "/publish"), Map.of()).andExpect(status().isOk());
        // Khoá một ngôn ngữ: không có lựa chọn.
        single = createCourse("Math");
        UUID m2 = UUID.fromString(body(staff(post("/api/admin/courses/" + single + "/modules"), Map.of("title", "Unit")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID l2 = lesson("/api/admin/courses/" + single, m2, "L", "STANDARD");
        activity("/api/admin/courses/" + single, l2, "MCQ", MCQ_EN);
        staff(post("/api/admin/courses/" + single + "/publish"), Map.of()).andExpect(status().isOk());
        enroll(anna, course);
        enroll(anna, single);
        enroll(ben, course);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theDefaultIsTheStudentsAppLanguageThenTheStudentsChoiceWinsAndProgressSurvivesTheSwitch() throws Exception {
        // Ngôn ngữ app mặc định (vi): khoá có vi nên chữ phát bằng vi, và danh sách báo chưa chọn.
        jdbc.update("UPDATE students SET locale = 'vi' WHERE id = ?", anna.studentId());
        JsonNode listed = body(mvc.perform(studentGet("/api/student/courses", anna)).andExpect(status().isOk()));
        JsonNode multi = summaryOf(listed, course);
        assertThat(multi.get("languages").toString()).isEqualTo("[\"en\",\"vi\"]");
        assertThat(multi.get("language").asText()).isEqualTo("vi");
        assertThat(multi.get("languageChosen").asBoolean()).isFalse();
        assertThat(multi.get("title").asText()).isEqualTo("English A1");
        mvc.perform(studentGet("/api/student/courses/" + course + "/lessons/" + lesson, anna)).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].title").value("Câu hỏi")).andExpect(jsonPath("$.activities[0].content.prompt[0].markdown").value("Con nào là mèo?"));
        // Khoá một ngôn ngữ không có lựa chọn và không bị ảnh hưởng.
        JsonNode one = summaryOf(listed, single);
        assertThat(one.get("languages").size()).isEqualTo(1);
        assertThat(one.get("language").asText()).isEqualTo("en");

        // App ở tiếng mới (B29, CHECK mở ở V181): chữ khoá lấy bản tiếng Anh, không phải tiếng Việt.
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", anna.studentId());
        mvc.perform(studentGet("/api/student/courses/" + course + "/lessons/" + lesson, anna)).andExpect(jsonPath("$.activities[0].title").value("Animals quiz"));

        // Em ở app tiếng Anh nhưng chọn tiếng Việt cho khoá, rồi nộp bài: tiến độ ghi theo id bài.
        jdbc.update("UPDATE students SET locale = 'en' WHERE id = ?", anna.studentId());
        mvc.perform(studentGet("/api/student/courses/" + course + "/lessons/" + lesson, anna)).andExpect(jsonPath("$.activities[0].title").value("Animals quiz"));
        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "vi")).andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("vi")).andExpect(jsonPath("$.languageChosen").value(true));
        mvc.perform(studentGet("/api/student/courses/" + course + "/lessons/" + lesson, anna)).andExpect(jsonPath("$.activities[0].title").value("Câu hỏi"));
        submit(anna, mcq, "{\"optionIds\":[\"a\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true)).andExpect(jsonPath("$.counted").value(true));
        // Điền từ chấm theo đáp án của ngôn ngữ đã chọn: "mèo" đúng ở vi.
        submit(anna, fill, "{\"answers\":[\"mèo\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));

        // Đổi lại tiếng Anh: tiến độ (đã làm) còn nguyên, bài hiện bằng en, chấm theo đáp án en ("cat" đúng, "mèo" sai).
        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "en")).andExpect(status().isOk());
        mvc.perform(studentGet("/api/student/courses/" + course, anna)).andExpect(status().isOk()).andExpect(jsonPath("$.language").value("en")).andExpect(jsonPath("$.activitiesDone").value(2))
                .andExpect(jsonPath("$.modules[0].lessons[0].activities[0].title").value("Animals quiz"));
        submit(anna, fill, "{\"answers\":[\"cat\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true)).andExpect(jsonPath("$.counted").value(false));
        submit(anna, fill, "{\"answers\":[\"mèo\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_progress WHERE student_id = ?", Long.class, anna.studentId())).as("tiến độ theo id bài, không nhân đôi theo ngôn ngữ").isEqualTo(2);
        // Ngôn ngữ chọn của em này không ảnh hưởng em khác.
        assertThat(jdbc.queryForObject("SELECT language FROM enrollments WHERE student_id = ? AND course_id = ?", String.class, ben.studentId(), course)).isNull();
    }

    @Test
    void aSubmitIsScoredInTheLanguageTheLessonWasDeliveredInEvenIfTheStudentSwitchedMeanwhile() throws Exception {
        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "vi")).andExpect(status().isOk());
        mvc.perform(studentGet("/api/student/courses/" + course + "/lessons/" + lesson, anna)).andExpect(status().isOk()).andExpect(jsonPath("$.language").value("vi"));
        // Em đổi sang English ở máy khác trong lúc đang làm bài tiếng Việt.
        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "en")).andExpect(status().isOk());
        mvc.perform(studentGet("/api/student/courses/" + course + "/lessons/" + lesson, anna)).andExpect(jsonPath("$.language").value("en"));
        // App gửi lại ngôn ngữ của bài đã phát: "mèo" đúng theo đáp án tiếng Việt; không gửi thì chấm theo ngôn ngữ hiện tại (en) nên sai.
        submitIn(anna, fill, "{\"answers\":[\"mèo\"]}", "vi").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true)).andExpect(jsonPath("$.counted").value(true));
        submit(anna, mcq, "{\"optionIds\":[\"a\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));
        // Ngôn ngữ khoá không có bị bỏ qua, không lỗi.
        submitIn(anna, mcq, "{\"optionIds\":[\"a\"]}", "vi").andExpect(status().isOk());
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + fill + "/attempts").header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"answers\":[\"mèo\"]},\"language\":\"de\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void aLanguageTheCourseLacksOrACourseThatIsNotTheStudentsIsRefused() throws Exception {
        studentPut("/api/student/courses/" + single + "/language", anna, Map.of("language", "vi")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LANGUAGE_NOT_AVAILABLE"));
        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "fr")).andExpect(status().isBadRequest());
        // Ben chưa kích hoạt "single": 404 như khoá không có.
        studentPut("/api/student/courses/" + single + "/language", ben, Map.of("language", "en")).andExpect(status().isNotFound());
        studentPut("/api/student/courses/" + UUID.randomUUID() + "/language", anna, Map.of("language", "en")).andExpect(status().isNotFound());
        // Khoá bỏ ngôn ngữ đã chọn: em quay về ngôn ngữ app nếu khoá có, không thì gốc.
        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "vi")).andExpect(status().isOk());
        staff(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/admin/courses/" + course + "/languages/vi"), null).andExpect(status().isOk());
        staff(post("/api/admin/courses/" + course + "/publish"), Map.of()).andExpect(status().isOk());
        mvc.perform(studentGet("/api/student/courses/" + course, anna)).andExpect(status().isOk()).andExpect(jsonPath("$.language").value("en")).andExpect(jsonPath("$.languageChosen").value(false));
    }

    @Test
    void anExamKeepsTheLanguageItStartedInEvenIfTheStudentSwitchesInTheMiddle() throws Exception {
        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "vi")).andExpect(status().isOk());
        JsonNode started = body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + exam + "/exam/start").header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isOk()));
        UUID attempt = UUID.fromString(started.get("attemptId").asText());
        assertThat(started.toString()).contains("Con {{1}} ngồi.");
        assertThat(jdbc.queryForObject("SELECT language FROM exam_attempts WHERE id = ?", String.class, attempt)).isEqualTo("vi");

        studentPut("/api/student/courses/" + course + "/language", anna, Map.of("language", "en")).andExpect(status().isOk());
        JsonNode again = body(mvc.perform(studentGet("/api/student/exams/" + attempt, anna)).andExpect(status().isOk()));
        assertThat(again.toString()).as("đề đang làm vẫn bằng ngôn ngữ lúc bắt đầu").contains("Con {{1}} ngồi.").doesNotContain("The {{1}} sat.");
        // Chấm theo đáp án của ngôn ngữ chốt (vi): "mèo" đúng dù em đã đổi sang en.
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + examFill).header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"answer\":{\"answers\":[\"mèo\"]}}")).andExpect(status().isNoContent());
        JsonNode result = body(mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk()));
        assertThat(result.at("/result/activities/0/fraction").asDouble()).isEqualTo(1.0);
    }

    /** Khoá mới có tên tiếng Pháp mà bài chưa dịch: em đọc bản tiếng Anh, như trước khi khoá có tiếng Pháp, không bị đẩy về chữ gốc tiếng Việt. Bài không có cả bản Anh mới là chữ gốc. */
    @Test
    void anUntranslatedActivityFallsBackToEnglishBeforeTheBaseLanguageAndIsScoredInEnglish() throws Exception {
        UUID vietnamese = createCourse("Học thử");
        jdbc.update("UPDATE courses SET teaching_language = 'vi' WHERE id = ?", vietnamese);
        String base = "/api/admin/courses/" + vietnamese;
        UUID module = UUID.fromString(body(staff(post(base + "/modules"), Map.of("title", "Chương")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID lessonId = lesson(base, module, "Bài", "STANDARD");
        UUID withEnglish = activity(base, lessonId, "FILL_BLANK", FILL_VI);
        activity(base, lessonId, "MCQ", MCQ_VI);
        for (String language : new String[]{"en", "fr"}) {
            staff(post(base + "/languages"), Map.of("language", language)).andExpect(status().isCreated());
        }
        staff(put(base + "/activities/" + withEnglish + "/texts/en"), Map.of("title", "The cat in English", "content", json.readTree(FILL_EN))).andExpect(status().isOk());
        staff(post(base + "/publish"), Map.of()).andExpect(status().isOk());
        enroll(ben, vietnamese);
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", ben.studentId());

        mvc.perform(studentGet("/api/student/courses/" + vietnamese + "/lessons/" + lessonId, ben)).andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("fr"))
                .andExpect(jsonPath("$.activities[0].title").value("The cat in English"))
                .andExpect(jsonPath("$.activities[1].content.prompt[0].markdown").value("Con nào là mèo?"));
        // Chấm theo đúng bản em thấy.
        mvc.perform(post("/api/student/courses/" + vietnamese + "/activities/" + withEnglish + "/attempts").header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(ben.cookies())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"answers\":[\"cat\"]},\"language\":\"fr\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static JsonNode summaryOf(JsonNode list, UUID courseId) {
        for (JsonNode item : list) {
            if (courseId.toString().equals(item.get("courseId").asText())) {
                return item;
            }
        }
        throw new AssertionError("Khoá " + courseId + " không có trong danh sách");
    }

    private ResultActions submitIn(StudentFixtures.Browser by, UUID activity, String answer, String language) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activity + "/attempts").header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + answer + ",\"language\":\"" + language + "\"}"));
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activity, String answer) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activity + "/attempts").header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + answer + "}"));
    }

    private UUID createCourse(String title) throws Exception {
        return UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", title, "subject", "LANGUAGE", "teachingLanguage", "en")).andExpect(status().isCreated())).get("id").asText());
    }

    private UUID lesson(String base, UUID module, String title, String kind) throws Exception {
        JsonNode tree = body(staff(post(base + "/modules/" + module + "/lessons"), Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        JsonNode lessons = tree.at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private UUID activity(String base, UUID lessonId, String type, String content) throws Exception {
        staff(post(base + "/lessons/" + lessonId + "/activities"), Map.of("type", type, "title", type.equals("MCQ") ? "Animals quiz" : "The cat", "content", json.readTree(content))).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private void translate(String base, UUID activityId, String title, String content) throws Exception {
        staff(put(base + "/activities/" + activityId + "/texts/vi"), Map.of("title", title, "content", json.readTree(content))).andExpect(status().isOk());
    }

    private void enroll(StudentFixtures.Browser student, UUID courseId) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, courseId);
    }

    private MockHttpServletRequestBuilder studentGet(String path, StudentFixtures.Browser by) {
        return get(path).header("X-Forwarded-Host", host()).cookie(by.cookies());
    }

    private ResultActions studentPut(String path, StudentFixtures.Browser by, Object body) throws Exception {
        return mvc.perform(put(path).header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static String host() {
        return "center-a.app.moovpark.com";
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
