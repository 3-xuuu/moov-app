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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
    void summaryOnlyIncludesAccessiblePracticeAndHidesAnUndersizedChallenge() throws Exception {
        mvc.perform(get("/api/student/practice/summary").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.SPEAKING").value(1))
                .andExpect(jsonPath("$.counts.WRITING").value(1))
                .andExpect(jsonPath("$.mistakes").value(0))
                .andExpect(jsonPath("$.daily").isEmpty());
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
        practice("LISTENING", "a").andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        practice("READING", "a").andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        practice("UNKNOWN", "a").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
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

    @Test
    void anOldLessonGetsItsSystemFromTheRubricAndMixedRubricsStayUnknown() throws Exception {
        UUID course = emptyCourse("Viết");
        UUID module = module(course);
        UUID ielts = lesson("a", ownerA, course, module, "IELTS cũ", "STANDARD", 0);
        activity("a", ownerA, course, ielts, "WRITING", guided("IELTS_GENERAL", "IELTS_TASK_1"), null);
        activity("a", ownerA, course, ielts, "WRITING", guided("IELTS_GENERAL", "IELTS_TASK_2"), null);
        UUID mixed = lesson("a", ownerA, course, module, "Trộn hệ", "STANDARD", 1);
        activity("a", ownerA, course, mixed, "WRITING", guided("CAMBRIDGE_A2_KEY", "EMAIL"), null);
        activity("a", ownerA, course, mixed, "WRITING", guided("CAMBRIDGE_B1_PRELIMINARY", "EMAIL"), null);
        UUID chosen = lesson("a", ownerA, course, module, "Đặt tay", "STANDARD", 2);
        activity("a", ownerA, course, chosen, "WRITING", guided("CAMBRIDGE_A2_KEY", "EMAIL"), null);
        mvc.perform(put("/api/admin/courses/" + course + "/lessons/" + chosen + "/practice-set").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"skill\":\"WRITING\",\"system\":\"PET\"}")).andExpect(status().isOk());
        publish(course);
        jdbc.update("DELETE FROM enrollments");
        enroll(centerA, course, "now() + interval '30 days'");

        String response = practice("WRITING", "a").andExpect(jsonPath("$.items[0].system").value("IELTS")).andExpect(jsonPath("$.items[0].variant").value("GENERAL"))
                .andExpect(jsonPath("$.items[0].writingTasks[0]").value("IELTS_TASK_1")).andExpect(jsonPath("$.items[0].writingTasks[1]").value("IELTS_TASK_2"))
                .andExpect(jsonPath("$.items[0].sections").value(1))
                .andExpect(jsonPath("$.items[1].system").isEmpty()).andExpect(jsonPath("$.items[1].writingTasks.length()").value(2))
                .andExpect(jsonPath("$.items[2].system").value("PET"))
                .andExpect(jsonPath("$.systems.length()").value(2)).andExpect(jsonPath("$.systems[0].system").value("PET")).andExpect(jsonPath("$.systems[0].count").value(1))
                .andExpect(jsonPath("$.systems[1].system").value("IELTS")).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("aiGuide", "rubric", "IELTS_GENERAL", "CAMBRIDGE_");
    }

    @Test
    void aPlainLessonGoesFromNewThroughDoingToDone() throws Exception {
        UUID course = emptyCourse("Viết");
        UUID lesson = lesson("a", ownerA, course, module(course), "Hai câu", "STANDARD", 0);
        activity("a", ownerA, course, lesson, "WRITING", WRITING, null);
        activity("a", ownerA, course, lesson, "WRITING", WRITING, null);
        publish(course);
        jdbc.update("DELETE FROM enrollments");
        enroll(centerA, course, "now() + interval '30 days'");
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("NEW")).andExpect(jsonPath("$.items[0].best").isEmpty()).andExpect(jsonPath("$.systems.length()").value(0));
        List<UUID> activities = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position", UUID.class, lesson);
        progress(activities.get(0));
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("DOING"));
        progress(activities.get(1));
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("DONE"));
    }

    @Test
    void aTalkLessonIsListedUnderSpeakingAndGoesFromNewToDone() throws Exception {
        UUID course = emptyCourse("Nói");
        UUID lesson = lesson("a", ownerA, course, module(course), "IELTS Speaking", "STANDARD", 0);
        String talk = "{\"rubric\":\"IELTS_ACADEMIC\",\"taskType\":\"IELTS_PART_1\",\"prompt\":" + PROMPT + ",\"prepSeconds\":0,\"talkSeconds\":30}";
        activity("a", ownerA, course, lesson, "TALK", talk, null);
        activity("a", ownerA, course, lesson, "TALK", talk, null);
        publish(course);
        jdbc.update("DELETE FROM enrollments");
        enroll(centerA, course, "now() + interval '30 days'");

        practice("SPEAKING", "a").andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].lessonTitle").value("IELTS Speaking"))
                .andExpect(jsonPath("$.items[0].system").value("IELTS")).andExpect(jsonPath("$.items[0].variant").isEmpty())
                .andExpect(jsonPath("$.items[0].activities").value(2)).andExpect(jsonPath("$.items[0].state").value("NEW"))
                .andExpect(jsonPath("$.systems[0].system").value("IELTS"));
        practice("WRITING", "a").andExpect(jsonPath("$.items.length()").value(0));

        List<UUID> tasks = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position", UUID.class, lesson);
        attempt(course, tasks.get(0), "{\"done\":true,\"seconds\":12}");
        practice("SPEAKING", "a").andExpect(jsonPath("$.items[0].state").value("DOING")).andExpect(jsonPath("$.items[0].activitiesDone").value(1));
        attempt(course, tasks.get(1), "{\"done\":true,\"seconds\":30}");
        practice("SPEAKING", "a").andExpect(jsonPath("$.items[0].state").value("DONE")).andExpect(jsonPath("$.items[0].activitiesDone").value(2));
    }

    /** Em cần số chữ đề đòi nhưng không được thấy gì khác của aiGuide. */
    @Test
    void theStudentGetsTheMinimumWordsOfAWritingTaskWithoutTheGuide() throws Exception {
        UUID course = emptyCourse("Viết");
        UUID lesson = lesson("a", ownerA, course, module(course), "Task 1", "STANDARD", 0);
        activity("a", ownerA, course, lesson, "WRITING",
                "{\"prompt\":" + PROMPT + ",\"aiGuide\":{\"rubric\":\"IELTS_ACADEMIC\",\"taskType\":\"IELTS_TASK_1\",\"visualFacts\":\"SECRET-FACTS\"}}", null);
        publish(course);
        jdbc.update("DELETE FROM enrollments");
        enroll(centerA, course, "now() + interval '30 days'");

        String delivered = mvc.perform(get("/api/student/courses/" + course + "/lessons/" + lesson).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activities[0].content.minWords").value(150)).andReturn().getResponse().getContentAsString();
        assertThat(delivered).doesNotContain("aiGuide", "SECRET-FACTS", "visualFacts", "IELTS_ACADEMIC", "IELTS_TASK_1");
    }

    @Test
    void anExamGoesThroughTheFourStatesAndKeepsItsBestBand() throws Exception {
        UUID course = emptyCourse("IELTS");
        UUID lesson = fromTemplate(course, module(course), "IELTS_WRITING_GENERAL", "Đề 1");
        publish(course);
        jdbc.update("DELETE FROM enrollments");
        enroll(centerA, course, "now() + interval '30 days'");
        List<UUID> tasks = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position", UUID.class, lesson);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("NEW")).andExpect(jsonPath("$.items[0].best").isEmpty())
                .andExpect(jsonPath("$.items[0].system").value("IELTS")).andExpect(jsonPath("$.items[0].variant").value("GENERAL")).andExpect(jsonPath("$.items[0].sections").value(1));

        UUID first = start(course, lesson);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("DOING"));
        submit(first, tasks);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("WAITING")).andExpect(jsonPath("$.items[0].best").isEmpty());
        grade(first, tasks.get(0), 6);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("WAITING"));
        grade(first, tasks.get(1), 7);
        // (6 + 2 × 7) : 3 = 6,67, làm tròn 6,5.
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("DONE")).andExpect(jsonPath("$.items[0].best.kind").value("BAND"))
                .andExpect(jsonPath("$.items[0].best.value").value(6.5)).andExpect(jsonPath("$.items[0].best.max").value(9.0));

        UUID second = start(course, lesson);
        submit(second, tasks);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("WAITING")).andExpect(jsonPath("$.items[0].best.value").value(6.5));
        grade(second, tasks.get(0), 5);
        grade(second, tasks.get(1), 5);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("DONE")).andExpect(jsonPath("$.items[0].best.value").value(6.5));

        start(course, lesson);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("DOING")).andExpect(jsonPath("$.items[0].best.value").value(6.5));
    }

    @Test
    void aToeicWritingExamShowsRawPointsOutOfTheRubricMaximum() throws Exception {
        UUID course = emptyCourse("TOEIC");
        UUID lesson = fromTemplate(course, module(course), "TOEIC_WRITING", "Đề 1");
        jdbc.update("UPDATE activities SET content = CAST(replace(content::text, 'PICTURE_SENTENCE', 'WRITTEN_REQUEST') AS jsonb) WHERE lesson_id = ?", lesson);
        jdbc.update("UPDATE activities SET content = content #- '{aiGuide,visualFacts}' WHERE lesson_id = ?", lesson);
        jdbc.update("UPDATE activities SET content = CAST(replace(content::text, '[Chưa soạn: viết đề ở đây]', 'Đề') AS jsonb) WHERE lesson_id = ?", lesson);
        publish(course);
        jdbc.update("DELETE FROM enrollments");
        enroll(centerA, course, "now() + interval '30 days'");
        List<UUID> tasks = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position", UUID.class, lesson);
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].sections").value(3)).andExpect(jsonPath("$.items[0].system").value("TOEIC"));
        UUID attempt = start(course, lesson);
        // Đề chia phần: chỉ lưu được câu của phần đang mở.
        submit(attempt, tasks.subList(0, 1));
        grade(attempt, tasks.get(0), 3);
        // Bảy câu bỏ trống tính 0. Câu 1 đến 5 đã đổi sang dạng email (tối đa 4): 7 x 4 + 5 = 33.
        practice("WRITING", "a").andExpect(jsonPath("$.items[0].state").value("DONE")).andExpect(jsonPath("$.items[0].best.kind").value("RAW"))
                .andExpect(jsonPath("$.items[0].best.value").value(3.0)).andExpect(jsonPath("$.items[0].best.max").value(33.0));
    }

    @Test
    void theNumberOfStatementsDoesNotGrowWithExamsAndAttempts() throws Exception {
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'EXAM'", UUID.class, courseA);
        List<UUID> writing = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? AND type = 'WRITING'", UUID.class, lesson);
        UUID first = start(courseA, lesson);
        submit(first, List.of());
        practice("WRITING", "a").andExpect(status().isOk());
        int few = QueryCounter.count(() -> practice("WRITING", "a").andExpect(status().isOk()));
        for (int i = 0; i < 3; i++) {
            UUID extra = course("a", ownerA, "Extra " + i, true);
            enroll(centerA, extra, "now() + interval '30 days'");
            UUID exam = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'EXAM'", UUID.class, extra);
            UUID task = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? AND type = 'WRITING'", UUID.class, exam);
            UUID attempt = start(extra, exam);
            submit(attempt, List.of());
            grade(attempt, task, 70);
        }
        // Đề đầu xuất bản lại: hai lần thi ở hai bản khác nhau.
        jdbc.update("UPDATE courses SET updated_at = clock_timestamp() WHERE id = ?", courseA);
        publish(courseA);
        UUID again = start(courseA, lesson);
        submit(again, writing);
        practice("WRITING", "a").andExpect(jsonPath("$.items.length()").value(4));
        assertThat(QueryCounter.count(() -> practice("WRITING", "a").andExpect(status().isOk()))).isLessThanOrEqualTo(few);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private UUID emptyCourse(String title) throws Exception {
        return UUID.fromString(body(send(post("/api/admin/courses"), "a", ownerA, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
    }

    private UUID module(UUID course) throws Exception {
        return UUID.fromString(body(send(post("/api/admin/courses/" + course + "/modules"), "a", ownerA, Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
    }

    private void publish(UUID course) throws Exception {
        send(post("/api/admin/courses/" + course + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());
    }

    private static String guided(String rubric, String taskType) {
        return "{\"prompt\":" + PROMPT + ",\"aiGuide\":{\"rubric\":\"" + rubric + "\",\"taskType\":\"" + taskType + "\"}}";
    }

    /** Đề từ mẫu, soạn xong phần chữ (mẫu không có hình). */
    private UUID fromTemplate(UUID course, UUID module, String template, String title) throws Exception {
        UUID lesson = UUID.fromString(body(send(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons/from-practice-template"), "a", ownerA,
                Map.of("template", template, "title", title)).andExpect(status().isCreated())).get("id").asText());
        jdbc.update("UPDATE activities SET content = CAST(replace(content::text, '[Chưa soạn: viết đề ở đây]', 'Đề') AS jsonb) WHERE lesson_id = ?", lesson);
        return lesson;
    }

    private void attempt(UUID course, UUID activity, String answer) throws Exception {
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + activity + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + answer + "}")).andExpect(status().isOk());
    }

    private void progress(UUID activity) {
        jdbc.update("INSERT INTO activity_progress (student_id, center_id, course_id, lesson_id, activity_id, first_fraction, first_points, best_fraction) "
                + "SELECT ?, ?, a.course_id, a.lesson_id, a.id, 1, 1, 1 FROM activities a WHERE a.id = ?", anna.studentId(), centerA, activity);
    }

    private UUID start(UUID course, UUID lesson) throws Exception {
        return UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + lesson + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies())).andExpect(status().isOk())).get("attemptId").asText());
    }

    private void submit(UUID attempt, List<UUID> answered) throws Exception {
        for (UUID activity : answered) {
            mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + activity).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"text\":\"My answer\"}}")).andExpect(status().is2xxSuccessful());
        }
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
    }

    /** Ghi thẳng điểm giáo viên: bài này chỉ kiểm danh sách đề, đường chấm có test riêng. */
    private void grade(UUID attempt, UUID activity, double score) {
        jdbc.update("INSERT INTO exam_writing_grades (attempt_id, activity_id, score, graded_by) VALUES (?, ?, ?, (SELECT staff_user_id FROM center_members WHERE center_id = ? LIMIT 1))",
                attempt, activity, score, centerA);
    }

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
