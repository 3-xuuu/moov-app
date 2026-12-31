package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AI tạo cả khoá và dịch khoá (B19b): dàn bài → sửa → sinh bài tập → tạo khoá nháp; dịch từng bài rồi tạo khoá mới đã dịch. Job nền chạy bằng {@code runOnce()} tay. Cổng AI là
 * {@code FakeAiGateway} bọc spy.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StudioCourseIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    StudioJobProcessor processor;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie ownerA;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Tạo cả khoá ───────────────────────────────────────────────────────────

    @Test
    void anOutlineIsEditedThenGeneratedThenAppliedIntoADraftCourse() throws Exception {
        Map<String, Object> request = outlineRequest("Animals", 2, 2, 2);
        request.put("activityTypes", List.of("MCQ", "FLASHCARD"));
        request.put("sourceText", "Cats like milk. Dogs like bones.");
        JsonNode queued = body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted()).andExpect(jsonPath("$.kind").value("OUTLINE"))
                .andExpect(jsonPath("$.status").value("PENDING")));
        UUID outlineJob = UUID.fromString(queued.get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.outline.modules.length()").value(2)));
        assertThat(outline.at("/outline/modules/0/lessons/0/plan").size()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs WHERE id = ?", String.class, outlineJob)).as("nguồn giữ lại cho bước sinh bài").contains("Cats like milk");
        // Nội dung nguồn không vào nhật ký.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE payload::text LIKE '%Cats like milk%'", Long.class)).isZero();

        // Giáo viên sửa: đổi tên bài học đầu, bỏ một bài tập của bài học cuối.
        ObjectNode edited = (ObjectNode) outline.get("outline").deepCopy();
        ((ObjectNode) edited.at("/modules/0/lessons/0")).put("title", "Bài đã đổi tên");
        ((com.fasterxml.jackson.databind.node.ArrayNode) edited.at("/modules/1/lessons/1/plan")).remove(1);
        JsonNode generating = body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", edited)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.kind").value("COURSE")).andExpect(jsonPath("$.total").value(7)));
        UUID courseJob = UUID.fromString(generating.get("id").asText());
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs WHERE id = ?", String.class, outlineJob)).as("chữ nguồn chuyển sang job mới").isNull();
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", edited)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OUTLINE_USED"));

        assertThat(processor.runOnce()).isTrue();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + courseJob).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(7)).andExpect(jsonPath("$.failed").value(0))
                .andExpect(jsonPath("$.items.length()").value(7)).andExpect(jsonPath("$.structure.modules[0].lessons[0].title").value("Bài đã đổi tên"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses", Long.class)).as("chưa tạo khoá nào").isZero();

        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + courseJob + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(7))
                .andExpect(jsonPath("$.skipped").value(0)));
        UUID course = UUID.fromString(applied.get("courseId").asText());
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Animals")).andExpect(jsonPath("$.publishedVersion").doesNotExist())
                .andExpect(jsonPath("$.modules.length()").value(2)).andExpect(jsonPath("$.modules[0].title").value("Chương 1")).andExpect(jsonPath("$.modules[0].lessons[0].title").value("Bài đã đổi tên"))
                .andExpect(jsonPath("$.modules[0].lessons[0].activities.length()").value(2)).andExpect(jsonPath("$.modules[1].lessons[1].activities.length()").value(1));
        assertThat(jdbc.queryForObject("SELECT teaching_language FROM courses WHERE id = ?", String.class, course)).isEqualTo("en");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities WHERE course_id = ?", Long.class, course)).isEqualTo(7);

        // Bấm lại: đúng khoá cũ, không tạo khoá thứ hai.
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + courseJob + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.courseId").value(course.toString()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'ai.studio_course_apply'", Long.class)).isEqualTo(1);
    }

    // ── Nhờ AI điền theo mẫu (C2) ─────────────────────────────────────────────

    private UUID template(boolean published, String outline) {
        return template(published, outline, "en", "LANGUAGE");
    }

    private UUID template(boolean published, String outline, String language, String subject) {
        UUID staff = jdbc.queryForObject("SELECT id FROM staff_users LIMIT 1", UUID.class);
        return jdbc.queryForObject("""
                INSERT INTO course_templates (title, description, world, teaching_language, subject, levels, outline, published_at, created_by)
                VALUES ('Mẫu Starters', 'Mô tả mẫu', (SELECT slug FROM worlds ORDER BY position LIMIT 1), ?, ?, ARRAY['Starters', 'A1'], CAST(? AS jsonb), ?, ?) RETURNING id""",
                UUID.class, language, subject, outline, published ? java.sql.Timestamp.from(java.time.Instant.now()) : null, staff);
    }

    private static final String TEMPLATE_OUTLINE = """
            {"title":"Mẫu Starters","description":"Mô tả mẫu","modules":[
              {"title":"Unit 1","lessons":[
                {"title":"Animals","objective":"Biết tên con vật","plan":[{"type":"MCQ","topic":"Animals quiz"},{"type":"CODE_GRID","topic":"Robot nhặt xu"},{"type":"FLASHCARD","topic":"Animal words"}]},
                {"title":"Colours","objective":null,"plan":[{"type":"CODE_GRID","topic":"Say the colours"}]}]}]}""";

    @Test
    void aTemplateBecomesAnAiCourseJobWhoseCourseKeepsTheWorldLevelsAndTheHintsAiCannotWrite() throws Exception {
        UUID template = template(true, TEMPLATE_OUTLINE);

        JsonNode queued = body(postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", template)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.kind").value("COURSE")).andExpect(jsonPath("$.status").value("PENDING"))
                // MCQ và FLASHCARD thuộc môn của mẫu, bài Robot thì không: hai bài CODE_GRID bị tách ra khỏi job.
                .andExpect(jsonPath("$.total").value(2)));
        UUID job = UUID.fromString(queued.get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'OUTLINE'", Long.class)).as("không có job OUTLINE").isZero();
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs WHERE id = ?", String.class, job)).isNull();

        assertThat(processor.runOnce()).isTrue();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(2)).andExpect(jsonPath("$.failed").value(0));
        UUID course = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(2)))
                .get("courseId").asText());

        // Thế giới, ngôn ngữ dạy và cấp độ lấy từ mẫu.
        assertThat(jdbc.queryForMap("SELECT title, teaching_language, world, cardinality(levels) AS levels, description FROM courses WHERE id = ?", course))
                .containsEntry("title", "Mẫu Starters").containsEntry("teaching_language", "en").containsEntry("levels", 2).containsEntry("description", "Mô tả mẫu")
                .containsEntry("world", jdbc.queryForObject("SELECT slug FROM worlds ORDER BY position LIMIT 1", String.class));
        // Bài AI soạn nằm trong khoá; gợi ý còn lại (loại AI không sinh được) nằm ở lessons.plan để giáo viên tự làm.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities WHERE course_id = ?", Long.class, course)).isEqualTo(2);
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].plan.length()").value(1)).andExpect(jsonPath("$.modules[0].lessons[0].plan[0].type").value("CODE_GRID"))
                .andExpect(jsonPath("$.modules[0].lessons[0].plan[0].topic").value("Robot nhặt xu")).andExpect(jsonPath("$.modules[0].lessons[1].plan[0].type").value("CODE_GRID"));
    }

    @Test
    void aTemplateWithSpeakingWritingAndListeningIsWrittenByAiButAVietnameseSkillsTemplateKeepsItsSpokenHints() throws Exception {
        String spoken = "{\"title\":\"x\",\"modules\":[{\"title\":\"U\",\"lessons\":[{\"title\":\"L\",\"plan\":[{\"type\":\"SPEAKING\",\"topic\":\"a\"},{\"type\":\"TALK\",\"topic\":\"b\"},{\"type\":\"WRITING\",\"topic\":\"c\"}%s]}]}]}";
        UUID english = template(true, spoken.formatted(",{\"type\":\"LISTENING\",\"topic\":\"d\"}"));
        // Chưa bật chấm phát âm: bài đọc to nằm lại làm gợi ý, em nộp nó sẽ chỉ được 0 điểm.
        getAs(ownerA, "a", "/api/admin/ai/status").andExpect(jsonPath("$.speakingGraded").value(false));
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", english)).andExpect(status().isAccepted()).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[*].type").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("SPEAKING"))));
        jdbc.update("DELETE FROM ai_studio_jobs");

        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.pronunciation_enabled'");
        getAs(ownerA, "a", "/api/admin/ai/status").andExpect(jsonPath("$.speakingGraded").value(true));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", english)).andExpect(status().isAccepted()).andExpect(jsonPath("$.total").value(4))).get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.done").value(4)).andExpect(jsonPath("$.failed").value(0));
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(4));

        // Bài nói chỉ soạn được bằng tiếng Anh: mẫu kỹ năng dạy bằng tiếng Việt để lại cho giáo viên tự soạn.
        UUID vietnamese = template(true, spoken.formatted(""), "vi", "SKILLS");
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", vietnamese)).andExpect(status().isAccepted()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].type").value("WRITING"));
    }

    @Test
    void theTemplateJobKeepsEveryGateOfAnAiCourseJob() throws Exception {
        UUID published = template(true, TEMPLATE_OUTLINE);
        UUID hidden = template(false, TEMPLATE_OUTLINE);
        // Mẫu ẩn hay không có: như không tồn tại.
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", hidden)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TEMPLATE_NOT_FOUND"));
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", UUID.randomUUID())).andExpect(status().isNotFound());
        // Khung chỉ có loại AI không sinh được (hay không có gợi ý nào) thì không có gì để AI làm: lỗi nói rõ, không phải "cần ít nhất một bài tập".
        UUID onlyCode = template(true, "{\"title\":\"x\",\"modules\":[{\"title\":\"U\",\"lessons\":[{\"title\":\"L\",\"plan\":[{\"type\":\"CODE_GRID\",\"topic\":\"t\"}]}]}]}");
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", onlyCode)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TEMPLATE_NO_AI_ACTIVITIES"));
        UUID noHints = template(true, "{\"title\":\"x\",\"modules\":[{\"title\":\"U\",\"lessons\":[{\"title\":\"L\",\"plan\":[]}]}]}");
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", noHints)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TEMPLATE_NO_AI_ACTIVITIES"));
        // Trần số bài tập mỗi lượt.
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_course_max_activities'");
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", published)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_TOO_LARGE"));
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'ai.studio_course_max_activities'");
        // AI tắt.
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", published)).andExpect(status().isServiceUnavailable());
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        // Một job một lúc, và hạn mức mỗi ngày.
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", published)).andExpect(status().isAccepted());
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", published)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDIO_JOB_IN_PROGRESS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isEqualTo(1);
        // Khung sửa: loại lạ bị từ chối, tên khoá luôn là của mẫu.
        assertThat(processor.runOnce()).isTrue();
        ObjectNode edited = (ObjectNode) json.readTree(TEMPLATE_OUTLINE);
        ((ObjectNode) edited.at("/modules/0/lessons/0/plan/0")).put("type", "NOPE");
        postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", published, "outline", edited)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        ObjectNode renamed = (ObjectNode) json.readTree(TEMPLATE_OUTLINE);
        renamed.put("title", "Tên khác");
        JsonNode job = body(postAs(ownerA, "a", "/api/admin/ai/course/from-template", Map.of("templateId", published, "outline", renamed)).andExpect(status().isAccepted()));
        assertThat(jdbc.queryForObject("SELECT params->'outline'->>'title' FROM ai_studio_jobs WHERE id = ?", String.class, UUID.fromString(job.get("id").asText()))).isEqualTo("Mẫu Starters");
        // Trung tâm khác không đọc được job của A.
        getAs(ownerB, "b", "/api/admin/ai/course-jobs/" + job.get("id").asText()).andExpect(status().isNotFound());
    }

    @Test
    void aBadOutlineRequestIsRefusedBeforeAnyJobExists() throws Exception {
        postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("x", 10, 10, 10)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_TOO_LARGE"));
        Map<String, Object> badType = outlineRequest("x", 1, 1, 1);
        badType.put("activityTypes", List.of("HOMEWORK"));
        postAs(ownerA, "a", "/api/admin/ai/course/outline", badType).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        Map<String, Object> nothing = outlineRequest("x", 1, 1, 1);
        nothing.remove("topic");
        postAs(ownerA, "a", "/api/admin/ai/course/outline", nothing).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
        verify(gateway, never()).generateOutline(any(), any());
    }

    @Test
    void anOutlineCanUseEveryTypeTheAiServicePlansAndSpeakingOnlyWhenChosen() throws Exception {
        Map<String, Object> all = outlineRequest("Animals", 1, 1, 1);
        List<String> planned = StudioJobService.TYPES.stream().sorted().toList();
        all.put("activityTypes", planned);
        postAs(ownerA, "a", "/api/admin/ai/course/outline", all).andExpect(status().isAccepted());
        assertThat(types()).isEqualTo(planned).contains("SPEAKING", "TALK", "LISTENING", "WRITING");
        jdbc.update("DELETE FROM ai_studio_jobs");

        Map<String, Object> language = outlineRequest("Animals", 1, 1, 1);
        language.remove("activityTypes");
        language.put("subject", "LANGUAGE");
        postAs(ownerA, "a", "/api/admin/ai/course/outline", language).andExpect(status().isAccepted());
        assertThat(types()).contains("DIALOGUE", "PASSAGE").doesNotContain("SPEAKING", "TALK", "WRITING", "LISTENING");
    }

    private List<String> types() {
        return jdbc.queryForList("SELECT jsonb_array_elements_text(params->'activityTypes') FROM ai_studio_jobs", String.class);
    }

    /** Cỡ khoá V151 nhắm tới: 3 chương x 20 bài học x 5 bài tập, cộng 3 bài kiểm tra cuối chương 20 câu. */
    @Test
    void aCourseOfThreeModulesOfTwentyLessonsFitsInOneRunWithItsChapterExams() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '450' WHERE key = 'ai.studio_course_max_activities'");
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("Animals", 3, 20, 5)).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE"))).get("outline");
        UUID course = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline, "chapterExamQuestions", 20))
                .andExpect(status().isAccepted())).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT jsonb_array_length(result->'items') FROM ai_studio_jobs WHERE id = ?", Integer.class, course)).isEqualTo(360);
    }

    /** Trần chốt 28/12: 500 bài học x 5 bài tập trong một lượt, chạy theo đợt để job khác chen vào được. */
    @Test
    void aCourseOfFiveHundredLessonsRunsInSlicesAndBecomesACourse() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2500' WHERE key = 'ai.studio_course_max_activities'");
        jdbc.update("UPDATE platform_settings SET value = '10000' WHERE key = 'content.max_activities_per_course'");
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("Animals", 25, 20, 5)).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE"))).get("outline");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.total").value(2500))).get("id").asText());

        assertThat(processor.runOnce()).isTrue();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.done").value(25));
        assertThat(jdbc.queryForObject("SELECT attempts FROM ai_studio_jobs WHERE id = ?", Integer.class, job)).as("một đợt không tính là một lần thử").isZero();

        int slices = 1;
        while (slices < 200 && processor.runOnce()) {
            slices++;
        }
        assertThat(slices).isEqualTo(100);
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(2500)).andExpect(jsonPath("$.failed").value(0));
        assertThat(jdbc.queryForObject("SELECT jsonb_exists(result, 'cursor') FROM ai_studio_jobs WHERE id = ?", Boolean.class, job)).isFalse();

        UUID course = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated())).get("courseId").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE course_id = ?", Integer.class, course)).isEqualTo(500);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities WHERE course_id = ?", Integer.class, course)).isEqualTo(2500);
    }

    @Test
    void aLessonThatFailsInAnEarlierSliceIsNotCalledAgainInTheSamePass() throws Exception {
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("Animals", 2, 5, 3)).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted())).get("id").asText());
        org.mockito.Mockito.doThrow(new AiGatewayException("BAD_RESPONSE", "x")).doCallRealMethod().when(gateway).generateActivity(any(), any());

        processor.runOnce();
        processor.runOnce();
        assertThat(processor.runOnce()).isFalse();

        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(29)).andExpect(jsonPath("$.failed").value(1));
        verify(gateway, org.mockito.Mockito.times(30)).generateActivity(any(), any());
    }

    @Test
    void eachModuleCanHaveItsOwnNumberOfLessonsAndActivities() throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("topic", "Animals");
        request.put("moduleSizes", List.of(Map.of("lessons", 1, "activitiesPerLesson", 3), Map.of("lessons", 3, "activitiesPerLesson", 1)));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE"))).get("outline");
        assertThat(outline.at("/modules/0/lessons").size()).isEqualTo(1);
        assertThat(outline.at("/modules/0/lessons/0/plan").size()).isEqualTo(3);
        assertThat(outline.at("/modules/1/lessons").size()).isEqualTo(3);
        assertThat(outline.at("/modules/1/lessons/2/plan").size()).isEqualTo(1);
        verify(gateway).generateOutline(any(), org.mockito.ArgumentMatchers.argThat(input -> input.modules().equals(List.of(new AiGateway.ModuleSize(1, 3), new AiGateway.ModuleSize(3, 1)))));

        // Số chương không khớp, không có quy mô, mục ngoài 1..30, tổng quá trần (105 bài tập, trần 100): 400 và không có job mới.
        Map<String, Object> mismatch = new LinkedHashMap<>(request);
        mismatch.put("modules", 3);
        postAs(ownerA, "a", "/api/admin/ai/course/outline", mismatch).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        postAs(ownerA, "a", "/api/admin/ai/course/outline", Map.of("topic", "Animals")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        postAs(ownerA, "a", "/api/admin/ai/course/outline", Map.of("topic", "Animals", "moduleSizes", List.of(Map.of("lessons", 31, "activitiesPerLesson", 1)))).andExpect(status().isBadRequest());
        postAs(ownerA, "a", "/api/admin/ai/course/outline", Map.of("topic", "Animals", "moduleSizes", List.of(Map.of("lessons", 30, "activitiesPerLesson", 3), Map.of("lessons", 5, "activitiesPerLesson", 3))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_TOO_LARGE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isEqualTo(1);
    }

    @Test
    void aTeacherEditCannotSmuggleInWhatTheOutlineDoesNotAllow() throws Exception {
        UUID outlineJob = outlineDone(ownerA, "a", "Animals");
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
        // Loại bài không có trong yêu cầu ban đầu.
        ObjectNode withSpeaking = outline.deepCopy();
        ((ObjectNode) withSpeaking.at("/modules/0/lessons/0/plan/0")).put("type", "SPEAKING");
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", withSpeaking)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        // Thêm bài tập vượt trần.
        ObjectNode tooMany = outline.deepCopy();
        ((ObjectNode) tooMany.at("/modules/0/lessons/0")).putArray("plan");
        for (int i = 0; i < 30; i++) {
            ((com.fasterxml.jackson.databind.node.ArrayNode) tooMany.at("/modules/0/lessons/0/plan")).addObject().put("type", "MCQ").put("topic", "t" + i);
        }
        ((ObjectNode) tooMany.at("/modules/0/lessons/1")).putArray("plan");
        for (int i = 0; i < 30; i++) {
            ((com.fasterxml.jackson.databind.node.ArrayNode) tooMany.at("/modules/0/lessons/1/plan")).addObject().put("type", "MCQ").put("topic", "u" + i);
        }
        jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'ai.studio_course_max_activities'");
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", tooMany)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_TOO_LARGE"));
        // Bài tập không có chủ đề; dàn bài không có chương.
        ObjectNode noTopic = outline.deepCopy();
        ((ObjectNode) noTopic.at("/modules/0/lessons/0/plan/0")).put("topic", " ");
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", noTopic)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_INVALID"));
        ObjectNode noModules = outline.deepCopy();
        noModules.putArray("modules");
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", noModules)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_INVALID"));
        // Không có lần sinh nào được tạo: dàn bài vẫn dùng được.
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted());
    }

    @Test
    void anOutlineThatIsNotDoneCannotBeGeneratedFrom() throws Exception {
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("Animals", 1, 1, 1)).andExpect(status().isAccepted())).get("id").asText());
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", Map.of("title", "x", "modules", List.of()))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("JOB_NOT_READY"));
        // Job đang chạy cũng chặn yêu cầu AI thứ hai của trung tâm.
        postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("More", 1, 1, 1)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDIO_JOB_IN_PROGRESS"));
    }

    @Test
    void someFailedActivitiesAreSkippedAndReportedButTheRestBecomeACourse() throws Exception {
        UUID outlineJob = outlineDone(ownerA, "a", "Animals");
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline").deepCopy();
        // Fake báo lỗi cho chủ đề "fail".
        ((ObjectNode) outline.at("/modules/0/lessons/0/plan/0")).put("topic", "fail");
        UUID courseJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode job = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + courseJob).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.failed").value(1)));
        assertThat(job.at("/items/0/status").asText()).isEqualTo("FAILED");
        assertThat(job.at("/items/0/errorCode").asText()).isEqualTo("UPSTREAM_ERROR");
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + courseJob + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.activities").value(job.get("total").asInt() - 1));
    }

    // ── Soạn tiếp vào khoá đã có ──────────────────────────────────────────────

    /** Dàn bài soạn tiếp vào {@code course}, sinh bài rồi trả id job COURSE đã xong (chưa áp dụng). */
    private UUID appended(Map<String, Object> request) throws Exception {
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE"))).get("outline");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        return job;
    }

    @Test
    void theNextChaptersAreGeneratedIntoTheSameCourseAndTheAiKnowsWhatItAlreadyHas() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English 3 terms", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        Map<String, Object> request = outlineRequest("Term 2", 2, 1, 2);
        request.put("courseId", course);
        request.put("title", "Tên này bị bỏ qua");
        UUID job = appended(request);

        verify(gateway).generateOutline(any(), org.mockito.ArgumentMatchers.argThat(input -> input.instructions().contains("Unit 1 (Lesson 1)") && input.instructions().contains("English 3 terms")));
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.targetCourseId").value(course.toString()))
                .andExpect(jsonPath("$.targetModuleId").doesNotExist());
        for (int i = 0; i < 2; i++) {
            // Bấm hai lần không thêm hai lần.
            postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.courseId").value(course.toString()))
                    .andExpect(jsonPath("$.activities").value(4));
        }
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(jsonPath("$.title").value("English 3 terms")).andExpect(jsonPath("$.modules.length()").value(3))
                .andExpect(jsonPath("$.modules[0].title").value("Unit 1")).andExpect(jsonPath("$.modules[0].lessons[0].activities.length()").value(1))
                .andExpect(jsonPath("$.modules[1].title").value("Chương 1")).andExpect(jsonPath("$.modules[2].title").value("Chương 2"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses", Long.class)).isEqualTo(1);
    }

    @Test
    void lessonsAreAddedToAChosenChapterAndADeletedChapterDoesNotLoseThem() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English", List.of());
        UUID module = jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", UUID.class, course);
        Map<String, Object> request = outlineRequest("More", 1, 2, 1);
        request.put("courseId", course);
        request.put("moduleId", module);
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + appended(request) + "/apply", null).andExpect(status().isCreated());
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(jsonPath("$.modules.length()").value(1)).andExpect(jsonPath("$.modules[0].title").value("Unit 1"))
                .andExpect(jsonPath("$.modules[0].lessons.length()").value(3)).andExpect(jsonPath("$.modules[0].lessons[2].title").value("Bài 1.2"));

        UUID second = appended(request);
        send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/admin/courses/" + course + "/modules/" + module), ownerA, "a", null).andExpect(status().isOk());
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + second + "/apply", null).andExpect(status().isCreated());
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(jsonPath("$.modules.length()").value(1)).andExpect(jsonPath("$.modules[0].title").value("Unit 1"))
                .andExpect(jsonPath("$.modules[0].lessons.length()").value(2));
    }

    @Test
    void addedLessonsKeepTheChapterCheckLastAndASecondCheckGetsItsOwnName() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English", List.of());
        UUID module = jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", UUID.class, course);
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules/" + module + "/lessons", Map.of("title", "Chapter check: Unit 1", "kind", "EXAM", "timeLimitMinutes", 10))
                .andExpect(status().isCreated());
        jdbc.update("UPDATE lessons SET exam_role = 'CHECKPOINT' WHERE title = 'Chapter check: Unit 1'");
        Map<String, Object> request = outlineRequest("More", 1, 2, 1);
        request.put("courseId", course);
        request.put("moduleId", module);
        String titles = "SELECT title FROM lessons WHERE module_id = ? ORDER BY position";
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + appended(request) + "/apply", null).andExpect(status().isCreated());
        assertThat(jdbc.queryForList(titles, String.class, module)).containsExactly("Lesson 1", "Bài 1.1", "Bài 1.2", "Chapter check: Unit 1");

        // Phần thêm có bài kiểm tra riêng: nó đứng sau đúng phần nó ôn và không trùng tên bài kiểm tra cũ.
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline, "chapterExamQuestions", 1))
                .andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated());
        assertThat(jdbc.queryForList(titles, String.class, module)).containsExactly("Lesson 1", "Bài 1.1", "Bài 1.2", "Chapter check: Unit 1", "Bài 1.1", "Bài 1.2", "Chapter check: Unit 1 (2)");
    }

    @Test
    void newChaptersGoBeforeAChapterThatOnlyHoldsTheCertificateExam() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English", List.of());
        UUID last = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules", Map.of("title", "Thi cuối khoá"))).at("/modules/1/id").asText());
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules/" + last + "/lessons", Map.of("title", "Đề", "kind", "EXAM", "timeLimitMinutes", 30)).andExpect(status().isCreated());
        jdbc.update("UPDATE lessons SET exam_role = 'CERT' WHERE module_id = ?", last);
        Map<String, Object> request = outlineRequest("Next", 2, 1, 1);
        request.put("courseId", course);
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + appended(request) + "/apply", null).andExpect(status().isCreated());
        assertThat(jdbc.queryForList("SELECT title FROM course_modules WHERE course_id = ? ORDER BY position", String.class, course)).containsExactly("Unit 1", "Chương 1", "Chương 2", "Thi cuối khoá");
    }

    @Test
    void appendingIsRefusedBeforePayingForOtherCentersCoursesUnknownChaptersAndFullCourses() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English", List.of());
        UUID module = jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", UUID.class, course);
        Map<String, Object> request = outlineRequest("Next", 2, 1, 1);
        request.put("courseId", course);
        postAs(ownerB, "b", "/api/admin/ai/course/outline", request).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        // Vào một chương có sẵn thì quy mô phải đúng một chương; chương lạ là 404.
        request.put("moduleId", module);
        postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        request.put("moduleId", UUID.randomUUID());
        postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MODULE_NOT_FOUND"));
        request.remove("moduleId");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'content.max_modules_per_course'");
        try {
            postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MODULE_LIMIT"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'content.max_modules_per_course'");
        }
        jdbc.update("UPDATE courses SET archived_at = now() WHERE id = ?", course);
        postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ARCHIVED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
        verify(gateway, never()).generateOutline(any(), any());
    }

    @Test
    void aLongNoteStillFitsWhenTheListOfWhatTheCourseHasIsShort() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English", List.of());
        Map<String, Object> request = outlineRequest("Next", 1, 1, 1);
        request.put("courseId", course);
        request.put("instructions", "a".repeat(1990));
        JsonNode refused = body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_NOTES_TOO_LONG")));
        assertThat(refused.at("/details/max").asInt()).isBetween(1600, 1999);
        request.put("instructions", "a".repeat(1500));
        postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted());
        processor.runOnce();
        verify(gateway).generateOutline(any(), org.mockito.ArgumentMatchers.argThat(input -> input.instructions().length() <= 2000 && input.instructions().contains("Unit 1 (Lesson 1)")
                && input.instructions().contains("a".repeat(1500))));
    }

    // ── ai-service khởi động lại giữa chừng ───────────────────────────────────

    private static final AiGatewayException GONE = AiGatewayException.unavailable("Giả lập ai-service khởi động lại", null);

    /** Job tạo khoá {@code activities} bài đang chờ chạy. */
    private UUID courseJob(int activities) throws Exception {
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("Animals", 1, 2, activities / 2)).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted())).get("id").asText());
        org.mockito.Mockito.clearInvocations(gateway);
        return job;
    }

    /** Bỏ thời gian chờ giữa hai lượt của job rồi chạy lượt kế. */
    private void nextRun(UUID job) {
        jdbc.update("UPDATE ai_studio_jobs SET next_attempt_at = now() WHERE id = ?", job);
        processor.runOnce();
    }

    @Test
    void aRestartOfTheAiServiceLosesNoActivity() throws Exception {
        UUID job = courseJob(6);
        // Bài 0 xong, bài 1 gọi lại 4 lần mới được.
        org.mockito.Mockito.doCallRealMethod().doThrow(GONE).doThrow(GONE).doThrow(GONE).doThrow(GONE).doCallRealMethod().when(gateway).generateActivity(any(), any());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(6)).andExpect(jsonPath("$.failed").value(0));
        verify(gateway, org.mockito.Mockito.times(10)).generateActivity(any(), any());
    }

    @Test
    void aLongOutageStopsTheRunAndTheNextOneWritesWhatIsLeftButNotWhatCannotBeWritten() throws Exception {
        UUID job = courseJob(6);
        // Bài 0 xong, bài 1 không soạn được (lỗi của bài), từ bài 2 thì ai-service biến mất.
        org.mockito.Mockito.doCallRealMethod().doThrow(new AiGatewayException("INVALID_REQUEST", "x")).doThrow(GONE).when(gateway).generateActivity(any(), any());
        processor.runOnce();
        // 2 bài đầu, rồi 3 bài mỗi bài 5 lần gọi; bài 5 không gọi.
        verify(gateway, org.mockito.Mockito.times(2 + 3 * 5)).generateActivity(any(), any());
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.done").value(1))
                .andExpect(jsonPath("$.items[1].status").value("FAILED")).andExpect(jsonPath("$.items[2].status").value("PENDING"));

        org.mockito.Mockito.clearInvocations(gateway);
        org.mockito.Mockito.doCallRealMethod().when(gateway).generateActivity(any(), any());
        nextRun(job);
        verify(gateway, org.mockito.Mockito.times(4)).generateActivity(any(), any());
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(5)).andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.items[1].errorCode").value("INVALID_REQUEST"));
    }

    @Test
    void anOutageLongerThanTheJobKeepsWhatIsDoneAndSaysWhyTheRestIsMissing() throws Exception {
        UUID job = courseJob(4);
        org.mockito.Mockito.doCallRealMethod().doThrow(GONE).when(gateway).generateActivity(any(), any());
        processor.runOnce();
        nextRun(job);
        nextRun(job);
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(1)).andExpect(jsonPath("$.failed").value(3))
                .andExpect(jsonPath("$.items[3].errorCode").value("UPSTREAM_ERROR")).andExpect(jsonPath("$.items[3].retryable").value(true));

        // Lượt giáo viên bấm soạn lại mà ai-service vẫn vắng: không mất lượt soạn lại nào.
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/retry", Map.of("items", List.of(1))).andExpect(status().isAccepted());
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT (result->'items'->1->>'retries')::int FROM ai_studio_jobs WHERE id = ?", Integer.class, job)).isZero();
        org.mockito.Mockito.doCallRealMethod().when(gateway).generateActivity(any(), any());
        nextRun(job);
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(2)).andExpect(jsonPath("$.failed").value(2))
                .andExpect(jsonPath("$.items[1].status").value("DONE")).andExpect(jsonPath("$.items[2].status").value("FAILED"));
    }

    @Test
    void stoppingTheJobWhileItWaitsForTheAiServiceStopsTheCalls() throws Exception {
        UUID job = courseJob(4);
        org.mockito.Mockito.doAnswer(call -> {
            postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/cancel", null).andExpect(status().isNoContent());
            throw GONE;
        }).when(gateway).generateActivity(any(), any());
        processor.runOnce();
        verify(gateway, org.mockito.Mockito.times(1)).generateActivity(any(), any());
    }

    @Test
    void aNewEnglishCourseIsOutlinedInEnglishFromAVietnameseSource() throws Exception {
        Map<String, Object> request = outlineRequest("Con vật", 1, 1, 1);
        request.put("subject", "LANGUAGE");
        request.put("sourceText", "Từ vựng: giraffe là hươu cao cổ. Học sinh nghe rồi nhắc lại từng từ theo cô giáo.");
        postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT params->>'contentLanguage' FROM ai_studio_jobs", String.class)).isEqualTo("en");
    }

    // ── Sinh lại bài lỗi ──────────────────────────────────────────────────────

    /** Job tạo khoá 4 bài đã xong, bài 0 và 1 lỗi (cổng AI hỏng ở hai lời gọi đầu), có chữ nguồn. */
    private UUID jobWithTwoFailures() throws Exception {
        Map<String, Object> request = outlineRequest("Animals", 1, 2, 2);
        request.put("sourceText", "Cats like milk.");
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted())).get("id").asText());
        AiGatewayException down = new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        org.mockito.Mockito.doThrow(down).doThrow(down).doCallRealMethod().when(gateway).generateActivity(any(), any());
        processor.runOnce();
        org.mockito.Mockito.clearInvocations(gateway);
        return job;
    }

    private String source(UUID job) {
        return jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs WHERE id = ?", String.class, job);
    }

    @Test
    void failedActivitiesAreWrittenAgainOneByOneOrAllWithoutTouchingTheOthersOrTheQuota() throws Exception {
        UUID job = jobWithTwoFailures();
        String path = "/api/admin/ai/jobs/" + job + "/retry";
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.failed").value(2)).andExpect(jsonPath("$.items[0].retryable").value(true))
                .andExpect(jsonPath("$.items[2].retryable").value(false));
        assertThat(source(job)).as("còn bài lỗi thì giữ nguồn").contains("Cats like milk");
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.studio_course_jobs_per_day'");
        postAs(ownerB, "b", path, Map.of()).andExpect(status().isNotFound());

        postAs(ownerA, "a", path, Map.of("items", List.of(1))).andExpect(status().isAccepted());
        postAs(ownerA, "a", path, Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOB_NOT_READY"));
        processor.runOnce();
        verify(gateway, org.mockito.Mockito.times(1)).generateActivity(any(), org.mockito.ArgumentMatchers.argThat(input -> input.sourceText().contains("Cats like milk")));
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.items[0].status").value("FAILED")).andExpect(jsonPath("$.items[1].status").value("DONE"));

        postAs(ownerA, "a", path, Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.failed").value(0)).andExpect(jsonPath("$.done").value(4));
        assertThat(source(job)).as("hết bài lỗi thì xoá nguồn").isNull();
        postAs(ownerA, "a", path, Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETRY_NOT_AVAILABLE"));
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(4)).andExpect(jsonPath("$.skipped").value(0));
    }

    @Test
    void aCourseActivityOutsideItsSourceIsRewrittenWithASuggestedTopicWhichBecomesItsTitleUntilItIsWritten() throws Exception {
        UUID job = jobWithTwoFailures();
        jdbc.update("UPDATE ai_studio_jobs SET result = jsonb_set(jsonb_set(result, '{items,0,errorReason}', '\"TOPIC_NOT_IN_SOURCE\"'), '{items,0,suggestedTopics}', '[\"Milk\"]') WHERE id = ?", job);
        String path = "/api/admin/ai/jobs/" + job + "/retry";
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.items[0].errorReason").value("TOPIC_NOT_IN_SOURCE"))
                .andExpect(jsonPath("$.items[0].suggestedTopics[0]").value("Milk")).andExpect(jsonPath("$.items[0].retryTypes").isEmpty());
        // "Soạn lại mọi bài lỗi" chỉ làm bài còn lại.
        postAs(ownerA, "a", path, Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        verify(gateway, org.mockito.Mockito.times(1)).generateActivity(any(), any());
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.failed").value(1)).andExpect(jsonPath("$.items[0].errorReason").value("TOPIC_NOT_IN_SOURCE"));

        org.mockito.Mockito.clearInvocations(gateway);
        postAs(ownerA, "a", path, Map.of("items", List.of(0), "topics", Map.of("0", "Milk"))).andExpect(status().isAccepted());
        processor.runOnce();
        verify(gateway).generateActivity(any(), org.mockito.ArgumentMatchers.argThat(input -> "Milk".equals(input.topic())));
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.done").value(4)).andExpect(jsonPath("$.items[0].errorReason").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void stoppingARetryKeepsTheActivitiesAlreadyWritten() throws Exception {
        UUID job = jobWithTwoFailures();
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/retry", Map.of()).andExpect(status().isAccepted());
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/cancel", null).andExpect(status().isNoContent());
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(2)).andExpect(jsonPath("$.failed").value(2))
                .andExpect(jsonPath("$.items[0].status").value("FAILED")).andExpect(jsonPath("$.items[0].errorCode").value("RETRY_STOPPED")).andExpect(jsonPath("$.items[0].retryable").value(true));
        // Dừng trước khi AI được gọi thì không mất lượt soạn lại.
        for (int i = 0; i < 3; i++) {
            postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/retry", Map.of()).andExpect(status().isAccepted());
            postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/cancel", null).andExpect(status().isNoContent());
        }
        // Bài còn dở của lượt bị dừng không chạy ké lượt sau: chỉ bài được chọn mới gọi AI.
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/retry", Map.of("items", List.of(1))).andExpect(status().isAccepted());
        processor.runOnce();
        verify(gateway, org.mockito.Mockito.times(1)).generateActivity(any(), any());
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.done").value(3)).andExpect(jsonPath("$.items[0].status").value("FAILED"));
        // Worker chết giữa lượt sinh lại, quá số lần: cũng về DONE, không thành FAILED.
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/retry", Map.of()).andExpect(status().isAccepted());
        jdbc.update("UPDATE ai_studio_jobs SET status = 'RUNNING', attempts = (result->>'attemptBase')::int + 3, locked_until = now() - interval '1 minute' WHERE id = ?", job);
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(3));
    }

    @Test
    void aFailedActivityCanBeRetriedThreeTimesAndNeverAfterTheCourseExistsOrItsSourceIsGone() throws Exception {
        UUID job = jobWithTwoFailures();
        String path = "/api/admin/ai/jobs/" + job + "/retry";
        org.mockito.Mockito.doThrow(new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi")).when(gateway).generateActivity(any(), any());
        for (int i = 0; i < 3; i++) {
            postAs(ownerA, "a", path, Map.of("items", List.of(0))).andExpect(status().isAccepted());
            processor.runOnce();
        }
        postAs(ownerA, "a", path, Map.of("items", List.of(0))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETRY_NOT_AVAILABLE"));
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.items[0].retryable").value(false)).andExpect(jsonPath("$.items[1].retryable").value(true));

        String kept = source(job);
        jdbc.update("UPDATE ai_studio_jobs SET source_text = NULL WHERE id = ?", job);
        postAs(ownerA, "a", path, Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETRY_NOT_AVAILABLE"));
        jdbc.update("UPDATE ai_studio_jobs SET source_text = ? WHERE id = ?", kept, job);
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.skipped").value(2));
        assertThat(source(job)).isNull();
        postAs(ownerA, "a", path, Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETRY_NOT_AVAILABLE"));
    }

    @Test
    void aFailedActivityOfACourseIsWrittenAgainAsAnotherTypeAndLandsInTheCourse() throws Exception {
        UUID job = jobWithTwoFailures();
        String path = "/api/admin/ai/jobs/" + job + "/retry";
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.items[0].retryTypes").value(org.hamcrest.Matchers.hasItems("ORDER", "FLASHCARD", "WRITING")))
                .andExpect(jsonPath("$.items[2].retryTypes").isEmpty());
        postAs(ownerA, "a", path, Map.of("items", List.of(0), "types", Map.of("0", "NOPE"))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));

        // Đổi dạng không đặt lại số lần soạn lại: đổi qua đổi lại không gọi AI miễn phí mãi.
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_item_retries'");
        postAs(ownerA, "a", path, Map.of("items", List.of(0), "types", Map.of("0", "FLASHCARD"))).andExpect(status().isAccepted());
        org.mockito.Mockito.doThrow(new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi")).doCallRealMethod().when(gateway).generateActivity(any(), any());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.items[0].type").value("FLASHCARD")).andExpect(jsonPath("$.items[0].retryable").value(false));
        postAs(ownerA, "a", path, Map.of("items", List.of(0), "types", Map.of("0", "ORDER"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETRY_NOT_AVAILABLE"));

        postAs(ownerA, "a", path, Map.of("types", Map.of("1", "ORDER"))).andExpect(status().isAccepted());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.items[1].type").value("ORDER")).andExpect(jsonPath("$.items[1].status").value("DONE"));
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(3)).andExpect(jsonPath("$.skipped").value(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities WHERE type = 'ORDER'", Integer.class)).isPositive();
    }

    // ── Dịch khoá ─────────────────────────────────────────────────────────────

    @Test
    void aCourseTranslatesIntoOneOfTheFourNewLanguagesWithItsSourceLanguage() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1",
                List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        String source = jdbc.queryForObject("SELECT teaching_language FROM courses WHERE id = ?", String.class, course);
        JsonNode queued = body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "zh")).andExpect(status().isAccepted()));
        processor.runOnce();
        verify(gateway).translateActivity(any(), org.mockito.ArgumentMatchers.eq("zh"), org.mockito.ArgumentMatchers.eq(source), any(), any(), any());
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + queued.get("id").asText() + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(1));
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/texts/zh").andExpect(status().isOk()).andExpect(jsonPath("$.title").value("[zh] English A1"));
    }

    @Test
    void translatingAddsALanguageToTheSameCourseAndUntranslatableActivitiesKeepTheirOriginal() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(
                activity("MCQ", "Animals quiz", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Which is a cat?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Dog\",\"correct\":false}],\"multiple\":false}", true),
                activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false),
                activity("NUMERIC", "Sum", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"1 + 1\"}],\"answer\":2,\"tolerance\":0}", false),
                activity("CODE_GRID", "Robot", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Giúp Robot nhặt xu rồi về đích.\"}],\"rows\":[\">o*\"],\"allowedBlocks\":[\"FORWARD\",\"PICK\",\"REPEAT\"],\"maxBlocks\":6,\"starBlocks\":3,"
                        + "\"sampleSolution\":[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"b\",\"type\":\"PICK\"},{\"id\":\"c\",\"type\":\"FORWARD\"}]}", false)));
        JsonNode queued = body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.kind").value("TRANSLATE")).andExpect(jsonPath("$.total").value(4)).andExpect(jsonPath("$.sourceCourseId").value(course.toString()))
                .andExpect(jsonPath("$.targetLanguage").value("vi")));
        UUID job = UUID.fromString(queued.get("id").asText());
        processor.runOnce();
        JsonNode done = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(4)).andExpect(jsonPath("$.failed").value(0)));
        assertThat(done.at("/items/0/status").asText()).isEqualTo("DONE");
        assertThat(done.at("/items/2/status").asText()).as("NUMERIC dịch được từ 3/12").isEqualTo("DONE");
        assertThat(done.at("/items/3/status").asText()).as("CODE_GRID chưa dịch được: giữ nguyên").isEqualTo("KEPT");
        // Chỉ chữ được gửi sang AI một lần cho mỗi bài dịch được.
        verify(gateway, org.mockito.Mockito.times(3)).translateActivity(any(), org.mockito.ArgumentMatchers.eq("vi"), any(), any(), any(), any());

        // Dịch là THÊM ngôn ngữ vào chính khoá (V83): không có khoá mới, bản dịch nằm ở activity_texts.
        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(3))
                .andExpect(jsonPath("$.skipped").value(1)).andExpect(jsonPath("$.titles").value(3)));
        // Cùng lượt dịch: tên khoá, tên chương, tên bài học (khoá không có mô tả).
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/texts/vi").andExpect(jsonPath("$.title").value("[vi] English A1")).andExpect(jsonPath("$.modules[0].title").value("[vi] Unit 1"))
                .andExpect(jsonPath("$.lessons[0].title").value("[vi] Lesson 1"));
        assertThat(UUID.fromString(applied.get("courseId").asText())).isEqualTo(course);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = (SELECT center_id FROM courses WHERE id = ?)", Long.class, course)).as("không tạo khoá mới").isEqualTo(1);
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(jsonPath("$.teachingLanguage").value("en")).andExpect(jsonPath("$.languages[0]").value("en")).andExpect(jsonPath("$.languages[1]").value("vi"))
                .andExpect(jsonPath("$.modules[0].lessons[0].activities.length()").value(4));
        assertThat(jdbc.queryForList("SELECT t.title FROM activity_texts t JOIN activities a ON a.id = t.activity_id WHERE a.course_id = ? AND t.lang = 'vi' ORDER BY a.position", String.class, course))
                .containsExactly("[vi] Animals quiz", "[vi] Words", "[vi] Sum");
        assertThat(jdbc.queryForList("SELECT source FROM activity_texts", String.class)).containsOnly("AI");
        // Bài gốc không đổi; Auto-Hint là của bài gốc.
        assertThat(jdbc.queryForList("SELECT title FROM activities WHERE course_id = ? ORDER BY position", String.class, course)).containsExactly("Animals quiz", "Words", "Sum", "Robot");
        assertThat(jdbc.queryForList("SELECT hint_enabled FROM activities WHERE course_id = ? ORDER BY position", Boolean.class, course)).containsExactly(true, false, false, false);
        assertThat(jdbc.queryForObject("SELECT teaching_language FROM courses WHERE id = ?", String.class, course)).isEqualTo("en");
        // Bấm lại: cùng kết quả, không ghi hai lần.
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(jsonPath("$.courseId").value(course.toString()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_texts", Long.class)).isEqualTo(3);
    }

    // ── Dịch ba loại bài dự án (K9b): CHỈ hướng dẫn ───────────────────────────

    private static final String JR = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho chú mèo đi tới ngôi nhà.\"}],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1},\"explanation\":\"Dùng khối cờ xanh.\"}";
    private static final String STAGE = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm Sprite1 nói xin chào.\"}],\"rubric\":{\"requiredSprites\":[\"Mèo\"],\"requiredOpcodes\":[\"looks_say\"],\"requiredEvents\":[\"event_whenflagclicked\"],\"minBlocks\":2},\"explanation\":\"Khối Nói.\"}";
    private static final String APP = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm nút Bấm đổi chữ.\"}],"
            + "\"design\":{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm vào đây\"}}]},"
            + "\"blocks\":[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Button1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"Đã bấm\"}}]}],"
            + "\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":1},\"explanation\":\"Khối đặt thuộc tính.\"}";

    private UUID projectCourse() throws Exception {
        return courseWithActivities(ownerA, "a", "Lập trình", List.of(activity("BLOCK_JR", "Mèo đi", JR, false), activity("BLOCK_STAGE", "Xin chào", STAGE, false), activity("APP_BUILDER", "Nút bấm", APP, false)));
    }

    @Test
    void projectActivitiesAreTranslatedByInstructionsOnlyAndTheSampleProjectNeverLeavesTheServer() throws Exception {
        UUID course = projectCourse();
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.total").value(3))).get("id").asText());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(3)).andExpect(jsonPath("$.failed").value(0));
        // Thứ duy nhất gửi AI: prompt và explanation (không dự án mẫu, rubric, media, id).
        org.mockito.ArgumentCaptor<JsonNode> sent = org.mockito.ArgumentCaptor.forClass(JsonNode.class);
        verify(gateway, org.mockito.Mockito.times(3)).translateActivity(any(), org.mockito.ArgumentMatchers.eq("vi"), any(), any(), any(), sent.capture());
        for (JsonNode content : sent.getAllValues()) {
            List<String> fields = new ArrayList<>();
            content.fieldNames().forEachRemaining(fields::add);
            assertThat(fields).as("trường gửi AI").containsExactlyInAnyOrder("prompt", "explanation");
        }
        assertThat(sent.getAllValues().toString()).doesNotContain("Bấm vào đây").doesNotContain("Mèo\"").doesNotContain("onflag");

        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(3)).andExpect(jsonPath("$.skipped").value(0));
        // Chữ hướng dẫn đã dịch (fake thêm tiền tố), mọi thứ khác giống hệt bài gốc.
        assertThat(jdbc.queryForList("SELECT t.content->'prompt'->0->>'markdown' FROM activity_texts t JOIN activities a ON a.id = t.activity_id WHERE a.course_id = ? AND t.lang = 'vi' ORDER BY a.position", String.class, course))
                .containsExactly("[vi] Cho chú mèo đi tới ngôi nhà.", "[vi] Làm Sprite1 nói xin chào.", "[vi] Làm nút Bấm đổi chữ.");
        assertThat(jdbc.queryForList("SELECT t.content->>'explanation' FROM activity_texts t JOIN activities a ON a.id = t.activity_id WHERE a.course_id = ? AND t.lang = 'vi' ORDER BY a.position", String.class, course))
                .containsExactly("[vi] Dùng khối cờ xanh.", "[vi] Khối Nói.", "[vi] Khối đặt thuộc tính.");
        assertThat(jdbc.queryForList("SELECT (t.content - 'prompt' - 'explanation') = (a.content - 'prompt' - 'explanation') FROM activity_texts t JOIN activities a ON a.id = t.activity_id WHERE a.course_id = ?", Boolean.class, course))
                .as("dự án mẫu, rubric, id: không đổi").containsExactly(true, true, true);
        assertThat(jdbc.queryForList("SELECT follows_base FROM activity_texts", Boolean.class)).containsOnly(true);
    }

    @Test
    void anAiAnswerThatTouchesTheSampleProjectTheRubricOrThePromptShapeChangesNothingOrIsRefused() throws Exception {
        UUID course = projectCourse();
        // AI độc hại: kèm design và rubric mới ở Xưởng App; đổi số khối đề ở Sân khấu Bé.
        org.mockito.Mockito.doAnswer(call -> {
            ObjectNode hostile = (ObjectNode) json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm nút nói xin chào.\"}],\"explanation\":\"Set a property.\","
                    + "\"design\":{\"components\":[{\"id\":\"Evil1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Call 0912345678\"}}]},\"rubric\":{\"requiredComponents\":[],\"requiredEvents\":[],\"minBlocks\":0},\"blocks\":[]}");
            return new AiGateway.GeneratedActivity("APP_BUILDER", "Button", null, null, hostile);
        }).when(gateway).translateActivity(any(), any(), any(), org.mockito.ArgumentMatchers.eq("APP_BUILDER"), any(), any());
        org.mockito.Mockito.doAnswer(call -> new AiGateway.GeneratedActivity("BLOCK_JR", "Cat", null, null,
                json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Một\"},{\"type\":\"TEXT\",\"markdown\":\"Hai\"}],\"explanation\":\"x\"}")))
                .when(gateway).translateActivity(any(), any(), any(), org.mockito.ArgumentMatchers.eq("BLOCK_JR"), any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode done = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")));
        assertThat(done.at("/items/0/status").asText()).as("đề lệch số khối bị từ chối").isEqualTo("FAILED");
        assertThat(done.at("/items/0/errorCode").asText()).isEqualTo("INVALID_OUTPUT");
        assertThat(done.at("/items/2/status").asText()).isEqualTo("DONE");
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(2));
        UUID app = jdbc.queryForObject("SELECT id FROM activities WHERE course_id = ? AND type = 'APP_BUILDER'", UUID.class, course);
        assertThat(jdbc.queryForObject("SELECT content->'prompt'->0->>'markdown' FROM activity_texts WHERE activity_id = ?", String.class, app)).isEqualTo("Làm nút nói xin chào.");
        assertThat(jdbc.queryForObject("SELECT (t.content - 'prompt' - 'explanation') = (a.content - 'prompt' - 'explanation') FROM activity_texts t JOIN activities a ON a.id = t.activity_id WHERE a.id = ?", Boolean.class, app))
                .as("design, blocks, rubric lấy từ bài gốc, không từ AI").isTrue();
        assertThat(jdbc.queryForObject("SELECT t.content::text FROM activity_texts t WHERE t.activity_id = ?", String.class, app)).doesNotContain("Evil1").doesNotContain("0912345678");
    }

    @Test
    void aProjectTranslationKeepsFollowingTheBaseProjectAndGoesStaleWhenThePromptShapeChanges() throws Exception {
        UUID course = projectCourse();
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated());
        UUID app = jdbc.queryForObject("SELECT id FROM activities WHERE course_id = ? AND type = 'APP_BUILDER'", UUID.class, course);
        // Giáo viên đổi chữ nút trong dự án mẫu và một tiêu chí: bản dịch đi theo (không giữ bản chụp cũ của dự án).
        String edited = APP.replace("Bấm vào đây", "Nhấn").replace("\"minBlocks\":1", "\"minBlocks\":2");
        putActivity(app, course, "APP_BUILDER", "Nút bấm", edited);
        assertThat(jdbc.queryForObject("SELECT content->'design'->'components'->0->'props'->>'Text' FROM activity_texts WHERE activity_id = ?", String.class, app)).isEqualTo("Nhấn");
        assertThat(jdbc.queryForObject("SELECT (content->'rubric'->>'minBlocks')::int FROM activity_texts WHERE activity_id = ?", Integer.class, app)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT content->'prompt'->0->>'markdown' FROM activity_texts WHERE activity_id = ?", String.class, app)).isEqualTo("[vi] Làm nút Bấm đổi chữ.");
        assertThat(jdbc.queryForObject("SELECT stale FROM activity_texts WHERE activity_id = ?", Boolean.class, app)).isFalse();
        // Thêm một khối vào đề: không ghép được từng khối, bản dịch bị đánh stale (không phát) và đề gốc được giữ.
        putActivity(app, course, "APP_BUILDER", "Nút bấm", edited.replace("\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm nút Bấm đổi chữ.\"}]",
                "\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm nút Bấm đổi chữ.\"},{\"type\":\"TEXT\",\"markdown\":\"Thêm một bước.\"}]"));
        assertThat(jdbc.queryForObject("SELECT stale FROM activity_texts WHERE activity_id = ?", Boolean.class, app)).isTrue();
        assertThat(jdbc.queryForObject("SELECT jsonb_array_length(content->'prompt') FROM activity_texts WHERE activity_id = ?", Integer.class, app)).isEqualTo(2);
    }

    private void putActivity(UUID activity, UUID course, String type, String title, String content) throws Exception {
        mvc.perform(put("/api/admin/courses/" + course + "/activities/" + activity).header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("type", type, "title", title, "content", json.readTree(content))))).andExpect(status().isOk());
    }

    @Test
    void anOutlineOfAChosenSubjectBecomesACourseOfThatSubjectWithItsWorld() throws Exception {
        Map<String, Object> request = outlineRequest("Robots", 1, 1, 1);
        request.put("subject", "CODING");
        request.put("activityTypes", List.of("MCQ"));
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE")));
        UUID courseJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline.get("outline"))).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        UUID course = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + courseJob + "/apply", null).andExpect(status().isCreated())).get("courseId").asText());
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(jsonPath("$.subject").value("CODING")).andExpect(jsonPath("$.world").value("robot"));
    }

    @Test
    void aLanguageCourseTranslatesOnlyTheInstructionsAndItsLearnerTextKeepsFollowingTheBaseActivity() throws Exception {
        String mcq = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Which is a cat?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Dog\",\"correct\":false}],\"multiple\":false,\"explanation\":\"A cat meows.\"}";
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("MCQ", "Animals quiz", mcq, false)));
        jdbc.update("UPDATE courses SET subject = 'LANGUAGE' WHERE id = ?", course);
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(1));
        assertThat(jdbc.queryForObject("SELECT follows_base FROM activity_texts", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT content->'options'->0->>'text' FROM activity_texts", String.class)).as("chữ em học giữ nguyên bản gốc").isEqualTo("Cat");

        // Sửa chữ của bài gốc: bản ngôn ngữ đi theo, không giữ chữ cũ.
        UUID activity = jdbc.queryForObject("SELECT id FROM activities WHERE course_id = ?", UUID.class, course);
        MockHttpServletRequestBuilder edit = put("/api/admin/courses/" + course + "/activities/" + activity).header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("type", "MCQ", "title", "Animals quiz", "content", json.readTree(mcq.replace("Which is a cat?", "Pick the cat")))));
        mvc.perform(edit).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT content->'prompt'->0->>'markdown' FROM activity_texts", String.class)).isEqualTo("Pick the cat");
        assertThat(jdbc.queryForObject("SELECT stale FROM activity_texts", Boolean.class)).isFalse();
    }

    @Test
    void aTranslateJobCreatedBeforeTranslationsWentIntoTheCourseCannotBeAppliedEmpty() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        jdbc.update("UPDATE ai_studio_jobs SET result = jsonb_set(result, '{items,0}', (result->'items'->0) - 'activityId') WHERE id = ?", job);
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRANSLATE_JOB_OUTDATED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_texts", Long.class)).isZero();
    }

    @Test
    void theTranslateJobAlsoTranslatesTheTitlesTheTeacherHasNotTranslatedAndNeverOverwritesOne() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/admin/courses/" + course), ownerA, "a", Map.of("title", "English A1", "description", "Mô tả khoá")).andExpect(status().isOk());
        JsonNode tree = body(getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(status().isOk()));
        UUID module = UUID.fromString(tree.at("/modules/0/id").asText());
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/languages", Map.of("language", "vi")).andExpect(status().isCreated());
        // Giáo viên tự dịch tên khoá và tên bài học; còn trống: mô tả và tên chương.
        send(put("/api/admin/courses/" + course + "/texts/vi"), ownerA, "a", Map.of("title", "Tên khoá tay", "lessons", List.of(Map.of("id", lesson, "title", "Bài tay")))).andExpect(status().isOk());

        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.titles").value(2)).andExpect(jsonPath("$.titlesDone").value(0))).get("id").asText());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.titles").value(2)).andExpect(jsonPath("$.titlesDone").value(2));
        // Chỉ ô còn trống được gửi AI, cùng một lượt.
        verify(gateway).translateTexts(any(), org.mockito.ArgumentMatchers.eq("vi"),
                org.mockito.ArgumentMatchers.argThat(items -> items.stream().map(AiGateway.TextItem::key).toList().equals(List.of("description", "m:" + module))));
        // Trong lúc AI chạy, giáo viên dịch tay tên chương: áp dụng không ghi đè ô đó.
        send(put("/api/admin/courses/" + course + "/texts/vi"), ownerA, "a", Map.of("title", "Tên khoá tay", "modules", List.of(Map.of("id", module, "title", "Chương tay")),
                "lessons", List.of(Map.of("id", lesson, "title", "Bài tay")))).andExpect(status().isOk());

        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(1)).andExpect(jsonPath("$.titles").value(1));
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/texts/vi").andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Tên khoá tay")).andExpect(jsonPath("$.description").value("[vi] Mô tả khoá"))
                .andExpect(jsonPath("$.modules[0].title").value("Chương tay")).andExpect(jsonPath("$.lessons[0].title").value("Bài tay"));
        // Bấm lại: cùng kết quả.
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(jsonPath("$.titles").value(1));
    }

    @Test
    void titlesAreTranslatedInChunksAndAFailingChunkLeavesOnlyItsTitlesEmpty() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        JsonNode tree = body(getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(status().isOk()));
        UUID module = UUID.fromString(tree.at("/modules/0/id").asText());
        for (int i = 2; i <= 45; i++) {
            postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules/" + module + "/lessons", Map.of("title", i == 45 ? "will fail here" : "Lesson " + i, "kind", "STANDARD")).andExpect(status().isCreated());
        }
        // Ngôn ngữ mới: mọi ô. 1 tên khoá + 1 chương + 45 bài = 47 ô; lượt thứ hai (ô 41 trở đi) lỗi: 40 ô được dịch, job vẫn xong.
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.titles").value(47))).get("id").asText());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(1)).andExpect(jsonPath("$.titlesDone").value(40));
        verify(gateway, org.mockito.Mockito.times(2)).translateTexts(any(), any(), any());

        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.titles").value(40));
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/texts/vi").andExpect(jsonPath("$.title").value("[vi] English A1")).andExpect(jsonPath("$.modules[0].title").value("[vi] Unit 1"))
                .andExpect(jsonPath("$.lessons[37].title").value("[vi] Lesson 38")).andExpect(jsonPath("$.lessons[38].title").doesNotExist());
    }

    // ── Dịch lời mở đầu và giới thiệu khoá ────────────────────────────────────

    private static final String CERT_BODY = "Học đủ {lessonsTotal} bài";

    /** Khoá có lời mở đầu 2 khung, bốn danh sách giới thiệu và chủ đề chặng: 3 tên + 2 khung + 10 ô danh sách + 2 ô chặng = 17 ô. */
    private UUID courseWithIntroduction() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/admin/courses/" + course), ownerA, "a",
                Map.of("title", "English A1", "intro", List.of(Map.of("say", "Hello there"), Map.of("say", "Let us begin")))).andExpect(status().isOk());
        saveOverview(course, "en", List.of(item("Explorer", "Sees the world")), List.of(item("Speaking", "Says animal names"), item("Listening", "Hears animal names")),
                List.of(item("Finish", CERT_BODY)), List.of(item("Reports", "Weekly report")), "Animals around us", "Names ten animals");
        return course;
    }

    private static Map<String, String> item(String title, String body) {
        return Map.of("title", title, "body", body);
    }

    private void saveOverview(UUID course, String language, List<?> badges, List<?> skills, List<?> certificate, List<?> parentTools, String theme, String outcome) throws Exception {
        UUID module = moduleOf(course);
        Map<String, Object> stage = new LinkedHashMap<>();
        stage.put("id", module);
        stage.put("theme", theme);
        stage.put("outcome", outcome);
        send(put("/api/admin/courses/" + course + "/overview?language=" + language), ownerA, "a",
                Map.of("badges", badges, "skills", skills, "certificate", certificate, "parentTools", parentTools, "stages", List.of(stage))).andExpect(status().isOk());
    }

    private UUID moduleOf(UUID course) {
        return jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", UUID.class, course);
    }

    private UUID requestTranslate(UUID course, int titles) throws Exception {
        return UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.titles").value(titles))).get("id").asText());
    }

    private ResultActions applyJob(UUID job) throws Exception {
        return postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated());
    }

    private JsonNode viTexts(UUID course) throws Exception {
        return body(getAs(ownerA, "a", "/api/admin/courses/" + course + "/texts/vi").andExpect(status().isOk()));
    }

    private JsonNode viOverview(UUID course) throws Exception {
        return body(getAs(ownerA, "a", "/api/admin/courses/" + course + "/overview?language=vi").andExpect(status().isOk()));
    }

    /** Bản dịch giả như {@code FakeAiGateway}, trừ các ô trong {@code replaced} (null là AI không trả ô đó). */
    private void answerTranslations(Map<String, String> replaced) {
        org.mockito.Mockito.doAnswer(call -> {
            List<AiGateway.TextItem> items = call.getArgument(2);
            return items.stream()
                    .filter(i -> !replaced.containsKey(i.key()) || replaced.get(i.key()) != null)
                    .map(i -> new AiGateway.TranslatedText(i.key(), replaced.containsKey(i.key()) ? replaced.get(i.key()) : "[vi] " + i.text()))
                    .toList();
        }).when(gateway).translateTexts(any(), any(), any());
    }

    @Test
    void aNewLanguageAlsoGetsTheOpeningLinesAndTheCourseIntroduction() throws Exception {
        UUID course = courseWithIntroduction();
        UUID job = requestTranslate(course, 17);
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.titlesDone").value(17));
        applyJob(job).andExpect(jsonPath("$.titles").value(17));

        assertThat(viTexts(course).path("intro")).extracting(JsonNode::asText).containsExactly("[vi] Hello there", "[vi] Let us begin");
        JsonNode overview = viOverview(course);
        assertThat(overview.at("/lists/badges/0/title").asText()).isEqualTo("[vi] Explorer");
        assertThat(overview.at("/lists/skills/1/body").asText()).isEqualTo("[vi] Hears animal names");
        assertThat(overview.at("/lists/certificate/0/body").asText()).isEqualTo("[vi] " + CERT_BODY);
        assertThat(overview.at("/lists/parentTools/0/title").asText()).isEqualTo("[vi] Reports");
        assertThat(overview.at("/stages/0/theme").asText()).isEqualTo("[vi] Animals around us");
        assertThat(overview.at("/stages/0/outcome").asText()).isEqualTo("[vi] Names ten animals");
        assertThat(jdbc.queryForObject("SELECT payload->>'titles' FROM audit_log WHERE action = 'ai.studio_translate' ORDER BY id DESC LIMIT 1", String.class)).isEqualTo("17");
        // Dịch lại: không còn ô chữ nào thiếu.
        requestTranslate(course, 0);
    }

    @Test
    void theIntroductionTheTeacherTranslatedIsKeptEvenWhenTypedWhileTheJobWasRunning() throws Exception {
        UUID course = courseWithIntroduction();
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/languages", Map.of("language", "vi")).andExpect(status().isCreated());
        // Trước khi gọi AI: kỹ năng đã dịch tiêu đề, còn trống hai mô tả; chủ đề chặng đã dịch.
        saveOverview(course, "vi", List.of(), List.of(item("Nói", ""), item("Nghe", "")), List.of(), List.of(), "Con vật", "");
        // 3 tên + 2 khung + nhãn 2 + mô tả kỹ năng 2 + chứng chỉ 2 + phụ huynh 2 + "sau chặng này".
        UUID job = requestTranslate(course, 14);
        processor.runOnce();
        send(put("/api/admin/courses/" + course + "/texts/vi"), ownerA, "a", Map.of("title", "", "intro", List.of("Chào con", "Bắt đầu nào"))).andExpect(status().isOk());
        saveOverview(course, "vi", List.of(item("Nhãn tay", "Mô tả tay")), List.of(item("Nói", "Nói tay"), item("Nghe", "")), List.of(), List.of(), "Con vật", "Kết quả tay");
        // Còn lại: tên khoá, chương, bài học, mô tả kỹ năng thứ hai, chứng chỉ 2, phụ huynh 2.
        applyJob(job).andExpect(jsonPath("$.titles").value(8));

        assertThat(viTexts(course).path("intro")).extracting(JsonNode::asText).containsExactly("Chào con", "Bắt đầu nào");
        JsonNode overview = viOverview(course);
        assertThat(overview.at("/lists/badges/0/title").asText()).isEqualTo("Nhãn tay");
        assertThat(overview.at("/lists/skills/0/body").asText()).isEqualTo("Nói tay");
        assertThat(overview.at("/lists/skills/1/title").asText()).isEqualTo("Nghe");
        assertThat(overview.at("/lists/skills/1/body").asText()).isEqualTo("[vi] Hears animal names");
        assertThat(overview.at("/lists/certificate/0/title").asText()).isEqualTo("[vi] Finish");
        assertThat(overview.at("/stages/0/theme").asText()).isEqualTo("Con vật");
        assertThat(overview.at("/stages/0/outcome").asText()).isEqualTo("Kết quả tay");
    }

    @Test
    void aBadAiTextIsDroppedWithoutFailingTheRest() throws Exception {
        UUID course = courseWithIntroduction();
        Map<String, String> bad = new java.util.HashMap<>();
        bad.put("o:certificate:0:b", "Học đủ {baiHoc} bài");
        bad.put("o:skills:0:t", "x".repeat(121));
        bad.put("mt:" + moduleOf(course), "Gọi 0901 234 567 {passScore}");
        bad.put("mo:" + moduleOf(course), "   ");
        bad.put("i:1", "Xem thêm tại bit.ly/abc");
        answerTranslations(bad);
        UUID job = requestTranslate(course, 17);
        processor.runOnce();
        // Bỏ: 2 khung mở đầu (một khung hỏng là bỏ cả), cả danh sách kỹ năng (4 ô, hỏng một tiêu đề), cả danh sách chứng chỉ (2 ô, hỏng mô tả), chủ đề, "sau chặng này".
        applyJob(job).andExpect(jsonPath("$.titles").value(7));

        assertThat(viTexts(course).hasNonNull("intro")).isFalse();
        JsonNode overview = viOverview(course);
        assertThat(overview.at("/lists/skills")).isEmpty();
        assertThat(overview.at("/lists/certificate")).isEmpty();
        assertThat(overview.at("/lists/badges/0/title").asText()).isEqualTo("[vi] Explorer");
        assertThat(overview.at("/stages/0/theme").asText("")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM module_texts WHERE theme IS NOT NULL OR outcome IS NOT NULL", Long.class)).isZero();
        // Lượt sau chỉ xin lại ô còn thiếu.
        requestTranslate(course, 10);
    }

    @Test
    void openingLinesAreAllOrNothing() throws Exception {
        UUID course = courseWithIntroduction();
        answerTranslations(java.util.Collections.singletonMap("i:1", null));
        UUID job = requestTranslate(course, 17);
        processor.runOnce();
        applyJob(job).andExpect(jsonPath("$.titles").value(15));
        assertThat(viTexts(course).hasNonNull("intro")).isFalse();
    }

    @Test
    void theBaseChangingWhileTheJobRunsDropsOnlyWhatChanged() throws Exception {
        UUID course = courseWithIntroduction();
        UUID job = requestTranslate(course, 17);
        processor.runOnce();
        // Bớt một kỹ năng ở cuối, sửa một khung mở đầu và chủ đề chặng.
        saveOverview(course, "en", List.of(item("Explorer", "Sees the world")), List.of(item("Speaking", "Says animal names")), List.of(item("Finish", CERT_BODY)),
                List.of(item("Reports", "Weekly report")), "Farm animals", "Names ten animals");
        send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/admin/courses/" + course), ownerA, "a",
                Map.of("title", "English A1", "intro", List.of(Map.of("say", "Hello there"), Map.of("say", "Let us start")))).andExpect(status().isOk());
        // 3 tên + nhãn 2 + chứng chỉ 2 + phụ huynh 2 + "sau chặng này".
        applyJob(job).andExpect(jsonPath("$.titles").value(10));

        assertThat(viTexts(course).hasNonNull("intro")).isFalse();
        JsonNode overview = viOverview(course);
        assertThat(overview.at("/lists/skills")).isEmpty();
        assertThat(overview.at("/lists/badges/0/title").asText()).isEqualTo("[vi] Explorer");
        assertThat(overview.at("/stages/0/theme").asText("")).isEmpty();
        assertThat(overview.at("/stages/0/outcome").asText()).isEqualTo("[vi] Names ten animals");
    }

    @Test
    void aTranslateJobCreatedBeforeTheIntroductionWasTranslatedStillApplies() throws Exception {
        UUID course = courseWithIntroduction();
        UUID job = requestTranslate(course, 17);
        // Job cũ trong DB: params chỉ có tên.
        jdbc.update("UPDATE ai_studio_jobs SET params = jsonb_set(params, '{titles}', (SELECT jsonb_agg(t) FROM jsonb_array_elements(params->'titles') t WHERE t->>'key' ~ '^(course$|m:|l:)')) WHERE id = ?", job);
        processor.runOnce();
        applyJob(job).andExpect(jsonPath("$.titles").value(3)).andExpect(jsonPath("$.activities").value(1));
        assertThat(viTexts(course).hasNonNull("intro")).isFalse();
        assertThat(viOverview(course).at("/lists/badges")).isEmpty();
    }

    @Test
    void theIntroductionIsSentInCallsWithinTheLimitsOfTheAiService() throws Exception {
        UUID course = courseWithIntroduction();
        for (int i = 2; i <= 30; i++) {
            postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules", Map.of("title", "Unit " + i)).andExpect(status().isCreated());
        }
        jdbc.update("UPDATE course_modules SET theme = repeat('a', 120), outcome = repeat('b', 240) WHERE course_id = ?", course);
        jdbc.update("UPDATE courses SET description = repeat('d', 2000) WHERE id = ?", course);
        // 1 tên khoá + 1 mô tả + 30 chương + 1 bài học + 2 khung + 10 ô danh sách + 60 ô chặng.
        requestTranslate(course, 105);
        processor.runOnce();

        org.mockito.ArgumentCaptor<List<AiGateway.TextItem>> calls = org.mockito.ArgumentCaptor.captor();
        verify(gateway, org.mockito.Mockito.atLeast(3)).translateTexts(any(), any(), calls.capture());
        assertThat(calls.getAllValues().stream().mapToInt(List::size).sum()).isEqualTo(105);
        // Xin đúng trần của ô: ai-service tự rút gọn hay bỏ ô quá trần.
        assertThat(calls.getAllValues().stream().flatMap(List::stream).filter(i -> i.key().startsWith("i:"))).extracting(AiGateway.TextItem::max).containsExactly(160, 160);
        assertThat(calls.getAllValues()).allSatisfy(items -> {
            assertThat(items.size()).isLessThanOrEqualTo(40);
            assertThat(items.stream().mapToInt(i -> i.text().length()).sum()).isLessThanOrEqualTo(6_000);
            assertThat(items).allSatisfy(i -> {
                assertThat(i.key().length()).isLessThanOrEqualTo(64);
                assertThat(i.max()).isLessThanOrEqualTo(2000);
                assertThat(i.text().length()).isLessThanOrEqualTo(2000);
            });
        });
    }

    @Test
    void aTeacherWhoLeavesStopsTheJobWhichFreesTheSlotAndNoOneElseCanStopIt() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        // Một job một lúc: job thứ hai bị từ chối tới khi job đầu dừng.
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isConflict());
        // Trung tâm khác không dừng được; job không có là 404.
        postAs(ownerB, "b", "/api/admin/ai/jobs/" + job + "/cancel", null).andExpect(status().isNotFound());
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + UUID.randomUUID() + "/cancel", null).andExpect(status().isNotFound());
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/cancel", null).andExpect(status().isNoContent());
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.errorCode").value("CANCELLED"));
        assertThat(processor.runOnce()).as("job đã dừng không còn được worker nhận").isFalse();
        verify(gateway, never()).translateActivity(any(), any(), any(), any(), any(), any());
        // Gọi lặp không sao; kết quả của job đã dừng không áp dụng được.
        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/cancel", null).andExpect(status().isNoContent());
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_texts", Long.class)).isZero();
        // Chỗ đã trả: dịch lại được.
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted());
    }

    @Test
    void anActivityThatFailsToTranslateHasNoTranslationAndIsServedInTheOriginalLanguage() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(
                activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false),
                activity("FLASHCARD", "Will fail", "{\"cards\":[{\"front\":\"dog\",\"back\":\"chó\"}]}", false)));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode done = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.failed").value(1)));
        assertThat(done.at("/items/1/errorCode").asText()).isEqualTo("UPSTREAM_ERROR");
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(1)).andExpect(jsonPath("$.skipped").value(1));
        assertThat(jdbc.queryForList("SELECT t.title FROM activity_texts t JOIN activities a ON a.id = t.activity_id WHERE a.course_id = ?", String.class, course)).containsExactly("[vi] Words");
    }

    @Test
    void translationRefusesTheSameLanguageAnEmptyCourseAndOtherCentersCourses() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "en")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAME_LANGUAGE"));
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "de")).andExpect(status().isBadRequest());
        UUID empty = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/courses", Map.of("title", "Empty")).andExpect(status().isCreated())).get("id").asText());
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", empty, "targetLanguage", "vi")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COURSE_EMPTY"));
        postAs(ownerB, "b", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_course_max_activities'");
        UUID two = courseWithActivities(ownerA, "a", "Two", List.of(activity("FLASHCARD", "A", "{\"cards\":[{\"front\":\"a\",\"back\":\"b\"}]}", false),
                activity("FLASHCARD", "B", "{\"cards\":[{\"front\":\"c\",\"back\":\"d\"}]}", false)));
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", two, "targetLanguage", "vi")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COURSE_TOO_LARGE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
    }

    @Test
    void courseJobsAreSeparateFromTheCentersAndCountedAgainstTheirOwnDailyLimit() throws Exception {
        UUID course = courseWithActivities(ownerA, "a", "English A1", List.of(activity("FLASHCARD", "Words", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}", false)));
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_course_jobs_per_day'");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        // Đang có job: lượt thứ hai là 409; sau khi xong, hạn mức ngày là 429.
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDIO_JOB_IN_PROGRESS"));
        processor.runOnce();
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isTooManyRequests());
        // Trung tâm khác không thấy, không tạo khoá từ job này.
        getAs(ownerB, "b", "/api/admin/ai/course-jobs/" + job).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
        postAs(ownerB, "b", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isNotFound());
        // Danh sách job sinh bài không lẫn job cả khoá.
        getAs(ownerA, "a", "/api/admin/ai/jobs").andExpect(jsonPath("$.length()").value(0));
        getAs(ownerA, "a", "/api/admin/ai/jobs/" + job).andExpect(status().isNotFound());
        // Chưa xong thì chưa tạo được khoá.
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'ai.studio_course_jobs_per_day'");
        jdbc.update("DELETE FROM rate_limits");
        UUID pending = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", course, "targetLanguage", "vi")).andExpect(status().isAccepted())).get("id").asText());
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + pending + "/apply", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOB_NOT_READY"));
    }

    @Test
    void theAiBeingOffRefusesEveryCourseRequest() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        postAs(ownerA, "a", "/api/admin/ai/course/outline", outlineRequest("Animals", 1, 1, 1)).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_OFF"));
        postAs(ownerA, "a", "/api/admin/ai/translate", Map.of("courseId", UUID.randomUUID(), "targetLanguage", "vi")).andExpect(status().isServiceUnavailable());
    }

    // ── Dùng chung ────────────────────────────────────────────────────────────

    @Test
    void theCourseNameIsKeptAndTheOtherNotesReachTheAiAsInstructions() throws Exception {
        Map<String, Object> request = outlineRequest("Animals", 1, 1, 2);
        request.put("instructionLanguage", "vi");
        request.put("title", "  Tiếng Anh cùng muông thú  ");
        request.put("priorKnowledge", "Bảng chữ cái");
        request.put("lessonMinutes", 30);
        request.put("instructions", "Vui vẻ.");
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT params->>'instructions' FROM ai_studio_jobs WHERE id = ?", String.class, job))
                .isEqualTo("Tên khoá: Tiếng Anh cùng muông thú\nHọc sinh đã biết, không dạy lại: Bảng chữ cái\nMỗi bài học khoảng 30 phút; chia lượng nội dung cho vừa.\nVui vẻ.");
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT result->'outline'->>'title' FROM ai_studio_jobs WHERE id = ?", String.class, job)).isEqualTo("Tiếng Anh cùng muông thú");

        // Ghép lại vượt 2000 ký tự thì báo ngay, không cắt ngầm và không tạo job.
        request.put("instructions", "x".repeat(1950));
        request.put("priorKnowledge", "y".repeat(400));
        postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_NOTES_TOO_LONG"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isEqualTo(1);
    }

    @Test
    void aSourceTooLongToReadWholeIsReportedOnTheOutlineAndOnTheCourseJob() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'ai.studio_source_max_chars'");
        try {
            Map<String, Object> request = outlineRequest("Animals", 1, 1, 1);
            request.put("sourceText", "Cats like milk. ".repeat(100));
            UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
            processor.runOnce();
            getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.sourceCut[0].name").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.sourceCut[0].used").value(1_000)).andExpect(jsonPath("$.sourceCut[0].total").value(1_599));
            JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
            UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted())).get("id").asText());
            getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.sourceCut[0].total").value(1_599));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '500000' WHERE key = 'ai.studio_source_max_chars'");
        }
    }

    private Map<String, Object> outlineRequest(String topic, int modules, int lessons, int activities) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("topic", topic);
        request.put("modules", modules);
        request.put("lessonsPerModule", lessons);
        request.put("activitiesPerLesson", activities);
        return request;
    }

    private UUID outlineDone(Cookie by, String suffix, String topic) throws Exception {
        UUID id = UUID.fromString(body(postAs(by, suffix, "/api/admin/ai/course/outline", outlineRequest(topic, 1, 2, 2)).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        return id;
    }

    private Map<String, Object> activity(String type, String title, String content, boolean hint) throws Exception {
        Map<String, Object> activity = new LinkedHashMap<>();
        activity.put("type", type);
        activity.put("title", title);
        activity.put("content", json.readTree(content));
        activity.put("hintEnabled", hint);
        return activity;
    }

    /** Khoá có một chương "Unit 1" và một bài học "Lesson 1" chứa các bài đã cho. */
    private UUID courseWithActivities(Cookie by, String suffix, String title, List<Map<String, Object>> activities) throws Exception {
        UUID course = UUID.fromString(body(postAs(by, suffix, "/api/admin/courses", Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
        String base = "/api/admin/courses/" + course;
        UUID module = UUID.fromString(body(postAs(by, suffix, base + "/modules", Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID lesson = UUID.fromString(body(postAs(by, suffix, base + "/modules/" + module + "/lessons", Map.of("title", "Lesson 1", "kind", "STANDARD")).andExpect(status().isCreated()))
                .at("/modules/0/lessons/0/id").asText());
        if (!activities.isEmpty()) {
            postAs(by, suffix, base + "/lessons/" + lesson + "/activities/batch", Map.of("activities", new ArrayList<>(activities))).andExpect(status().isCreated());
        }
        return course;
    }

    // ── Ảnh trong file nguồn (T6, T7) ────────────────────────────────────────

    @Test
    void thePicturesOfUploadedFilesReachTheLibraryAndOnlyTheLessonsThatShowThem() throws Exception {
        org.mockito.Mockito.doReturn(AiGateway.ExtractedText.all("Cats like milk.")).when(gateway).extractText(any(), any(), any(), any());
        // Cả hai file đều đánh số ảnh từ img-1: nguồn ghép phải đánh lại, không thì ảnh của file sau đè ảnh file trước.
        org.mockito.Mockito.doReturn(java.util.Optional.of(new AiGateway.ImageText("Cats like milk. [ẢNH img-1]",
                        List.of(new AiGateway.SourceImage("img-1", com.moovpark.moovapp.testsupport.TestImages.png(8, 8), "Con mèo")))))
                .doReturn(java.util.Optional.of(new AiGateway.ImageText("Dogs like bones. [ẢNH img-1]",
                        List.of(new AiGateway.SourceImage("img-1", com.moovpark.moovapp.testsupport.TestImages.png(9, 9), "Con chó")))))
                .when(gateway).extractImages(any(), any(), any(), any());

        UUID outlineJob = outlineWithFiles("meo.pdf", "cho.docx");
        assertThat(processor.runOnce()).isTrue();

        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE"));
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs WHERE id = ?", String.class, outlineJob)).contains("[ẢNH img-1]", "[ẢNH img-2]");
        assertThat(jdbc.queryForObject("SELECT jsonb_exists(params, 'imageSources') FROM ai_studio_jobs WHERE id = ?", Boolean.class, outlineJob)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE center_id = ? AND source = 'AI' AND kind = 'IMAGE'", Long.class, centerA)).isEqualTo(2);

        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline)).andExpect(status().isAccepted());
        assertThat(processor.runOnce()).isTrue();
        org.mockito.ArgumentCaptor<AiGateway.ActivityDraftInput> inputs = org.mockito.ArgumentCaptor.forClass(AiGateway.ActivityDraftInput.class);
        verify(gateway, org.mockito.Mockito.atLeastOnce()).generateActivity(any(), inputs.capture());
        assertThat(inputs.getAllValues()).allSatisfy(input -> assertThat(input.availableMedia())
                .allSatisfy(media -> assertThat(input.sourceText()).contains("[ẢNH " + media.sourceRef() + "]")));
        assertThat(inputs.getAllValues()).flatExtracting(input -> input.availableMedia()).extracting(AiGateway.Media::description).contains("Con mèo", "Con chó");
    }

    @Test
    void whenThePicturesCannotBeReadTheCourseIsStillWrittenFromTheText() throws Exception {
        org.mockito.Mockito.doReturn(AiGateway.ExtractedText.all("Cats like milk.")).when(gateway).extractText(any(), any(), any(), any());
        org.mockito.Mockito.doThrow(new AiGatewayException("FILE_TOO_LARGE", "x")).when(gateway).extractImages(any(), any(), any(), any());

        UUID outlineJob = outlineWithFiles("meo.pdf");
        assertThat(processor.runOnce()).isTrue();

        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE"));
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs WHERE id = ?", String.class, outlineJob)).isEqualTo("Cats like milk.");
    }

    @Test
    void anExamAndASingleLessonAlsoGetThePicturesOfTheUploadedFile() throws Exception {
        org.mockito.Mockito.doReturn(AiGateway.ExtractedText.all("Cats like milk.")).when(gateway).extractText(any(), any(), any(), any());
        org.mockito.Mockito.doReturn(java.util.Optional.of(new AiGateway.ImageText("Cats like milk. [ẢNH img-1]",
                        List.of(new AiGateway.SourceImage("img-1", com.moovpark.moovapp.testsupport.TestImages.png(8, 8), "Con mèo")))))
                .when(gateway).extractImages(any(), any(), any(), any());
        UUID outlineJob = outlineWithFiles("meo.pdf");
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob)).get("outline");
        UUID courseJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline))).get("id").asText());
        processor.runOnce();
        UUID course = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + courseJob + "/apply", null).andExpect(status().isCreated())).get("courseId").asText());
        UUID module = jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ? LIMIT 1", UUID.class, course);
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? LIMIT 1", UUID.class, course);

        Map<String, Object> exam = new LinkedHashMap<>();
        exam.put("courseId", course);
        exam.put("moduleId", module);
        exam.put("title", "Đề 1");
        exam.put("minutes", 15);
        exam.put("perAttempt", 2);
        exam.put("activityTypes", List.of("MCQ"));
        assertPicturesReachTheAi("/api/admin/ai/exam", exam);
        assertPicturesReachTheAi("/api/admin/ai/generate", new LinkedHashMap<>(Map.of("courseId", course, "lessonId", lesson, "types", List.of("MCQ"))));
    }

    private void assertPicturesReachTheAi(String path, Map<String, Object> request) throws Exception {
        org.mockito.Mockito.clearInvocations(gateway);
        send(withFiles(path, request, "meo.pdf"), ownerA, "a", null).andExpect(status().isAccepted());
        assertThat(processor.runOnce()).isTrue();
        org.mockito.ArgumentCaptor<AiGateway.ActivityDraftInput> inputs = org.mockito.ArgumentCaptor.forClass(AiGateway.ActivityDraftInput.class);
        verify(gateway, org.mockito.Mockito.atLeastOnce()).generateActivity(any(), inputs.capture());
        assertThat(inputs.getAllValues()).flatExtracting(input -> input.availableMedia()).extracting(AiGateway.Media::description).contains("Con mèo");
    }

    private MockHttpServletRequestBuilder withFiles(String path, Map<String, Object> request, String... names) throws Exception {
        var upload = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path);
        upload.file(new org.springframework.mock.web.MockMultipartFile("request", "", "application/json", json.writeValueAsBytes(request)));
        for (String name : names) {
            upload.file(new org.springframework.mock.web.MockMultipartFile("file", name, "application/octet-stream", "%PDF-1".getBytes()));
        }
        return upload;
    }

    private UUID outlineWithFiles(String... names) throws Exception {
        Map<String, Object> request = outlineRequest("Animals", 1, 2, 1);
        request.put("activityTypes", List.of("MCQ"));
        return UUID.fromString(body(send(withFiles("/api/admin/ai/course/outline", request, names), ownerA, "a", null).andExpect(status().isAccepted())).get("id").asText());
    }

    private ResultActions postAs(Cookie by, String suffix, String path, Object body) throws Exception {
        return send(post(path), by, suffix, body);
    }

    private ResultActions getAs(Cookie by, String suffix, String path) throws Exception {
        return send(get(path), by, suffix, null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.pronunciation_enabled'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'ai.studio_course_jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'ai.studio_course_max_activities'");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'ai.studio_item_retries'");
        jdbc.update("DELETE FROM ai_studio_jobs");
        jdbc.update("DELETE FROM rate_limits");
    }
}
