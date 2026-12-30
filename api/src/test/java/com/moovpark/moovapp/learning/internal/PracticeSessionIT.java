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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ôn câu sai và Thử thách hôm nay (Nhóm 18): không lộ đáp án, không lấy câu của đề thi, tách theo em và trung tâm, đếm một lần, thưởng một lần. */
@SpringBootTest
@AutoConfigureMockMvc
class PracticeSessionIT {

    private static final String ORIGIN = "http://center-a.app.moovpark.com";
    private static final String MCQ = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Chọn\"}],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    private static final String PASSAGE = "{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"The giraffe is tall.\"}],\"questions\":[{\"id\":\"q1\",\"kind\":\"TFNG\",\"prompt\":\"Tall?\",\"answer\":\"TRUE\"}]}";
    private static final String MCQ_WRONG = "{\"optionIds\":[\"b\"]}";
    private static final String MCQ_RIGHT = "{\"optionIds\":[\"a\"]}";
    private static final String PASSAGE_WRONG = "{\"answers\":{\"q1\":{\"value\":\"FALSE\"}}}";
    private static final String PASSAGE_RIGHT = "{\"answers\":{\"q1\":{\"value\":\"TRUE\"}}}";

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
    StudentFixtures.Browser anna;
    UUID course;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        fixtures.createCenter("center-b");
        String email = "owner-a@example.com";
        fixtures.addMember(centerA, fixtures.createStaff(email, "NONE"), "OWNER", "ACTIVE");
        ownerA = fixtures.login(email);
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void mistakesComeWithoutAnswersAndNeverFromAnExam() throws Exception {
        publishCourse(2, 0);
        List<UUID> mcq = activities("MCQ", "STANDARD");
        attempt(mcq.get(0), MCQ_WRONG);
        attempt(mcq.get(1), MCQ_WRONG);
        // Đề thi ghi activity_progress cả câu của đề: chèn thẳng một câu sai.
        jdbc.update("INSERT INTO activity_progress (student_id, center_id, course_id, lesson_id, activity_id, first_fraction, first_points, best_fraction) "
                + "SELECT ?, ?, a.course_id, a.lesson_id, a.id, 0, 0, 0 FROM activities a WHERE a.id = ?", anna.studentId(), centerA, activities("MCQ", "EXAM").get(0));

        String body = session("mistakes").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].activity.id").value(mcq.get(0).toString())).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("\"correct\"");
        summary().andExpect(jsonPath("$.mistakes").value(2));

        // Sai tiếp thì xuống cuối, đúng thì ra khỏi danh sách.
        attempt(mcq.get(0), MCQ_WRONG);
        session("mistakes").andExpect(jsonPath("$[0].activity.id").value(mcq.get(1).toString()));
        attempt(mcq.get(1), MCQ_RIGHT);
        session("mistakes").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].activity.id").value(mcq.get(0).toString()));
    }

    @Test
    void mistakesStayWithTheStudentTheCenterAndTheActiveEnrollment() throws Exception {
        publishCourse(1, 0);
        attempt(activities("MCQ", "STANDARD").get(0), MCQ_WRONG);
        StudentFixtures.Browser bob = new StudentFixtures(mvc, jdbc, outbox).login("student2@example.com", null);
        mvc.perform(get("/api/student/practice/mistakes/session").header("X-Forwarded-Host", host("a")).cookie(bob.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/student/practice/mistakes/session").header("X-Forwarded-Host", host("b")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour'");
        session("mistakes").andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void theChallengeKeepsTheSameSetCountsEachActivityOnceAndPaysOnce() throws Exception {
        publishCourse(3, 3);
        List<UUID> mcq = activities("MCQ", "STANDARD");
        List<UUID> passages = activities("PASSAGE", "STANDARD");
        for (UUID id : mcq) {
            attempt(id, MCQ_WRONG);
        }
        attempt(passages.get(0), PASSAGE_RIGHT);

        List<UUID> chosen = daily();
        assertThat(chosen).hasSize(5).containsAll(mcq);
        assertThat(daily()).containsExactlyElementsOf(chosen);
        board().andExpect(jsonPath("$.quests[?(@.key == 'challenge-5')].progress").value(0));

        // Làm đúng một câu sai (trắc nghiệm không thuộc kỹ năng nào): vẫn ở trong bộ hôm nay, không bị bài khác thế chỗ.
        UUID first = chosen.get(0);
        attempt(first, mcq.contains(first) ? MCQ_RIGHT : PASSAGE_RIGHT);
        attempt(first, mcq.contains(first) ? MCQ_RIGHT : PASSAGE_RIGHT);
        assertThat(daily()).containsExactlyElementsOf(chosen.subList(1, 5));
        assertThat(saved()).containsExactlyElementsOf(chosen);
        summary().andExpect(jsonPath("$.daily.done").value(1)).andExpect(jsonPath("$.daily.target").value(5));
        claim().andExpect(status().isConflict());

        for (UUID id : chosen.subList(1, 5)) {
            attempt(id, mcq.contains(id) ? MCQ_RIGHT : PASSAGE_WRONG);
        }
        assertThat(daily()).isEmpty();
        summary().andExpect(jsonPath("$.daily.done").value(5));
        claim().andExpect(status().isOk()).andExpect(jsonPath("$.energyGained").value(20));
        claim().andExpect(status().isOk()).andExpect(jsonPath("$.energyGained").value(0));
    }

    @Test
    void anActivityRemovedDuringTheDayIsReplaced() throws Exception {
        publishCourse(3, 3);
        for (UUID id : activities("MCQ", "STANDARD")) {
            attempt(id, MCQ_WRONG);
        }
        attempt(activities("PASSAGE", "STANDARD").get(0), PASSAGE_RIGHT);
        List<UUID> chosen = daily();
        UUID removed = chosen.stream().filter(id -> activities("PASSAGE", "STANDARD").contains(id)).findFirst().orElseThrow();
        List<UUID> spare = new ArrayList<>(activities("PASSAGE", "STANDARD"));
        spare.removeAll(chosen);

        send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/admin/courses/" + course + "/activities/" + removed), Map.of()).andExpect(status().isOk());
        publish();

        assertThat(daily()).hasSize(5).doesNotContain(removed).containsAll(spare);
    }

    @Test
    void parallelSubmissionsOfOneActivityCountOnce() throws Exception {
        publishCourse(3, 3);
        for (UUID id : activities("MCQ", "STANDARD")) {
            attempt(id, MCQ_WRONG);
        }
        attempt(activities("PASSAGE", "STANDARD").get(0), PASSAGE_RIGHT);
        UUID first = daily().get(0);
        String answer = activities("MCQ", "STANDARD").contains(first) ? MCQ_RIGHT : PASSAGE_RIGHT;

        var pool = Executors.newFixedThreadPool(6);
        try {
            var go = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    attempt(first, answer);
                    return null;
                }));
            }
            go.countDown();
            for (var future : futures) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
        summary().andExpect(jsonPath("$.daily.done").value(1));
        board().andExpect(jsonPath("$.quests[?(@.key == 'challenge-5')].progress").value(1));
    }

    @Test
    void theSummaryStatementsDoNotGrowWithTheNumberOfCourses() throws Exception {
        publishCourse(3, 3);
        summary();
        int few = QueryCounter.count(() -> summary().andExpect(status().isOk()));
        for (int i = 0; i < 3; i++) {
            publishCourse(3, 3);
        }
        summary();
        assertThat(QueryCounter.count(() -> summary().andExpect(status().isOk()))).isLessThanOrEqualTo(few);
    }

    @Test
    void aCentreWithoutLanguageSkillsStillGetsAChallenge() throws Exception {
        publishCourse(7, 0);
        List<UUID> mcq = activities("MCQ", "STANDARD");
        for (UUID id : mcq.subList(0, 4)) {
            attempt(id, MCQ_WRONG);
        }
        // Tối đa ba câu sai; hai chỗ còn lại là bài chưa làm của bài học em đã mở, không phải câu sai thứ tư.
        assertThat(daily()).hasSize(5).containsAll(mcq.subList(0, 3)).doesNotContain(mcq.get(3)).contains(mcq.get(4), mcq.get(5));
    }

    @Test
    void theFillerPrefersNeverAttemptedThenLongestUntouched() throws Exception {
        publishCourse(0, 7);
        List<UUID> passages = activities("PASSAGE", "STANDARD");
        for (UUID id : passages.subList(0, 3)) {
            attempt(id, PASSAGE_RIGHT);
        }
        jdbc.update("UPDATE activity_progress SET updated_at = now() - interval '3 days' WHERE activity_id = ?", passages.get(2));

        List<UUID> chosen = daily();
        assertThat(chosen).containsExactly(passages.get(3), passages.get(4), passages.get(5), passages.get(6), passages.get(2));
    }

    @Test
    void aReviewedQuestionKeepsThePictureRightBeforeIt() throws Exception {
        publishCourse(1, 0);
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'STANDARD'", UUID.class, course);
        byte[] png = com.moovpark.moovapp.testsupport.TestImages.png(8, 8);
        UUID image = UUID.fromString(body(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/admin/media")
                .file(new org.springframework.mock.web.MockMultipartFile("file", "cat.png", "image/png", png))
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isCreated())).get("id").asText());
        activity(lesson, "CONTENT", "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\",\"alt\":\"cat\"}]}", null);
        activity(lesson, "MCQ", MCQ, null);
        activity(lesson, "MCQ", MCQ, null);
        publish();
        for (UUID id : activities("MCQ", "STANDARD")) {
            attempt(id, MCQ_WRONG);
        }

        session("mistakes").andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[0].picture").isEmpty())
                .andExpect(jsonPath("$[1].picture.type").value("IMAGE")).andExpect(jsonPath("$[1].picture.url").isNotEmpty()).andExpect(jsonPath("$[2].picture").isEmpty());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    /** Khoá có một bài thường ({@code mcq} câu trắc nghiệm, {@code passages} bài đọc) và một đề thi một câu; em được học. */
    private void publishCourse(int mcq, int passages) throws Exception {
        course = UUID.fromString(body(send(post("/api/admin/courses"), Map.of("title", "Khoá")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(send(post("/api/admin/courses/" + course + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID plain = lesson(module, "Bài thường", "STANDARD", 0);
        for (int i = 0; i < mcq; i++) {
            activity(plain, "MCQ", MCQ, null);
        }
        for (int i = 0; i < passages; i++) {
            activity(plain, "PASSAGE", PASSAGE, null);
        }
        activity(lesson(module, "Đề thi", "EXAM", 1), "MCQ", MCQ, "Reading");
        publish();
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);
    }

    private void publish() throws Exception {
        send(post("/api/admin/courses/" + course + "/publish"), Map.of()).andExpect(status().isOk());
    }

    private UUID lesson(UUID module, String title, String kind, int index) throws Exception {
        JsonNode tree = body(send(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        return UUID.fromString(tree.at("/modules/0/lessons/" + index + "/id").asText());
    }

    private void activity(UUID lesson, String type, String content, String section) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("title", type);
        body.put("content", json.readTree(content));
        if (section != null) {
            body.put("section", section);
        }
        send(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), body).andExpect(status().isCreated());
    }

    private List<UUID> activities(String type, String lessonKind) {
        return jdbc.queryForList("SELECT a.id FROM activities a JOIN lessons l ON l.id = a.lesson_id WHERE a.course_id = ? AND a.type = ? AND l.kind = ? ORDER BY a.position",
                UUID.class, course, type, lessonKind);
    }

    private List<UUID> daily() throws Exception {
        List<UUID> ids = new ArrayList<>();
        body(session("daily").andExpect(status().isOk())).forEach(entry -> ids.add(UUID.fromString(entry.at("/activity/id").asText())));
        return ids;
    }

    private List<UUID> saved() {
        return jdbc.queryForList("SELECT unnest(activity_ids) FROM daily_challenges WHERE student_id = ?", UUID.class, anna.studentId());
    }

    private void attempt(UUID activity, String answer) throws Exception {
        UUID owner = jdbc.queryForObject("SELECT course_id FROM activities WHERE id = ?", UUID.class, activity);
        mvc.perform(post("/api/student/courses/" + owner + "/activities/" + activity + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + answer + "}")).andExpect(status().isOk());
    }

    private ResultActions session(String mode) throws Exception {
        return mvc.perform(get("/api/student/practice/" + mode + "/session").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()));
    }

    private ResultActions summary() throws Exception {
        return mvc.perform(get("/api/student/practice/summary").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()));
    }

    private ResultActions board() throws Exception {
        return mvc.perform(get("/api/student/quests").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()));
    }

    private ResultActions claim() throws Exception {
        return mvc.perform(post("/api/student/quests/challenge-5/claim").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()));
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
