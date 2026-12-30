package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.testsupport.StaffFixtures;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Nhóm 15, P1: hệ thi của bài học (đặt, chụp vào bản xuất bản), tạo đề Viết và đề Nói từ mẫu, chặn xuất bản khi còn thiếu, tách trung tâm. */
@SpringBootTest
@AutoConfigureMockMvc
class PracticeSetIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String KET_EMAIL = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Đề\"}],\"aiGuide\":{\"rubric\":\"CAMBRIDGE_A2_KEY\",\"taskType\":\"EMAIL\"}}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID staffA;
    Cookie teacherA;
    Cookie teacherB;
    UUID course;
    UUID module;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        staffA = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, staffA, "TEACHER", "ACTIVE");
        teacherA = fixtures.login("teacher-a@example.com");
        fixtures.addMember(centerB, fixtures.createStaff("teacher-b@example.com", "NONE"), "TEACHER", "ACTIVE");
        teacherB = fixtures.login("teacher-b@example.com");
        course = UUID.fromString(body(send(post("/api/admin/courses"), Map.of("title", "Luyện viết")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(send(post(base("/modules")), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'content.max_activities_per_lesson'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void thePracticeSetIsReadSetClearedAndCapturedIntoThePublishedVersion() throws Exception {
        UUID lesson = lesson("Bài viết");
        send(post(base("/lessons/" + lesson + "/activities")), Map.of("type", "WRITING", "title", "Email", "content", json.readTree(KET_EMAIL))).andExpect(status().isCreated());
        read(base("/lessons/" + lesson + "/practice-set")).andExpect(status().isOk()).andExpect(jsonPath("$.skill").isEmpty()).andExpect(jsonPath("$.system").isEmpty());
        publish().andExpect(status().isOk());
        assertThat(publishedLesson().has("practiceSet")).isFalse();

        putSet(lesson, "{\"skill\":\"WRITING\",\"system\":\"PET\"}").andExpect(status().isOk()).andExpect(jsonPath("$.system").value("PET"));
        read(base("/lessons/" + lesson + "/practice-set")).andExpect(jsonPath("$.skill").value("WRITING")).andExpect(jsonPath("$.system").value("PET")).andExpect(jsonPath("$.variant").isEmpty());
        publish().andExpect(status().isOk());
        assertThat(publishedLesson().at("/practiceSet/system").asText()).isEqualTo("PET");
        assertThat(jdbc.queryForObject("SELECT snapshot ->> 'schema' FROM course_versions WHERE course_id = ? ORDER BY version DESC LIMIT 1", String.class, course)).isEqualTo("19");

        // Lưu lại đúng giá trị cũ không phải là thay đổi.
        putSet(lesson, "{\"skill\":\"WRITING\",\"system\":\"PET\"}").andExpect(status().isOk());
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_PUBLISH"));

        for (String bad : new String[] {"{\"skill\":\"WRITING\"}", "{\"skill\":\"GRAMMAR\",\"system\":\"KET\"}", "{\"skill\":\"WRITING\",\"system\":\"SAT\"}",
                "{\"skill\":\"WRITING\",\"system\":\"IELTS\"}", "{\"skill\":\"SPEAKING\",\"system\":\"IELTS\",\"variant\":\"ACADEMIC\"}", "{\"skill\":\"WRITING\",\"system\":\"KET\",\"variant\":\"GENERAL\"}"}) {
            putSet(lesson, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        for (String skill : new String[] {"LISTENING", "READING"}) {
            putSet(lesson, "{\"skill\":\"" + skill + "\",\"system\":\"KET\"}").andExpect(status().isOk()).andExpect(jsonPath("$.skill").value(skill));
        }
        putSet(lesson, "{\"skill\":\"SPEAKING\",\"system\":\"IELTS\"}").andExpect(status().isOk());
        putSet(lesson, "{\"skill\":\"SPEAKING\",\"system\":\"STARTERS\"}").andExpect(status().isOk());
        // Bài nói Starters chưa đặt hệ vẫn phải vào đúng nhóm ở trang Luyện, không rơi vào "Bài trong khoá học".
        assertThat(com.moovpark.moovapp.content.PracticeSet.fromRubrics(List.of(), List.of("CAMBRIDGE_PRE_A1_STARTERS")))
                .isEqualTo(new com.moovpark.moovapp.content.PracticeSet("SPEAKING", "STARTERS", null));
        for (String empty : new String[] {"null", "{}", ""}) {
            putSet(lesson, "{\"skill\":\"WRITING\",\"system\":\"KET\"}").andExpect(status().isOk());
            putSet(lesson, empty).andExpect(status().isOk()).andExpect(jsonPath("$.system").isEmpty());
            assertThat(jdbc.queryForObject("SELECT practice_set IS NULL FROM lessons WHERE id = ?", Boolean.class, lesson)).isTrue();
        }
    }

    @Test
    void theTemplateListNamesEverySectionAndQuestion() throws Exception {
        JsonNode list = body(read("/api/admin/practice-templates").andExpect(status().isOk()));
        assertThat(list.findValuesAsText("template")).containsExactly("MOVERS_WRITING", "FLYERS_WRITING", "KET_WRITING", "PET_WRITING", "IELTS_WRITING_ACADEMIC", "IELTS_WRITING_GENERAL", "TOEIC_WRITING",
                "STARTERS_SPEAKING", "MOVERS_SPEAKING", "FLYERS_SPEAKING", "KET_SPEAKING", "PET_SPEAKING", "IELTS_SPEAKING", "TOEIC_SPEAKING");
        JsonNode ielts = list.get(4);
        assertThat(ielts.get("totalMinutes").asInt()).isEqualTo(60);
        assertThat(ielts.get("scoreScale").asText()).isEqualTo("IELTS_BAND");
        assertThat(ielts.at("/sections/0/questions/0")).hasToString("{\"taskType\":\"IELTS_TASK_1\",\"minWords\":150,\"needsImage\":true,\"weight\":1,\"suggestedMinutes\":20,\"activityType\":\"WRITING\",\"prepSeconds\":null,\"talkSeconds\":null}");
        assertThat(ielts.at("/sections/0/questions/1/weight").asInt()).isEqualTo(2);
        assertThat(list.get(0).get("totalMinutes").isNull()).isTrue();
        assertThat(list.get(0).at("/sections/0/questions").size()).isEqualTo(6);
        assertThat(list.get(6).get("totalMinutes").asInt()).isEqualTo(58);

        JsonNode toeic = list.get(13);
        assertThat(toeic.get("skill").asText()).isEqualTo("SPEAKING");
        assertThat(toeic.get("lessonKind").asText()).isEqualTo("STANDARD");
        assertThat(toeic.get("scoreScale").asText()).isEqualTo("NONE");
        assertThat(toeic.get("totalMinutes").isNull()).isTrue();
        assertThat(toeic.get("sections").findValuesAsText("name")).containsExactly("Questions 1-2", "Questions 3-4", "Questions 5-7", "Questions 8-10", "Question 11");
        assertThat(toeic.at("/sections/0/questions/0"))
                .hasToString("{\"taskType\":\"TOEIC_S_READ_ALOUD\",\"minWords\":null,\"needsImage\":false,\"weight\":1,\"suggestedMinutes\":null,\"activityType\":\"SPEAKING\",\"prepSeconds\":null,\"talkSeconds\":null}");
        assertThat(toeic.at("/sections/1/questions/0"))
                .hasToString("{\"taskType\":\"TOEIC_S_DESCRIBE_PICTURE\",\"minWords\":null,\"needsImage\":true,\"weight\":1,\"suggestedMinutes\":null,\"activityType\":\"TALK\",\"prepSeconds\":45,\"talkSeconds\":30}");
        assertThat(list.get(12).get("variant").isNull()).isTrue();
    }

    /** Đúng loại bài, dạng đề và giờ của từng câu các mẫu Nói, theo nội dung đã lưu. */
    @Test
    void theSpeakingTemplatesHaveTheAgreedQuestionsAndSeconds() throws Exception {
        assertShape("STARTERS_SPEAKING", "CAMBRIDGE_PRE_A1_STARTERS", "DESCRIBE_PICTURE 10/45", "DESCRIBE_PICTURE 10/30", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20");
        assertShape("MOVERS_SPEAKING", "CAMBRIDGE_A1_MOVERS", "DESCRIBE_PICTURE 10/60", "TELL_STORY 15/60", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20");
        assertShape("FLYERS_SPEAKING", "CAMBRIDGE_A2_FLYERS", "DESCRIBE_PICTURE 10/60", "TELL_STORY 15/90", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20");
        assertShape("KET_SPEAKING", "CAMBRIDGE_A2_KEY", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "ANSWER_QUESTION 0/20", "DESCRIBE_PICTURE 10/60", "DISCUSSION 0/45",
                "DISCUSSION 0/45");
        assertShape("PET_SPEAKING", "CAMBRIDGE_B1_PRELIMINARY", "ANSWER_QUESTION 0/30", "ANSWER_QUESTION 0/30", "ANSWER_QUESTION 0/30", "ANSWER_QUESTION 0/30", "DESCRIBE_PICTURE 10/60", "DISCUSSION 20/90",
                "DISCUSSION 0/45", "DISCUSSION 0/45");
        JsonNode ielts = assertShape("IELTS_SPEAKING", "IELTS_ACADEMIC", "IELTS_PART_1 0/30", "IELTS_PART_1 0/30", "IELTS_PART_1 0/30", "IELTS_PART_1 0/30", "IELTS_PART_2 60/120", "IELTS_PART_3 0/60",
                "IELTS_PART_3 0/60", "IELTS_PART_3 0/60", "IELTS_PART_3 0/60");
        assertThat(ielts.get(4).get("cues")).hasSize(4).allSatisfy(cue -> assertThat(cue.asText()).isEqualTo(PracticeTemplates.PLACEHOLDER));
        JsonNode toeic = assertShape("TOEIC_SPEAKING", "TOEIC_SW", "READ", "READ", "TOEIC_S_DESCRIBE_PICTURE 45/30", "TOEIC_S_DESCRIBE_PICTURE 45/30", "TOEIC_S_RESPOND 3/15", "TOEIC_S_RESPOND 3/15",
                "TOEIC_S_RESPOND 3/30", "TOEIC_S_RESPOND_WITH_INFO 45/15", "TOEIC_S_RESPOND_WITH_INFO 3/15", "TOEIC_S_RESPOND_WITH_INFO 3/30", "TOEIC_S_OPINION 45/60");
        assertThat(toeic.get(0).get("sentences")).hasSize(4).allSatisfy(s -> assertThat(s.get("text").asText()).startsWith(PracticeTemplates.PLACEHOLDER));
        assertThat(toeic.get(7).at("/info/0/markdown").asText()).isEqualTo(PracticeTemplates.PLACEHOLDER);
        assertThat(toeic.get(2).get("visualFacts").asText()).isEqualTo(PracticeTemplates.PLACEHOLDER);
    }

    @Test
    void publishingListsEveryUnfinishedLessonAtOnceAndToeicInfoIsItsOwnGap() throws Exception {
        UUID toeic = UUID.fromString(body(fromTemplate("TOEIC_SPEAKING", "Đề TOEIC").andExpect(status().isCreated())).get("id").asText());
        fromTemplate("KET_SPEAKING", "Đề KET").andExpect(status().isCreated());
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRACTICE_INCOMPLETE"))
                .andExpect(jsonPath("$.details.lessons[0].questions").value(11)).andExpect(jsonPath("$.details.lessons[1].questions").value(7));
        JsonNode gaps = body(read(base("/lessons/" + toeic + "/practice-gaps")).andExpect(status().isOk()));
        assertThat(missingAt(gaps, 1)).containsExactly("PROMPT");
        assertThat(missingAt(gaps, 3)).containsExactly("PROMPT", "IMAGE");
        assertThat(missingAt(gaps, 8)).containsExactly("PROMPT", "INFO");
    }

    @Test
    void everyTemplateBuildsALessonThatOnlyPublishesOnceItIsFilledIn() throws Exception {
        UUID image = image();
        // taskType theo thứ tự câu, số câu còn thiếu ảnh.
        Map<String, Integer> pictures = Map.ofEntries(Map.entry("MOVERS_WRITING", 6), Map.entry("FLYERS_WRITING", 1), Map.entry("KET_WRITING", 1), Map.entry("PET_WRITING", 0),
                Map.entry("IELTS_WRITING_ACADEMIC", 1), Map.entry("IELTS_WRITING_GENERAL", 0), Map.entry("TOEIC_WRITING", 5), Map.entry("STARTERS_SPEAKING", 2), Map.entry("MOVERS_SPEAKING", 2), Map.entry("FLYERS_SPEAKING", 2),
                Map.entry("KET_SPEAKING", 1), Map.entry("PET_SPEAKING", 1), Map.entry("IELTS_SPEAKING", 0), Map.entry("TOEIC_SPEAKING", 2));
        Map<String, Integer> questions = Map.ofEntries(Map.entry("MOVERS_WRITING", 6), Map.entry("FLYERS_WRITING", 1), Map.entry("KET_WRITING", 2), Map.entry("PET_WRITING", 2),
                Map.entry("IELTS_WRITING_ACADEMIC", 2), Map.entry("IELTS_WRITING_GENERAL", 2), Map.entry("TOEIC_WRITING", 8), Map.entry("STARTERS_SPEAKING", 6), Map.entry("MOVERS_SPEAKING", 6), Map.entry("FLYERS_SPEAKING", 6),
                Map.entry("KET_SPEAKING", 7), Map.entry("PET_SPEAKING", 8), Map.entry("IELTS_SPEAKING", 9), Map.entry("TOEIC_SPEAKING", 11));
        for (PracticeTemplates.Template template : PracticeTemplates.ALL) {
            String key = template.key();
            JsonNode created = body(fromTemplate(key, "Đề " + key).andExpect(status().isCreated()));
            UUID lesson = UUID.fromString(created.get("id").asText());
            assertThat(created.get("title").asText()).isEqualTo("Đề " + key);
            assertThat(created.get("kind").asText()).isEqualTo(template.lessonKind());
            assertThat(created.get("activities")).hasSize(questions.get(key));
            assertThat(created.get("timeLimitMinutes").isNull() ? null : created.get("timeLimitMinutes").asInt()).isEqualTo(template.totalMinutes());
            read(base("/lessons/" + lesson + "/practice-set")).andExpect(jsonPath("$.system").value(template.practiceSet().system()));

            publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRACTICE_INCOMPLETE"))
                    .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("bài \"Đề " + key + "\" thiếu " + questions.get(key) + " câu")));
            JsonNode gaps = body(read(base("/lessons/" + lesson + "/practice-gaps")).andExpect(status().isOk()));
            assertThat(gaps.findValuesAsText("missing").stream().filter("PROMPT"::equals)).hasSize(questions.get(key));
            assertThat(gaps.findValuesAsText("missing").stream().filter("IMAGE"::equals)).hasSize(pictures.get(key));
            // Xem trước vẫn được khi còn trống.
            read(base("/activities/" + created.at("/activities/0/id").asText() + "/preview")).andExpect(status().isOk());

            fill(created, image);
            read(base("/lessons/" + lesson + "/practice-gaps")).andExpect(jsonPath("$.length()").value(0));
            publish().andExpect(status().isOk());
        }
        JsonNode lessons = publishedLessons();
        assertThat(lessons).hasSize(14);
        JsonNode toeicSpeaking = lessons.get(13);
        assertThat(toeicSpeaking.at("/practiceSet/skill").asText()).isEqualTo("SPEAKING");
        assertThat(toeicSpeaking.at("/practiceSet/system").asText()).isEqualTo("TOEIC");
        assertThat(toeicSpeaking.get("activities")).extracting(a -> a.get("type").asText()).containsExactly("SPEAKING", "SPEAKING", "TALK", "TALK", "TALK", "TALK", "TALK", "TALK", "TALK", "TALK", "TALK");
        assertThat(toeicSpeaking.get("activities")).allSatisfy(a -> assertThat(a.get("section").isNull()).isTrue());
        JsonNode ielts = lessons.get(4);
        assertThat(ielts.get("scoreScale").asText()).isEqualTo("IELTS_BAND");
        assertThat(ielts.get("sectionMinutes")).hasToString("[{\"name\":\"Writing\",\"minutes\":60}]");
        assertThat(ielts.at("/practiceSet/variant").asText()).isEqualTo("ACADEMIC");
        assertThat(ielts.get("activities").findValuesAsText("section")).containsExactly("Writing", "Writing");
        assertThat(ielts.at("/activities/0/content/aiGuide/rubric").asText()).isEqualTo("IELTS_ACADEMIC");
        assertThat(ielts.at("/activities/1/content/aiGuide/taskType").asText()).isEqualTo("IELTS_TASK_2");
        JsonNode toeic = lessons.get(6);
        assertThat(toeic.get("sectionMinutes").findValuesAsText("name")).containsExactly("Questions 1-5", "Questions 6-7", "Question 8");
        assertThat(toeic.get("scoreScale").asText()).isEqualTo("TOEIC_RAW");
        assertThat(lessons.get(0).get("activities").get(0).get("section").isNull()).isTrue();
        assertThat(lessons.get(0).get("activities").get(0).get("content").has("maxWords") && !lessons.get(0).at("/activities/0/content/maxWords").isNull()).isFalse();
    }

    @Test
    void aMissingImageOnlyBlocksLessonsThatHaveAPracticeSet() throws Exception {
        UUID lesson = lesson("Kể chuyện");
        String picture = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Đề\"}],\"aiGuide\":{\"rubric\":\"CAMBRIDGE_A2_FLYERS\",\"taskType\":\"PICTURE_STORY\",\"visualFacts\":\"a dog\"}}";
        send(post(base("/lessons/" + lesson + "/activities")), Map.of("type", "WRITING", "title", "Story", "content", json.readTree(picture))).andExpect(status().isCreated());
        publish().andExpect(status().isOk());

        putSet(lesson, "{\"skill\":\"WRITING\",\"system\":\"FLYERS\"}").andExpect(status().isOk());
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRACTICE_INCOMPLETE")).andExpect(jsonPath("$.details.lessons[0].questions").value(1));
        read(base("/lessons/" + lesson + "/practice-gaps")).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].missing").value("IMAGE")).andExpect(jsonPath("$[0].position").value(1));
    }

    @Test
    void aFailedTemplateLeavesNoHalfBuiltLesson() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'content.max_activities_per_lesson'");
        fromTemplate("TOEIC_WRITING", "Đề").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVITY_LIMIT"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE course_id = ?", Integer.class, course)).isZero();
        fromTemplate("NOPE", "Đề").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        fromTemplate("KET_WRITING", "  ").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void anotherCenterSeesNothingAndANonMemberIsRefused() throws Exception {
        UUID lesson = lesson("Bài viết");
        String set = base("/lessons/" + lesson + "/practice-set");
        Map<String, Object> template = Map.of("template", "KET_WRITING", "title", "Đề");
        String create = base("/modules/" + module + "/lessons/from-practice-template");
        // Giáo viên B ở host của B: khoá của A không tồn tại.
        mvc.perform(get(set).header("X-Forwarded-Host", host("b")).cookie(teacherB)).andExpect(status().isNotFound());
        mvc.perform(get(base("/lessons/" + lesson + "/practice-gaps")).header("X-Forwarded-Host", host("b")).cookie(teacherB)).andExpect(status().isNotFound());
        mvc.perform(put(set).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(teacherB).contentType(MediaType.APPLICATION_JSON).content("{\"skill\":\"WRITING\",\"system\":\"KET\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post(create).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(teacherB).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(template)))
                .andExpect(status().isNotFound());
        // Giáo viên B ở host của A: không phải thành viên.
        mvc.perform(get(set).header("X-Forwarded-Host", host("a")).cookie(teacherB)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/practice-templates").header("X-Forwarded-Host", host("a")).cookie(teacherB)).andExpect(status().isForbidden());
        mvc.perform(post(create).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherB).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(template)))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE course_id = ?", Integer.class, course)).isEqualTo(1);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private UUID lesson(String title) throws Exception {
        JsonNode tree = body(send(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", "STANDARD")).andExpect(status().isCreated()));
        return UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
    }

    private ResultActions fromTemplate(String template, String title) throws Exception {
        return send(post(base("/modules/" + module + "/lessons/from-practice-template")), Map.of("template", template, "title", title));
    }

    private ResultActions putSet(UUID lesson, String body) throws Exception {
        return mvc.perform(put(base("/lessons/" + lesson + "/practice-set")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions publish() throws Exception {
        return send(post(base("/publish")), Map.of());
    }

    /** Soạn đủ: thay chữ "chưa soạn", tải hình cho câu cần hình. */
    private void fill(JsonNode lesson, UUID image) throws Exception {
        for (JsonNode node : lesson.get("activities")) {
            String url = base("/activities/" + node.get("id").asText());
            JsonNode activity = body(read(url).andExpect(status().isOk()));
            ObjectNode content = (ObjectNode) json.readTree(activity.get("content").toString().replace(PracticeTemplates.PLACEHOLDER, "Nội dung đã soạn"));
            if (content.at("/aiGuide").has("visualFacts") || content.has("visualFacts")) {
                ((ArrayNode) content.get("prompt")).addObject().put("type", "IMAGE").put("mediaId", image.toString());
            }
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("type", activity.get("type").asText());
            request.put("title", activity.get("title").asText());
            request.put("section", activity.get("section").isNull() ? null : activity.get("section").asText());
            request.put("content", content);
            send(put(url), request).andExpect(status().isOk());
        }
    }

    /** Tạo đề từ mẫu rồi so từng câu: "dạng chuẩn bị/nói", hay "READ" với câu đọc to. Trả nội dung các câu. */
    private JsonNode assertShape(String template, String rubric, String... expected) throws Exception {
        JsonNode created = body(fromTemplate(template, template).andExpect(status().isCreated()));
        ArrayNode contents = json.createArrayNode();
        List<String> shape = new ArrayList<>();
        for (JsonNode node : created.get("activities")) {
            JsonNode activity = body(read(base("/activities/" + node.get("id").asText())).andExpect(status().isOk()));
            JsonNode content = activity.get("content");
            contents.add(content);
            if ("SPEAKING".equals(activity.get("type").asText())) {
                shape.add("READ");
            } else {
                assertThat(activity.get("type").asText()).isEqualTo("TALK");
                assertThat(content.get("rubric").asText()).isEqualTo(rubric);
                shape.add(content.get("taskType").asText() + " " + content.get("prepSeconds").asInt() + "/" + content.get("talkSeconds").asInt());
            }
        }
        assertThat(shape).containsExactly(expected);
        return contents;
    }

    private static List<String> missingAt(JsonNode gaps, int position) {
        List<String> out = new ArrayList<>();
        gaps.forEach(gap -> {
            if (gap.get("position").asInt() == position) {
                out.add(gap.get("missing").asText());
            }
        });
        return out;
    }

    private UUID image() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by) VALUES (?, ?, 'IMAGE', 'image/png', 10, 'x', ?, ?)",
                id, centerA, "test/" + id + ".png", staffA);
        return id;
    }

    private JsonNode publishedLessons() throws Exception {
        String snapshot = jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ? ORDER BY version DESC LIMIT 1", String.class, course);
        List<JsonNode> lessons = new ArrayList<>();
        json.readTree(snapshot).get("modules").forEach(m -> m.get("lessons").forEach(lessons::add));
        return json.createArrayNode().addAll(lessons);
    }

    private JsonNode publishedLesson() throws Exception {
        return publishedLessons().get(0);
    }

    private ResultActions read(String url) throws Exception {
        return mvc.perform(get(url).header("X-Forwarded-Host", host("a")).cookie(teacherA));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
