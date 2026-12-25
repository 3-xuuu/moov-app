package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import com.moovpark.moovapp.testsupport.TestImages;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Loại bài TALK (nói tự do, Nhóm 15) qua api: xuất bản, phát cho học sinh, nộp, thưởng, đề thi, nhập khoá, CHECK của DB. */
@SpringBootTest
@AutoConfigureMockMvc
class TalkIT {

    private static final String SECRET = "SECRET-FACTS";
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Describe the picture.\"}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    private final ObjectMapper json = new ObjectMapper();

    private UUID centerA;
    private Cookie ownerA;
    private StudentFixtures.Browser anna;
    private UUID course;
    private UUID module;
    private UUID lesson;
    private UUID image;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Speaking", "subject", "LANGUAGE", "teachingLanguage", "en")).andExpect(status().isCreated()))
                .get("id").asText());
        module = UUID.fromString(body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = addLesson("Talk", "STANDARD");
        image = uploadImage();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void publishingRefusesAnIncompleteTaskButTheDraftCanBeSaved() throws Exception {
        UUID picture = add(lesson, "Tả tranh", talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", TEXT, ""));
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TALK_INCOMPLETE"))
                .andExpect(jsonPath("$.details.missing").value("IMAGE")).andExpect(jsonPath("$.details.activityId").value(picture.toString()));
        update(picture, "Tả tranh", talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", TEXT + "," + imageBlock(), ""));
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TALK_INCOMPLETE")).andExpect(jsonPath("$.details.missing").value("VISUAL_FACTS"));
        update(picture, "Tả tranh", talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", TEXT + "," + imageBlock(), ",\"visualFacts\":\"A cat\""));
        UUID info = add(lesson, "Theo lịch", talk("TOEIC_SW", "TOEIC_S_RESPOND_WITH_INFO", TEXT, ""));
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.details.missing").value("INFO")).andExpect(jsonPath("$.details.activityId").value(info.toString()));
        assertThat(count("SELECT count(*) FROM course_versions WHERE course_id = ?", course)).isZero();
        update(info, "Theo lịch", talk("TOEIC_SW", "TOEIC_S_RESPOND_WITH_INFO", TEXT, ",\"info\":[{\"type\":\"TEXT\",\"markdown\":\"9:00 Opening\"}]"));
        publish().andExpect(status().isOk());
    }

    @Test
    void everyUnfinishedTaskIsListedAtOnce() throws Exception {
        UUID picture = add(lesson, "Tả tranh", talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", TEXT, ""));
        add(lesson, "Theo lịch", talk("TOEIC_SW", "TOEIC_S_RESPOND_WITH_INFO", TEXT, ""));
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TALK_INCOMPLETE"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("Tả tranh"), org.hamcrest.Matchers.containsString("Theo lịch"))))
                .andExpect(jsonPath("$.details.activityId").value(picture.toString())).andExpect(jsonPath("$.details.lessons[0].questions").value(2));
        staff(get(base() + "/lessons/" + lesson + "/practice-gaps"), null).andExpect(jsonPath("$[0].missing").value("IMAGE")).andExpect(jsonPath("$[1].missing").value("INFO"))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void theStudentNeverSeesThePictureDescription() throws Exception {
        UUID picture = add(lesson, "Tả tranh", talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", TEXT + "," + imageBlock(), ",\"visualFacts\":\"" + SECRET + " en\""));
        UUID card = add(lesson, "Thẻ đề", talk("IELTS_ACADEMIC", "IELTS_PART_2", TEXT, ",\"cues\":[\"where it is\"]"));
        staff(post(base() + "/languages"), Map.of("language", "vi")).andExpect(status().isCreated());
        staff(put(base() + "/activities/" + picture + "/texts/vi"), Map.of("title", "Tả tranh", "content",
                json.readTree(talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", TEXT.replace("Describe the picture.", "Tả bức tranh.") + "," + imageBlock(), ",\"visualFacts\":\"" + SECRET + " vi\""))))
                .andExpect(status().isOk());
        publish().andExpect(status().isOk());
        enroll();

        // Giáo viên soạn thấy đủ; khung xem trước (dựng như học sinh) thì không.
        assertThat(text(staff(get(base() + "/activities/" + picture), null))).contains(SECRET);
        assertHidden(text(staff(get(base() + "/activities/" + picture + "/preview"), null)));

        String delivered = text(student(get("/api/student/courses/" + course + "/lessons/" + lesson)).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].type").value("TALK"))
                .andExpect(jsonPath("$.activities[0].points").value(0))
                .andExpect(jsonPath("$.activities[0].content.rubric").value("TOEIC_SW"))
                .andExpect(jsonPath("$.activities[0].content.taskType").value("TOEIC_S_DESCRIBE_PICTURE"))
                .andExpect(jsonPath("$.activities[0].content.prepSeconds").value(30))
                .andExpect(jsonPath("$.activities[0].content.talkSeconds").value(60))
                .andExpect(jsonPath("$.activities[0].content.prompt[1].url").isNotEmpty())
                .andExpect(jsonPath("$.activities[1].content.cues[0]").value("where it is")));
        assertHidden(delivered);
        assertHidden(text(student(get("/api/student/courses/" + course)).andExpect(status().isOk())));

        assertHidden(text(submit(picture, "{\"done\":true,\"seconds\":12}").andExpect(status().isOk())));
        submit(card, "{\"done\":true,\"seconds\":12}").andExpect(status().isOk());
        assertHidden(text(student(get("/api/student/courses/" + course + "/lessons/" + lesson + "/review")).andExpect(status().isOk())));

        jdbc.update("UPDATE enrollments SET language = 'vi'");
        String translated = text(student(get("/api/student/courses/" + course + "/lessons/" + lesson)).andExpect(status().isOk()));
        assertThat(translated).contains("Tả bức tranh.");
        assertHidden(translated);
    }

    @Test
    void submittingRecordsThatItWasDoneOnceAndDoingItAgainEarnsNothing() throws Exception {
        UUID talk = add(lesson, "Nói", talk("CAMBRIDGE_A2_KEY", "ANSWER_QUESTION", TEXT, ""));
        publish().andExpect(status().isOk());
        enroll();

        submit(talk, "{\"done\":true,\"seconds\":66}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        submit(talk, "{\"done\":true,\"seconds\":10,\"audio\":\"abc\"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        assertThat(count("SELECT count(*) FROM activity_attempts")).isZero();

        submit(talk, "{\"done\":true,\"seconds\":65}").andExpect(status().isOk())
                .andExpect(jsonPath("$.counted").value(true))
                .andExpect(jsonPath("$.pointsPossible").value(0))
                .andExpect(jsonPath("$.pointsEarned").value(0))
                .andExpect(jsonPath("$.xpGained").value(0));
        student(get("/api/student/courses/" + course)).andExpect(status().isOk()).andExpect(jsonPath("$..activitiesDone").value(org.hamcrest.Matchers.hasItem(1)));
        List<Object> rewards = rewards();

        submit(talk, "{\"done\":true,\"seconds\":3}").andExpect(status().isOk()).andExpect(jsonPath("$.counted").value(false)).andExpect(jsonPath("$.xpGained").value(0))
                .andExpect(jsonPath("$.newBadges.length()").value(0));
        assertThat(rewards()).isEqualTo(rewards);
        assertThat(count("SELECT count(*) FROM activity_attempts")).isEqualTo(2);
    }

    @Test
    void talkIsRefusedInExamsWhenAddedAndAgainWhenPublishing() throws Exception {
        UUID exam = addLesson("Đề", "EXAM");
        String content = talk("IELTS_ACADEMIC", "IELTS_PART_1", TEXT, "");
        Map<String, Object> request = Map.of("type", "TALK", "title", "Nói", "content", json.readTree(content));
        staff(post(base() + "/lessons/" + exam + "/activities"), request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        staff(post(base() + "/lessons/" + exam + "/activities/batch"), Map.of("activities", List.of(request))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        assertThat(count("SELECT count(*) FROM activities")).isZero();

        // Lọt vào đề bằng đường khác (dữ liệu sửa tay): xuất bản vẫn chặn.
        UUID talk = add(lesson, "Nói", content);
        add(lesson, "Nói 2", content);
        jdbc.update("UPDATE activities SET lesson_id = ? WHERE id = ?", exam, talk);
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"));
    }

    @Test
    void anImportedCourseKeepsTheTalkContent() throws Exception {
        String content = talk("TOEIC_SW", "TOEIC_S_RESPOND_WITH_INFO", TEXT, ",\"info\":[{\"type\":\"TEXT\",\"markdown\":\"9:00 Opening\"}],\"visualFacts\":\"A timetable\"");
        String draft = """
                {"draftId":"talk:v1","title":"Khoá nói","description":null,"teachingLanguage":"en","subject":"LANGUAGE","levels":["A1"],"world":null,
                 "modules":[{"title":"M1","lessons":[{"title":"L1","kind":"STANDARD","timeLimitMinutes":null,"plan":null,"examRole":null,
                  "activities":[{"type":"TALK","title":"Q","points":0,"section":null,"hintEnabled":false,"content":%s}]}]}]}
                """.formatted(content);
        UUID imported = UUID.fromString(body(staff(post("/api/admin/course-imports"), json.readTree(draft)).andExpect(status().isCreated())).get("courseId").asText());
        String stored = jdbc.queryForObject("SELECT content::text FROM activities WHERE course_id = ?", String.class, imported);
        assertThat(json.readTree(stored)).isEqualTo(json.readTree(content));
        staff(post("/api/admin/courses/" + imported + "/publish"), Map.of()).andExpect(status().isOk());
        String snapshot = jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, imported);
        assertThat(snapshot).contains("A timetable", "9:00 Opening");
    }

    @Test
    void theDatabaseConstraintListsExactlyTheActivityTypes() {
        String check = jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'ck_activities_type'", String.class);
        Matcher quoted = Pattern.compile("'([A-Z_]+)'").matcher(check);
        assertThat(quoted.results().map(r -> r.group(1))).containsExactlyInAnyOrder(Arrays.stream(ActivityType.values()).map(Enum::name).toArray(String[]::new));
    }

    // ── Đồ dùng chung ─────────────────────────────────────────────────────────

    private static String talk(String rubric, String taskType, String prompt, String extra) {
        return "{\"rubric\":\"" + rubric + "\",\"taskType\":\"" + taskType + "\",\"prompt\":[" + prompt + "],\"prepSeconds\":30,\"talkSeconds\":60" + extra + "}";
    }

    private String imageBlock() {
        return "{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\",\"alt\":\"picture\"}";
    }

    private void assertHidden(String body) {
        assertThat(body).doesNotContain(SECRET).doesNotContain("visualFacts");
    }

    /** Mọi thứ em được thưởng: chỉ số, XP tuần, năng lượng, nhiệm vụ, huy hiệu, rương. */
    private List<Object> rewards() {
        return List.of(
                jdbc.queryForList("SELECT xp_total, activities_completed, energy_balance, streak_current FROM student_stats"),
                jdbc.queryForList("SELECT * FROM weekly_xp"),
                jdbc.queryForList("SELECT * FROM energy_ledger ORDER BY id"),
                jdbc.queryForList("SELECT * FROM quest_progress"),
                jdbc.queryForList("SELECT badge FROM student_badges ORDER BY badge"),
                jdbc.queryForList("SELECT * FROM week_chests"),
                jdbc.queryForList("SELECT * FROM module_chests"));
    }

    private String base() {
        return "/api/admin/courses/" + course;
    }

    private UUID addLesson(String title, String kind) throws Exception {
        JsonNode lessons = body(staff(post(base() + "/modules/" + module + "/lessons"), Map.of("title", title, "kind", kind)).andExpect(status().isCreated())).at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private UUID add(UUID lessonId, String title, String content) throws Exception {
        staff(post(base() + "/lessons/" + lessonId + "/activities"), Map.of("type", "TALK", "title", title, "content", json.readTree(content))).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private void update(UUID activity, String title, String content) throws Exception {
        staff(put(base() + "/activities/" + activity), Map.of("type", "TALK", "title", title, "content", json.readTree(content))).andExpect(status().isOk());
    }

    private ResultActions publish() throws Exception {
        return staff(post(base() + "/publish"), Map.of());
    }

    private void enroll() {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(ownerA);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private ResultActions student(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(anna.cookies()));
    }

    private ResultActions submit(UUID activity, String answer) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activity + "/attempts")
                .header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + answer + "}"));
    }

    private UUID uploadImage() throws Exception {
        return UUID.fromString(body(mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "park.png", "image/png", TestImages.png(8, 8)))
                .header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(ownerA)).andExpect(status().isCreated())).get("id").asText());
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(text(result));
    }
}
