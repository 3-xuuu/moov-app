package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.QueryCounter;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Luyện nói và Luyện viết (C6): danh sách bài có loại bài tập đó trong bản xuất bản của các khoá còn hạn của em. Tách theo trung tâm (A/B), chỉ khoá còn hạn, viết chỉ ở đề thi, và số câu SQL không
 * tăng theo số khoá.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PracticeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PROMPT = "[{\"type\":\"TEXT\",\"markdown\":\"Đề\"}]";
    private static final String MCQ = "{\"prompt\":" + PROMPT + ",\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    private static final String SPEAKING = "{\"prompt\":" + PROMPT + ",\"sentences\":[{\"id\":\"s1\",\"text\":\"Hello\"},{\"id\":\"s2\",\"text\":\"Good morning\"}]}";
    private static final String WRITING = "{\"prompt\":" + PROMPT + ",\"maxWords\":40}";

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
    UUID courseA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        // Khoá A: bài thường có Nói, bài thường chỉ MCQ, đề thi có Viết và MCQ.
        courseA = course("a", ownerA, "Starters", true);
        enroll(centerA, courseA, "now() + interval '30 days'");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void speakingListsLessonsWithSpeakingActivitiesAndProgressCountsTheOnesDone() throws Exception {
        practice("SPEAKING", "a").andExpect(status().isOk()).andExpect(jsonPath("$.type").value("SPEAKING")).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].courseId").value(courseA.toString())).andExpect(jsonPath("$.items[0].courseTitle").value("Starters"))
                .andExpect(jsonPath("$.items[0].lessonTitle").value("Bài nói")).andExpect(jsonPath("$.items[0].lessonKind").value("STANDARD"))
                .andExpect(jsonPath("$.items[0].activities").value(1)).andExpect(jsonPath("$.items[0].activitiesDone").value(0));
        // Bài chỉ có MCQ và đề thi không có Nói thì vắng.
        UUID speaking = jdbc.queryForObject("SELECT id FROM activities WHERE course_id = ? AND type = 'SPEAKING'", UUID.class, courseA);
        jdbc.update("INSERT INTO activity_progress (student_id, center_id, course_id, lesson_id, activity_id, first_fraction, first_points, best_fraction) "
                + "SELECT ?, ?, a.course_id, a.lesson_id, a.id, 1, 1, 1 FROM activities a WHERE a.id = ?", anna.studentId(), centerA, speaking);
        practice("SPEAKING", "a").andExpect(jsonPath("$.items[0].activitiesDone").value(1));
    }

    @Test
    void writingListsTheLessonsThatHaveAWritingActivity() throws Exception {
        practice("WRITING", "a").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].lessonTitle").value("Đề thi")).andExpect(jsonPath("$.items[0].lessonKind").value("EXAM"))
                .andExpect(jsonPath("$.items[0].timeLimitMinutes").exists()).andExpect(jsonPath("$.items[0].activities").value(1));
    }

    @Test
    void anExpiredCourseAndAnotherCentersCoursesNeverShow() throws Exception {
        UUID courseB = course("b", ownerB, "Flyers", true);
        enroll(centerB, courseB, "now() + interval '30 days'");
        // Em có khoá ở B nhưng đang hỏi ở A: chỉ thấy khoá của A. Ở B chỉ thấy khoá của B.
        practice("SPEAKING", "a").andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].courseId").value(courseA.toString()));
        practice("SPEAKING", "b").andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].courseId").value(courseB.toString()));

        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour' WHERE course_id = ?", courseA);
        practice("SPEAKING", "a").andExpect(jsonPath("$.items.length()").value(0));
        practice("WRITING", "a").andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void aStudentWithoutAnEnrollmentSeesNothingAndOnlyKnownTypesAreAccepted() throws Exception {
        StudentFixtures.Browser bob = new StudentFixtures(mvc, jdbc, outbox).login("student2@example.com", null);
        mvc.perform(get("/api/student/practice").param("type", "SPEAKING").header("X-Forwarded-Host", host("a")).cookie(bob.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        practice("LISTENING", "a").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/student/practice").param("type", "SPEAKING").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        practice("SPEAKING", "zzz").andExpect(status().isNotFound());
    }

    @Test
    void theNumberOfStatementsDoesNotGrowWithTheNumberOfCourses() throws Exception {
        int few = QueryCounter.count(() -> practice("SPEAKING", "a").andExpect(status().isOk()));
        for (int i = 0; i < 4; i++) {
            UUID extra = course("a", ownerA, "Extra " + i, true);
            enroll(centerA, extra, "now() + interval '30 days'");
        }
        practice("SPEAKING", "a").andExpect(jsonPath("$.items.length()").value(5));
        // Không tăng (có thể ít hơn: dàn bài đã vào cache lần gọi đầu).
        assertThat(QueryCounter.count(() -> practice("SPEAKING", "a").andExpect(status().isOk()))).isLessThanOrEqualTo(few);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions practice(String type, String suffix) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/student/practice").param("type", type).header("X-Forwarded-Host", host(suffix)).cookie(anna.cookies());
        return mvc.perform(request);
    }

    private void enroll(UUID center, UUID course, String endExpression) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', " + endExpression + ")",
                anna.studentId(), center, course);
    }

    /** Khoá có bài nói, bài chỉ MCQ và một đề thi có phần Viết; xuất bản. */
    private UUID course(String suffix, Cookie by, String title, boolean withSpeaking) throws Exception {
        UUID course = UUID.fromString(body(send(post("/api/admin/courses"), suffix, by, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(send(post("/api/admin/courses/" + course + "/modules"), suffix, by, Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID speakingLesson = lesson(suffix, by, course, module, "Bài nói", "STANDARD", 0);
        activity(suffix, by, course, speakingLesson, "SPEAKING", SPEAKING, null);
        UUID plain = lesson(suffix, by, course, module, "Bài thường", "STANDARD", 1);
        activity(suffix, by, course, plain, "MCQ", MCQ, null);
        UUID exam = lesson(suffix, by, course, module, "Đề thi", "EXAM", 2);
        activity(suffix, by, course, exam, "MCQ", MCQ, "Reading");
        activity(suffix, by, course, exam, "WRITING", WRITING, "Writing");
        send(post("/api/admin/courses/" + course + "/publish"), suffix, by, Map.of()).andExpect(status().isOk());
        return course;
    }

    private UUID lesson(String suffix, Cookie by, UUID course, UUID module, String title, String kind, int index) throws Exception {
        JsonNode tree = body(send(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), suffix, by, Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        return UUID.fromString(tree.at("/modules/0/lessons/" + index + "/id").asText());
    }

    private void activity(String suffix, Cookie by, UUID course, UUID lesson, String type, String content, String section) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("type", type);
        body.put("title", type);
        body.put("content", json.readTree(content));
        if (section != null) {
            body.put("section", section);
        }
        send(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), suffix, by, body).andExpect(status().isCreated());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
