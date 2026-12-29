package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AI sinh bài cho Studio (B19): job nền, bản nháp qua {@code ActivityCodec}, lưu hàng loạt một transaction, thử lại không gọi AI lại bài đã xong, hạn mức, nguồn file (do ai-service đọc),
 * và tách theo trung tâm. Cổng AI là {@code FakeAiGateway} bọc spy để ép lỗi.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StudioIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    StudioJobProcessor processor;
    @Autowired
    AiFailureWatch failureWatch;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie ownerA;
    Cookie ownerB;
    UUID course;
    UUID lesson;
    UUID examLesson;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
        course = UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", "English A1")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base() + "/modules"), ownerA, "a", Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff(post(base() + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Animals", "kind", "STANDARD")).andExpect(status().isCreated()));
        lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        examLesson = UUID.fromString(body(staff(post(base() + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Mock", "kind", "EXAM")).andExpect(status().isCreated()))
                .at("/modules/0/lessons/1/id").asText());
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    @Test
    void aJobGeneratesDraftsInTheBackgroundAndTheTeacherSavesTheChosenOnesInOneBatch() throws Exception {
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ", "FILL_BLANK", "FLASHCARD"), "Cats like milk.")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.drafts.length()").value(0))).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'ai.studio_generate'", Long.class)).isEqualTo(1);
        // Nội dung nguồn không vào nhật ký.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE payload::text LIKE '%Cats like milk%'", Long.class)).isZero();

        assertThat(processor.runOnce()).isTrue();
        assertThat(processor.runOnce()).as("hết việc").isFalse();
        JsonNode done = body(staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.drafts.length()").value(3)).andExpect(jsonPath("$.failed.length()").value(0)));
        assertThat(done.at("/drafts/0/type").asText()).isEqualTo("MCQ");
        assertThat(done.at("/drafts/2/points").asInt()).as("FLASHCARD không chấm điểm").isZero();
        // Nguồn bị xoá ngay khi job xong, và chưa có bài nào được lưu vào bài học.
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs", String.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities", Long.class)).isZero();

        // Giáo viên chọn hai bài và lưu một lần.
        List<Map<String, Object>> picked = List.of(draftOf(done, 0), draftOf(done, 1));
        staff(post(base() + "/lessons/" + lesson + "/activities/batch"), ownerA, "a", Map.of("activities", picked)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.modules[0].lessons[0].activities.length()").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities WHERE lesson_id = ?", Long.class, lesson)).isEqualTo(2);
    }

    // ── Môn của khoá (V82) ────────────────────────────────────────────────────

    @Test
    void aCourseHasASubjectThatDefaultsToGeneralAndGivesTheSubjectsWorld() throws Exception {
        assertThat(jdbc.queryForObject("SELECT subject FROM courses WHERE id = ?", String.class, course)).isEqualTo("GENERAL");
        JsonNode coding = body(staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", "Robot 1", "subject", "CODING", "teachingLanguage", "vi")).andExpect(status().isCreated()));
        assertThat(jdbc.queryForMap("SELECT subject, world, teaching_language FROM courses WHERE id = ?", UUID.fromString(coding.get("id").asText())))
                .containsEntry("subject", "CODING").containsEntry("world", "robot").containsEntry("teaching_language", "vi");
        staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", "Lạ", "subject", "COOKING")).andExpect(status().isBadRequest());
        staff(get(base()), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.subject").value("GENERAL"));
        staff(patch(base()), ownerA, "a", Map.of("title", "English A1", "subject", "LANGUAGE")).andExpect(status().isOk()).andExpect(jsonPath("$.subject").value("LANGUAGE"));
        staff(patch(base()), ownerA, "a", Map.of("title", "English A1")).andExpect(jsonPath("$.subject").value("LANGUAGE")); // không gửi môn là giữ nguyên
    }

    @Test
    void aiOnlyGeneratesTheTypesOfTheCoursesSubjectButGeneralAllowsEverything() throws Exception {
        staff(patch(base()), ownerA, "a", Map.of("title", "English A1", "subject", "LANGUAGE")).andExpect(status().isOk());
        generate(ownerA, "a", request(List.of("CODE_GRID"), "x")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        generate(ownerA, "a", request(List.of("NUMERIC"), "x")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        generate(ownerA, "a", request(List.of("DIALOGUE"), "x")).andExpect(status().isAccepted());
        jdbc.update("UPDATE ai_studio_jobs SET status = 'DONE', finished_at = now()");
        staff(patch(base()), ownerA, "a", Map.of("title", "English A1", "subject", "GENERAL")).andExpect(status().isOk());
        generate(ownerA, "a", request(List.of("CODE_GRID"), "x")).andExpect(status().isAccepted());
    }

    @Test
    void anOutlineAsksOnlyForTheTypesOfItsSubjectAndTheNewCourseKeepsTheSubject() throws Exception {
        Map<String, Object> outline = new java.util.HashMap<>(Map.of("topic", "Animals", "modules", 1, "lessonsPerModule", 1, "activitiesPerLesson", 2, "subject", "LANGUAGE", "activityTypes", List.of("CODE_TEXT")));
        staff(post("/api/admin/ai/course/outline"), ownerA, "a", outline).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        outline.put("subject", "CODING");
        outline.put("activityTypes", List.of("CODE_TEXT", "MCQ"));
        staff(post("/api/admin/ai/course/outline"), ownerA, "a", outline).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT params->>'courseSubject' FROM ai_studio_jobs WHERE kind = 'OUTLINE'", String.class)).isEqualTo("CODING");
        assertThat(jdbc.queryForObject("SELECT params->>'subject' FROM ai_studio_jobs WHERE kind = 'OUTLINE'", String.class)).isEqualTo("Programming");
    }

    @Test
    void aBatchWithOneBadActivitySavesNothingAndNamesTheBadOne() throws Exception {
        Map<String, Object> good = Map.of("type", "FLASHCARD", "title", "Từ vựng", "content", json.readTree("{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}"));
        Map<String, Object> bad = Map.of("type", "MCQ", "title", "Hỏng", "content", json.readTree("{\"prompt\":[],\"options\":[]}"));
        staff(post(base() + "/lessons/" + lesson + "/activities/batch"), ownerA, "a", Map.of("activities", List.of(good, bad))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACTIVITY_INVALID")).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("Bài thứ 2")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities", Long.class)).as("cùng một transaction: bài đầu cũng không được lưu").isZero();
        staff(post(base() + "/lessons/" + lesson + "/activities/batch"), ownerA, "a", Map.of("activities", List.of())).andExpect(status().isBadRequest());
    }

    @Test
    void bystandersAndOtherCentersCannotUseOrSeeTheJobs() throws Exception {
        // Trung tâm B không dùng được bài học của A, và không thấy job của A.
        generate(ownerB, "b", request(List.of("MCQ"), "x")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LESSON_NOT_FOUND"));
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        staff(get("/api/admin/ai/jobs/" + job), ownerB, "b", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
        staff(get("/api/admin/ai/jobs"), ownerB, "b", null).andExpect(jsonPath("$.length()").value(0));
        staff(get("/api/admin/ai/jobs"), ownerA, "a", null).andExpect(jsonPath("$.length()").value(1));
        // Chưa đăng nhập.
        mvc.perform(post("/api/admin/ai/generate").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request(List.of("MCQ"), "x")))).andExpect(status().is4xxClientError());
    }

    @Test
    void requestsAreRefusedWhenAiIsOffOrTheInputIsUnusable() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        generate(ownerA, "a", request(List.of("MCQ"), "x")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_OFF"));
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");

        generate(ownerA, "a", request(List.of("NOPE"), "x")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        // Đề thi không có bài lập trình, đọc to hay nói tự do.
        for (String standardOnly : List.of("CODE_GRID", "SPEAKING", "TALK")) {
            Map<String, Object> inExam = new java.util.HashMap<>(request(List.of(standardOnly), "x"));
            inExam.put("lessonId", examLesson);
            generate(ownerA, "a", inExam).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        }
        generate(ownerA, "a", request(List.of(), "x")).andExpect(status().isBadRequest());
        Map<String, Object> noSource = request(List.of("MCQ"), null);
        generate(ownerA, "a", noSource).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        Map<String, Object> withSection = new java.util.HashMap<>(request(List.of("MCQ"), "x"));
        withSection.put("section", "Reading");
        generate(ownerA, "a", withSection).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        // Bài học EXAM thì có phần.
        withSection.put("lessonId", examLesson);
        generate(ownerA, "a", withSection).andExpect(status().isAccepted());
        // Link không phải https công khai bị từ chối trước khi tạo job (bài học khác để không vướng "đang chạy").
        jdbc.update("UPDATE ai_studio_jobs SET status = 'DONE', finished_at = now()");
        Map<String, Object> link = new java.util.HashMap<>(request(List.of("MCQ"), null));
        link.put("sourceUrl", "http://169.254.169.254/latest/meta-data");
        generate(ownerA, "a", link).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SOURCE_URL_INVALID"));
        link.put("sourceUrl", "https://localhost/admin");
        generate(ownerA, "a", link).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SOURCE_URL_INVALID"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE status = 'PENDING'", Long.class)).isZero();
    }

    @Test
    void theStatusTellsTheUiWhetherToShowTheButtonAndTheLimits() throws Exception {
        staff(get("/api/admin/ai/status"), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.maxItems").value(5)).andExpect(jsonPath("$.sourceMaxChars").value(500000));
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        staff(get("/api/admin/ai/status"), ownerA, "a", null).andExpect(jsonPath("$.available").value(false));
        mvc.perform(get("/api/admin/ai/status").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)).andExpect(status().is4xxClientError());
    }

    @Test
    void theShippedDefaultsAreTight() {
        // Moov trả tiền AI: mặc định 5 bài/job (V54; setUp đã đặt lại số job/ngày cho test khác). Giữ cho ai nới ra phải nới có chủ đích.
        assertThat(jdbc.queryForObject("SELECT value FROM platform_settings WHERE key = 'ai.studio_max_items'", String.class)).isEqualTo("5");
    }

    @Test
    void onlyOneActiveJobPerCenterAndTheDailyQuotaIsEnforced() throws Exception {
        generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted());
        generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDIO_JOB_IN_PROGRESS"));
        processor.runOnce();
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("DELETE FROM rate_limits");
        generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted());
        processor.runOnce();
        generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted());
        processor.runOnce();
        generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isTooManyRequests());
    }

    @Test
    void theRequesterIsToldWhenALongJobEndsOrAnyJobFailsButNotAboutQuickOrCancelledOnes() throws Exception {
        generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted());
        processor.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_DONE")).as("job nhanh: người soạn còn đang đợi").isEmpty();

        UUID slow = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        jdbc.update("UPDATE ai_studio_jobs SET created_at = now() - interval '2 minutes' WHERE id = ?", slow);
        processor.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_DONE")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com").containsEntry("center_id", centerA).containsEntry("owner_only", false);
            assertThat(row.get("dedupe_key").toString()).startsWith("ai-job:" + slow + ":");
            assertThat(row.get("params").toString()).contains(slow.toString(), "\"jobKind\"", course.toString(), "\"courseTitle\": \"English A1\"");
        });

        UUID cancelled = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        staff(post("/api/admin/ai/jobs/" + cancelled + "/cancel"), ownerA, "a", Map.of()).andExpect(status().isNoContent());
        processor.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_FAILED")).as("tự dừng thì không báo").isEmpty();

        org.mockito.Mockito.doThrow(refused("ACTIVITY_GENERATION_INVALID", "TYPE_FAILED", List.of("MCQ", "PASSAGE"), List.of())).when(gateway).generateActivity(any(), any());
        UUID failed = UUID.fromString(body(generate(ownerA, "a", request(List.of("MATCH"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_FAILED")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com");
            assertThat(row.get("dedupe_key").toString()).startsWith("ai-job:" + failed + ":");
            assertThat(row.get("params").toString()).contains("\"errorCode\"");
        });
    }

    @Test
    void writingFailedDraftsAgainTellsTheRequesterAgainWhenThatRunEnds() throws Exception {
        doCallRealMethod().doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng")).doCallRealMethod().when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ", "MATCH"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        jdbc.update("UPDATE ai_studio_jobs SET created_at = now() - interval '2 hours' WHERE id = ?", job);
        processor.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_DONE")).hasSize(1);

        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.addMember(centerA, fixtures.createStaff("colleague@example.com", "NONE"), "TEACHER", "ACTIVE");
        Cookie colleague = fixtures.login("colleague@example.com");
        staff(post("/api/admin/ai/jobs/" + job + "/retry"), colleague, "a", Map.of()).andExpect(status().isAccepted());
        jdbc.update("UPDATE ai_studio_jobs SET result = jsonb_set(result, '{retrying}', to_jsonb(?::text)) WHERE id = ?",
                java.time.Instant.now().minusSeconds(120).toString(), job);
        processor.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_DONE")).as("lượt soạn lại là một sự kiện mới").hasSize(2);
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_DONE").stream().filter(row -> row.get("params").toString().contains("\"failedItems\": 1"))).as("lượt đầu còn một bài hỏng").hasSize(1);
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_DONE").stream().map(row -> row.get("email"))).as("báo người bấm của từng lượt")
                .containsExactlyInAnyOrder("owner-a@example.com", "colleague@example.com");
    }

    @Test
    void documentsTheCenterChoseBadlyAreNotAnAiIncident() throws Exception {
        new StaffFixtures(mvc, jdbc, encoder).createStaff("boss@example.com", "MOOV_ADMIN");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'notice.moov_ai_failures_per_hour'");
        try {
            generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted());
            for (String code : List.of("SOURCE_UNSUITABLE", "NO_CREDIT", "CANCELLED")) {
                jdbc.update("UPDATE ai_studio_jobs SET status = 'FAILED', error_code = ?, finished_at = now()", code);
                failureWatch.runOnce();
            }
            assertThat(StaffNoticeRows.of(jdbc, "AI_FAILURES")).isEmpty();
            jdbc.update("UPDATE ai_studio_jobs SET error_code = 'UPSTREAM_ERROR'");
            failureWatch.runOnce();
            assertThat(StaffNoticeRows.of(jdbc, "AI_FAILURES")).hasSize(1);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'notice.moov_ai_failures_per_hour'");
        }
    }

    @Test
    void moovAdminsAreToldOncePerHourWhenAiJobsKeepFailing() throws Exception {
        new StaffFixtures(mvc, jdbc, encoder).createStaff("boss@example.com", "MOOV_ADMIN");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'notice.moov_ai_failures_per_hour'");
        try {
            org.mockito.Mockito.doThrow(refused("ACTIVITY_GENERATION_INVALID", "TYPE_FAILED", List.of("MCQ", "PASSAGE"), List.of())).when(gateway).generateActivity(any(), any());
            generate(ownerA, "a", request(List.of("MATCH"), "Cats")).andExpect(status().isAccepted());
            processor.runOnce();
            failureWatch.runOnce();
            assertThat(StaffNoticeRows.of(jdbc, "AI_FAILURES")).isEmpty();

            generate(ownerA, "a", request(List.of("MATCH"), "Cats")).andExpect(status().isAccepted());
            processor.runOnce();
            failureWatch.runOnce();
            failureWatch.runOnce();
            assertThat(StaffNoticeRows.of(jdbc, "AI_FAILURES")).singleElement().satisfies(row -> {
                assertThat(row).containsEntry("email", "boss@example.com").containsEntry("area", "MOOV");
                assertThat(row.get("params").toString()).contains("\"count\": 2", "\"threshold\": 2");
            });
            String oldest = jdbc.queryForObject("SELECT to_char(date_trunc('hour', min(finished_at) AT TIME ZONE 'UTC'), 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') FROM ai_studio_jobs WHERE status = 'FAILED'", String.class);
            assertThat(StaffNoticeRows.of(jdbc, "AI_FAILURES").getFirst()).as("khoá theo job lỗi cũ nhất: sang giờ mới không báo lại cùng đợt lỗi").containsEntry("dedupe_key", "ai-failures:" + oldest);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'notice.moov_ai_failures_per_hour'");
        }
    }

    @Test
    void aFailedDraftIsWrittenAgainUntilTheTeacherSavesTheDrafts() throws Exception {
        doCallRealMethod().doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng")).doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng")).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ", "MATCH"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.failed[0].retryable").value(true));
        int attempts = jdbc.queryForObject("SELECT attempts FROM ai_studio_jobs", Integer.class);
        staff(post("/api/admin/ai/jobs/" + job + "/retry"), ownerA, "a", Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT attempts FROM ai_studio_jobs", Integer.class)).as("attempts là khoá của lần nhận: không được lặp lại").isGreaterThan(attempts);
        // Chỉ bài lỗi được gọi lại; bài đã soạn giữ nguyên.
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.drafts.length()").value(1))
                .andExpect(jsonPath("$.failed.length()").value(1)).andExpect(jsonPath("$.saved").value(false));
        verify(gateway, times(3)).generateActivity(any(), any());

        staff(post("/api/admin/ai/jobs/" + job + "/saved"), ownerB, "b", null).andExpect(status().isNotFound());
        staff(post("/api/admin/ai/jobs/" + job + "/saved"), ownerA, "a", null).andExpect(status().isNoContent());
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.failed[0].retryable").value(false)).andExpect(jsonPath("$.saved").value(true));
        staff(post("/api/admin/ai/jobs/" + job + "/retry"), ownerA, "a", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETRY_NOT_AVAILABLE"));
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs", String.class)).isNull();
    }

    @Test
    void aFailedDraftCanBeWrittenAgainAsAnotherTypeOfTheSameSubject() throws Exception {
        jdbc.update("UPDATE courses SET subject = 'MATH' WHERE id = ?", course);
        doCallRealMethod().doThrow(new AiGatewayException("ACTIVITY_GENERATION_INVALID", "hỏng")).doCallRealMethod().when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ", "MATCH"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.failed[0].retryTypes").value(org.hamcrest.Matchers.contains("CONTENT", "FILL_BLANK", "FLASHCARD", "MATCH", "MCQ", "NUMERIC", "ORDER")));
        String path = "/api/admin/ai/jobs/" + job + "/retry";
        // Dạng ngoài môn và mã lạ đều bị từ chối, và bài không bị đổi gì.
        for (String wrong : List.of("PASSAGE", "WRITING", "SPEAKING", "X")) {
            staff(post(path), ownerA, "a", Map.of("types", Map.of("1", wrong))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        }
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.failed[0].type").value("MATCH"));

        // Số thứ tự của bài đã xong (0) bị bỏ qua: chỉ bài lỗi đổi dạng.
        staff(post(path), ownerA, "a", Map.of("types", Map.of("0", "ORDER", "1", "NUMERIC"))).andExpect(status().isAccepted());
        processor.runOnce();
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.failed.length()").value(0)).andExpect(jsonPath("$.drafts[0].type").value("MCQ"))
                .andExpect(jsonPath("$.drafts[1].type").value("NUMERIC"));
        verify(gateway, times(3)).generateActivity(any(), any());
    }

    private static AiGatewayException refused(String code, String reason, List<String> types, List<String> topics) {
        return new AiGatewayException(code, "hỏng", null, new FailureHelp(reason, types, topics));
    }

    @Test
    void aTopicTheSourceDoesNotCoverIsOnlyWrittenAgainWithASuggestedTopicOrWithoutTheSource() throws Exception {
        AiGatewayException missing = refused("SOURCE_NO_CONTENT", "TOPIC_NOT_IN_SOURCE", List.of(), List.of("Phép nhân", "Đo độ dài"));
        doCallRealMethod().doThrow(missing).doThrow(missing).doCallRealMethod().when(gateway).generateActivity(any(), any());
        Map<String, Object> request = request(List.of("MCQ", "MCQ", "MCQ"), "Cats like milk.");
        request.put("topic", "Cats");
        UUID job = UUID.fromString(body(generate(ownerA, "a", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.failed[0].errorReason").value("TOPIC_NOT_IN_SOURCE"))
                .andExpect(jsonPath("$.failed[0].suggestedTopics").value(org.hamcrest.Matchers.contains("Phép nhân", "Đo độ dài")))
                .andExpect(jsonPath("$.failed[0].retryTypes").isEmpty()).andExpect(jsonPath("$.failed[0].retryable").value(true));
        String path = "/api/admin/ai/jobs/" + job + "/retry";
        // Gọi lại y nguyên chắc chắn hỏng nên không nhận; chủ đề tự bịa cũng không.
        staff(post(path), ownerA, "a", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETRY_NOT_AVAILABLE"));
        staff(post(path), ownerA, "a", Map.of("topics", Map.of("1", "Chủ đề khác"))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        staff(post(path), ownerB, "b", Map.of("dropSource", List.of(1))).andExpect(status().isNotFound());
        verify(gateway, times(3)).generateActivity(any(), any());

        org.mockito.Mockito.clearInvocations(gateway);
        staff(post(path), ownerA, "a", Map.of("topics", Map.of("1", "Đo độ dài"), "dropSource", List.of(2))).andExpect(status().isAccepted());
        processor.runOnce();
        verify(gateway).generateActivity(any(), org.mockito.ArgumentMatchers.argThat(input -> "Đo độ dài".equals(input.topic()) && input.sourceText() != null));
        verify(gateway).generateActivity(any(), org.mockito.ArgumentMatchers.argThat(input -> "Cats".equals(input.topic()) && input.sourceText() == null));
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.drafts.length()").value(3)).andExpect(jsonPath("$.failed.length()").value(0));
    }

    @Test
    void aTypeThatKeepsFailingEndsTheJobAtOnceAndAHopelessReasonHasNoRetry() throws Exception {
        org.mockito.Mockito.doThrow(refused("ACTIVITY_GENERATION_INVALID", "TYPE_FAILED", List.of("MCQ", "PASSAGE"), List.of())).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MATCH"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.failed[0].errorReason").value("TYPE_FAILED"));
        verify(gateway, times(1)).generateActivity(any(), any());

        // Một bài xong, một bài hỏng vì tài liệu trống: không mời soạn lại.
        org.mockito.Mockito.reset(gateway);
        doCallRealMethod().doThrow(refused("SOURCE_NO_CONTENT", "SOURCE_EMPTY", List.of(), List.of())).when(gateway).generateActivity(any(), any());
        UUID empty = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ", "MATCH"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/ai/jobs/" + empty), ownerA, "a", null).andExpect(jsonPath("$.failed[0].errorReason").value("SOURCE_EMPTY"))
                .andExpect(jsonPath("$.failed[0].retryable").value(false));
        staff(post("/api/admin/ai/jobs/" + empty + "/retry"), ownerA, "a", Map.of()).andExpect(status().isConflict());
    }

    @Test
    void aChosenTopicIsErasedAfterADayLikeTheSuggestionsItCameFrom() throws Exception {
        doCallRealMethod().doThrow(refused("SOURCE_NO_CONTENT", "TOPIC_NOT_IN_SOURCE", List.of(), List.of("Phép nhân"))).doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng"))
                .when(gateway).generateActivity(any(), any());
        Map<String, Object> request = request(List.of("MCQ", "MATCH"), "Cats like milk.");
        request.put("topic", "Cats");
        UUID job = UUID.fromString(body(generate(ownerA, "a", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(post("/api/admin/ai/jobs/" + job + "/retry"), ownerA, "a", Map.of("topics", Map.of("1", "Phép nhân"))).andExpect(status().isAccepted());
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT result::text FROM ai_studio_jobs", String.class)).contains("Phép nhân");
        jdbc.update("UPDATE ai_studio_jobs SET finished_at = now() - interval '25 hours'");
        maintenance.runOnce();
        assertThat(jdbc.queryForObject("SELECT result::text FROM ai_studio_jobs", String.class)).doesNotContain("Phép nhân").contains("MATCH");
    }

    @Test
    void suggestedTopicsAreErasedWithTheSourceTextAfterADay() throws Exception {
        doCallRealMethod().doThrow(refused("SOURCE_NO_CONTENT", "TOPIC_NOT_IN_SOURCE", List.of(), List.of("Phép nhân"))).when(gateway).generateActivity(any(), any());
        generate(ownerA, "a", request(List.of("MCQ", "MATCH"), "Cats")).andExpect(status().isAccepted());
        processor.runOnce();
        maintenance.runOnce();
        assertThat(jdbc.queryForObject("SELECT result::text FROM ai_studio_jobs", String.class)).contains("Phép nhân");
        jdbc.update("UPDATE ai_studio_jobs SET finished_at = now() - interval '25 hours'");
        maintenance.runOnce();
        assertThat(jdbc.queryForObject("SELECT result::text FROM ai_studio_jobs", String.class)).doesNotContain("Phép nhân").contains("TOPIC_NOT_IN_SOURCE").contains("MATCH");
    }

    @Test
    void aRetryOnlyCallsTheAiAgainForTheActivitiesThatAreNotDoneYet() throws Exception {
        // Bài thứ hai hỏng ở lần đầu: job vẫn DONE với một bản nháp và một bài báo lỗi; AI chỉ bị gọi đúng hai lần.
        doCallRealMethod().doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng")).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ", "MATCH"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.drafts.length()").value(1))
                .andExpect(jsonPath("$.failed.length()").value(1)).andExpect(jsonPath("$.failed[0].type").value("MATCH")).andExpect(jsonPath("$.failed[0].errorCode").value("UPSTREAM_ERROR"));
        verify(gateway, times(2)).generateActivity(any(), any());
    }

    @Test
    void everyActivityGetsItsOwnPartOfTheSourceAndTheTitlesAlreadyMadeAndTheSourceLanguage() throws Exception {
        // Nguồn tiếng Việt dài trong khoá en: bài nào cũng nhận đoạn riêng, bài sau biết tiêu đề bài trước, và ngôn ngữ theo nguồn (không theo khoá).
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 90; i++) {
            source.append("Đoạn ").append(i).append(" của tài liệu nói về một khu vực khác nhau của phần mềm lập trình.\n");
        }
        generate(ownerA, "a", request(List.of("MCQ", "MCQ", "FILL_BLANK"), source.toString())).andExpect(status().isAccepted());
        processor.runOnce();
        org.mockito.ArgumentCaptor<AiGateway.ActivityDraftInput> captor = org.mockito.ArgumentCaptor.forClass(AiGateway.ActivityDraftInput.class);
        verify(gateway, times(3)).generateActivity(any(), captor.capture());
        List<AiGateway.ActivityDraftInput> sent = captor.getAllValues();
        assertThat(sent).extracting(AiGateway.ActivityDraftInput::sourceText).doesNotHaveDuplicates();
        assertThat(sent.get(0).sourceText()).startsWith("Đoạn 0 ");
        assertThat(sent).extracting(AiGateway.ActivityDraftInput::contentLanguage).containsOnly("vi");
        assertThat(sent.get(0).instructions()).contains("part 1 of 3").doesNotContain("DIFFERENT");
        // Bài thứ hai thấy tiêu đề của bài thứ nhất (do FakeAiGateway đặt theo đầu đoạn nguồn của bài đó).
        assertThat(sent.get(1).instructions()).contains("DIFFERENT").contains("Đoạn 0 ");
    }

    /** Giáo trình tiếng Anh cho người Việt có lời dặn và nghĩa từ bằng tiếng Việt: "tự động" vẫn là tiếng Anh. */
    @Test
    void anEnglishCourseIsWrittenInEnglishEvenFromAVietnameseSource() throws Exception {
        jdbc.update("UPDATE courses SET subject = 'LANGUAGE' WHERE id = ?", course);
        String source = "Từ vựng: giraffe là hươu cao cổ. Học sinh nghe rồi nhắc lại từng từ theo cô giáo.";
        for (String chosen : new String[]{"auto", "vi"}) {
            Map<String, Object> request = new java.util.HashMap<>(request(List.of("MCQ"), source));
            request.put("contentLanguage", chosen);
            generate(ownerA, "a", request).andExpect(status().isAccepted());
            assertThat(jdbc.queryForObject("SELECT params->>'contentLanguage' FROM ai_studio_jobs", String.class)).isEqualTo("auto".equals(chosen) ? "en" : "vi");
            jdbc.update("DELETE FROM ai_studio_jobs");
        }
    }

    @Test
    void theTeacherCanForceTheLanguageAndAShortEnglishSourceStaysWhole() throws Exception {
        Map<String, Object> forced = new java.util.HashMap<>(request(List.of("MCQ"), "Cats like milk and dogs like bones. Birds can fly high in the sky."));
        forced.put("contentLanguage", "vi");
        generate(ownerA, "a", forced).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT params->>'contentLanguage' FROM ai_studio_jobs", String.class)).isEqualTo("vi");
        jdbc.update("DELETE FROM ai_studio_jobs");
        generate(ownerA, "a", request(List.of("MCQ"), "Cats like milk and dogs like bones. Birds can fly high in the sky.")).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT params->>'contentLanguage' FROM ai_studio_jobs", String.class)).as("auto: theo chữ nguồn").isEqualTo("en");
        generate(ownerA, "a", Map.of("courseId", course, "lessonId", lesson, "types", List.of("MCQ"), "contentLanguage", "fr")).andExpect(status().isBadRequest());
    }

    @Test
    void aWritingTaskOfAnExamIsWrittenInEnglishAndItsAiGuideIsSavedWithTheActivity() throws Exception {
        Map<String, Object> exam = Map.of("courseId", course, "lessonId", examLesson, "types", List.of("WRITING", "MCQ"), "topic", "Du lịch", "contentLanguage", "vi", "writingTask", "TOEIC_SW/TOEIC_W_OPINION_ESSAY");
        // Đề có hình, dạng lạ, hay lượt không có bài viết: từ chối trước khi tốn lượt.
        for (String bad : List.of("TOEIC_SW/TOEIC_W_PICTURE_SENTENCE", "IELTS_ACADEMIC/IELTS_TASK_1", "IELTS_ACADEMIC", "X/Y")) {
            Map<String, Object> wrong = new java.util.HashMap<>(exam);
            wrong.put("writingTask", bad);
            generate(ownerA, "a", wrong).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        Map<String, Object> noWriting = new java.util.HashMap<>(exam);
        noWriting.put("types", List.of("MCQ"));
        generate(ownerA, "a", noWriting).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        UUID job = UUID.fromString(body(generate(ownerA, "a", exam).andExpect(status().isAccepted())).get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        org.mockito.ArgumentCaptor<AiGateway.ActivityDraftInput> sent = org.mockito.ArgumentCaptor.forClass(AiGateway.ActivityDraftInput.class);
        org.mockito.Mockito.verify(gateway, org.mockito.Mockito.times(2)).generateActivity(org.mockito.ArgumentMatchers.any(), sent.capture());
        assertThat(sent.getAllValues().get(0).examTask()).isEqualTo(new AiGateway.ExamTask("TOEIC_SW", "TOEIC_W_OPINION_ESSAY"));
        assertThat(sent.getAllValues().get(0).contentLanguage()).isEqualTo("en");
        assertThat(sent.getAllValues().get(1).examTask()).as("chỉ bài viết").isNull();
        assertThat(sent.getAllValues().get(1).contentLanguage()).isEqualTo("vi");

        JsonNode done = body(staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.drafts.length()").value(2)));
        staff(post(base() + "/lessons/" + examLesson + "/activities/batch"), ownerA, "a", Map.of("activities", List.of(draftOf(done, 0)))).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT content #>> '{aiGuide,taskType}' FROM activities WHERE lesson_id = ?", String.class, examLesson)).isEqualTo("TOEIC_W_OPINION_ESSAY");
    }

    @Test
    void speakingFreeSpeakingAndWritingAreWrittenForANormalLessonAndTheSpokenOnesInEnglish() throws Exception {
        Map<String, Object> lessonRequest = Map.of("courseId", course, "lessonId", lesson, "types", List.of("SPEAKING", "TALK", "WRITING"), "topic", "Du lịch", "contentLanguage", "vi",
                "talkTask", "IELTS_ACADEMIC/IELTS_PART_1");
        // Đề có tranh, dạng của bài viết, dạng lạ, hay lượt không có bài nói tự do: từ chối trước khi tốn lượt.
        for (String bad : List.of("TOEIC_SW/TOEIC_S_DESCRIBE_PICTURE", "CAMBRIDGE_A2_KEY/EMAIL", "IELTS_ACADEMIC", "X/Y")) {
            Map<String, Object> wrong = new java.util.HashMap<>(lessonRequest);
            wrong.put("talkTask", bad);
            generate(ownerA, "a", wrong).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        Map<String, Object> noTalk = new java.util.HashMap<>(lessonRequest);
        noTalk.put("types", List.of("SPEAKING"));
        generate(ownerA, "a", noTalk).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        UUID job = UUID.fromString(body(generate(ownerA, "a", lessonRequest).andExpect(status().isAccepted())).get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        org.mockito.ArgumentCaptor<AiGateway.ActivityDraftInput> sent = org.mockito.ArgumentCaptor.forClass(AiGateway.ActivityDraftInput.class);
        verify(gateway, times(3)).generateActivity(any(), sent.capture());
        assertThat(sent.getAllValues()).extracting(AiGateway.ActivityDraftInput::requestedType).containsExactly("SPEAKING", "TALK", "WRITING");
        assertThat(sent.getAllValues()).extracting(AiGateway.ActivityDraftInput::contentLanguage).as("máy chấm nói chỉ chấm tiếng Anh").containsExactly("en", "en", "vi");
        assertThat(sent.getAllValues()).extracting(AiGateway.ActivityDraftInput::examTask).containsExactly(null, new AiGateway.ExamTask("IELTS_ACADEMIC", "IELTS_PART_1"), null);

        JsonNode done = body(staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.drafts.length()").value(3)));
        staff(post(base() + "/lessons/" + lesson + "/activities/batch"), ownerA, "a", Map.of("activities", List.of(draftOf(done, 0), draftOf(done, 1), draftOf(done, 2)))).andExpect(status().isCreated());
        assertThat(jdbc.queryForList("SELECT type FROM activities WHERE lesson_id = ? ORDER BY position", String.class, lesson)).containsExactly("SPEAKING", "TALK", "WRITING");
        assertThat(jdbc.queryForObject("SELECT content ->> 'taskType' FROM activities WHERE lesson_id = ? AND type = 'TALK'", String.class, lesson)).isEqualTo("IELTS_PART_1");
    }

    @Test
    void ifEveryActivityFailsTheJobRetriesThenFailsAndKeepsNoSource() throws Exception {
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ"), "fail")).andExpect(status().isAccepted())).get("id").asText());
        for (int attempt = 1; attempt <= StudioJobProcessor.MAX_ATTEMPTS; attempt++) {
            assertThat(processor.runOnce()).as("lần " + attempt).isTrue();
            if (attempt < StudioJobProcessor.MAX_ATTEMPTS) {
                // Chờ chưa tới hạn thì chưa nhận lại; kéo hạn về hiện tại để thử tiếp.
                assertThat(processor.runOnce()).isFalse();
                assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs", String.class)).isEqualTo("PENDING");
                assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs", String.class)).as("còn thử lại thì còn giữ nguồn").isNotNull();
                jdbc.update("UPDATE ai_studio_jobs SET next_attempt_at = now()");
            }
        }
        staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.errorCode").value("UPSTREAM_ERROR"))
                .andExpect(jsonPath("$.drafts.length()").value(0)).andExpect(jsonPath("$.failed[0].errorCode").value("UPSTREAM_ERROR"));
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs", String.class)).isNull();
        // Job hỏng giải phóng chỗ: trung tâm yêu cầu tiếp được.
        generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted());
    }

    @Test
    void anAiAnswerThatBreaksTheContentFormatIsDroppedNotSaved() throws Exception {
        doThrow(new AssertionError("không dùng")).when(gateway).available();
        org.mockito.Mockito.reset(gateway);
        org.mockito.Mockito.doReturn(true).when(gateway).available();
        org.mockito.Mockito.doReturn(new AiGateway.GeneratedActivity("MCQ", "Sai", null, null, json.readTree("{\"prompt\":[],\"options\":[]}"))).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(generate(ownerA, "a", request(List.of("MCQ"), "Cats")).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs WHERE id = ?", String.class, job)).as("lần đầu: không bài nào dùng được thì thử lại").isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT result::text FROM ai_studio_jobs WHERE id = ?", String.class, job)).contains("INVALID_OUTPUT");
        org.mockito.Mockito.reset(gateway);
    }

    @Test
    void aFileIsReadByTheAiServiceInsideTheRequestAndOnlyItsTextIsKept() throws Exception {
        // Bản giả của cổng AI chỉ đọc file chữ; bộ đọc PDF, Office thật nằm ở ai-service (HttpAiGatewayTest kiểm hợp đồng).
        MockMultipartFile request = new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE, json.writeValueAsBytes(request(List.of("FLASHCARD"), null)));
        MockMultipartFile file = new MockMultipartFile("file", "bai.txt", "text/plain", "Dolphins are mammals that live in the sea.".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/admin/ai/generate").file(request).file(file).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs", String.class)).contains("Dolphins are mammals");
        jdbc.update("DELETE FROM ai_studio_jobs");
        // Ảnh (không có chữ để đọc): báo loại file chưa hỗ trợ.
        MockMultipartFile fake = new MockMultipartFile("file", "anh.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});
        mvc.perform(multipart("/api/admin/ai/generate").file(request).file(fake).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_TYPE_UNSUPPORTED"));
        // File chữ rỗng: báo nguồn không có chữ.
        MockMultipartFile blank = new MockMultipartFile("file", "trong.txt", "text/plain", "  \n ".getBytes());
        mvc.perform(multipart("/api/admin/ai/generate").file(request).file(blank).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SOURCE_EMPTY"));
        // Ai-service hỏng: 502 riêng, không tạo job.
        org.mockito.Mockito.reset(gateway);
        org.mockito.Mockito.doReturn(true).when(gateway).available();
        org.mockito.Mockito.doReturn(true).when(gateway).canGenerate();
        org.mockito.Mockito.doThrow(new AiGatewayException("UPSTREAM_ERROR", "x")).when(gateway).extractText(any(), any(), any(), any());
        mvc.perform(multipart("/api/admin/ai/generate").file(request).file(file).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("FILE_EXTRACT_FAILED"));
        // PDF scan quá số trang mỗi lần đọc: "thử lại sau" không bao giờ được, phải bảo tách file.
        org.mockito.Mockito.doThrow(new AiGatewayException("TOO_MANY_PAGES", "x")).when(gateway).extractText(any(), any(), any(), any());
        mvc.perform(multipart("/api/admin/ai/generate").file(request).file(file).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SOURCE_TOO_MANY_PAGES"));
        // File trên 30MB: ai-service chỉ nhận PDF có chữ. Lý do khác nhau thì cách sửa khác nhau, không gộp thành "file hỏng".
        MockMultipartFile scan = new MockMultipartFile("file", "scan.pdf", "application/pdf", "%PDF-1.7 x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        org.mockito.Mockito.doThrow(new AiGatewayException("FILE_TOO_LARGE", "x")).when(gateway).extractText(any(), any(), any(), any());
        mvc.perform(multipart("/api/admin/ai/generate").file(request).file(file).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SOURCE_NOT_PDF_TOO_LARGE"));
        mvc.perform(multipart("/api/admin/ai/generate").file(request).file(scan).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SOURCE_SCAN_TOO_LARGE"));
        for (String slow : List.of("UPLOAD_TIMEOUT", "EXTRACT_TIMEOUT")) {
            org.mockito.Mockito.doThrow(new AiGatewayException(slow, "x")).when(gateway).extractText(any(), any(), any(), any());
            mvc.perform(multipart("/api/admin/ai/generate").file(request).file(file).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                    .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("SOURCE_READ_TIMEOUT"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
        org.mockito.Mockito.reset(gateway);
    }

    @Test
    void oldFinishedJobsAreCleanedUp() {
        UUID staff = jdbc.queryForObject("SELECT id FROM staff_users LIMIT 1", UUID.class);
        jdbc.update("""
                INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, lesson_id, status, finished_at, created_at)
                VALUES (?, ?, ?, ?, 'DONE', now() - interval '8 days', now() - interval '8 days'), (?, ?, ?, ?, 'DONE', now() - interval '1 day', now() - interval '1 day')""",
                centerA, staff, course, lesson, centerA, staff, course, lesson);
        // Dùng cùng đường dọn của AiMaintenance.
        // (bean package-private: lấy qua ApplicationContext)
        maintenance.runOnce();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isEqualTo(1);
    }

    @Autowired
    AiMaintenance maintenance;

    // ── Helpers ───────────────────────────────────────────────────────────────

    @Test
    void aDocumentReadOnlyInPartIsReportedWithHowMuchOfEachSourceWasUsed() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'ai.studio_source_max_chars'");
        try {
            MockMultipartFile request = new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE, json.writeValueAsBytes(request(List.of("FLASHCARD"), "Sharks are fish.")));
            MockMultipartFile file = new MockMultipartFile("file", "a".repeat(120) + ".txt", "text/plain", "x".repeat(1_500).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            UUID job = UUID.fromString(body(mvc.perform(multipart("/api/admin/ai/generate").file(request).file(file).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                    .andExpect(status().isAccepted())).get("id").asText());
            // Chữ dán ngắn giữ nguyên, file dài nhận phần còn lại của trần: chỉ file bị báo.
            staff(get("/api/admin/ai/jobs/" + job), ownerA, "a", null).andExpect(jsonPath("$.sourceCut.length()").value(1)).andExpect(jsonPath("$.sourceCut[0].name").value("a".repeat(96) + ".txt"))
                    .andExpect(jsonPath("$.sourceCut[0].used").value(1_000 - 2 - 16)).andExpect(jsonPath("$.sourceCut[0].total").value(1_500)).andExpect(jsonPath("$.sourceCut[0].skippedPages").value(0));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '500000' WHERE key = 'ai.studio_source_max_chars'");
        }
    }

    private Map<String, Object> request(List<String> types, String source) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("courseId", course);
        body.put("lessonId", lesson);
        body.put("types", types);
        if (source != null) {
            body.put("sourceText", source);
        }
        return body;
    }

    private Map<String, Object> draftOf(JsonNode job, int index) throws Exception {
        JsonNode draft = job.at("/drafts/" + index);
        Map<String, Object> out = new java.util.HashMap<>();
        out.put("type", draft.get("type").asText());
        out.put("title", draft.get("title").asText());
        out.put("points", draft.get("points").isNull() ? null : draft.get("points").asInt());
        out.put("content", draft.get("content"));
        return out;
    }

    private ResultActions generate(Cookie by, String suffix, Object body) throws Exception {
        return staff(post("/api/admin/ai/generate"), by, suffix, body);
    }

    @Test
    void aSpeakingSentenceIsCheckedWhileTheTeacherWritesIt() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        String url = "/api/admin/ai/pronunciation/check";
        staff(post(url), ownerA, "a", Map.of("text", "I have 3 cats")).andExpect(status().isOk())
                .andExpect(jsonPath("$.checked").value(true)).andExpect(jsonPath("$.supported").value(false)).andExpect(jsonPath("$.unsupportedWords[0]").value("3"));
        // Người của trung tâm khác không dùng được cửa này ở host của A.
        staff(post(url), ownerB, "a", Map.of("text", "I like cats")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        staff(post(url), ownerA, "a", Map.of("text", " ")).andExpect(status().isBadRequest());
        // Máy chấm chưa nối hay lỗi: không chặn giáo viên.
        org.mockito.Mockito.doThrow(new AiGatewayException("NOT_CONFIGURED", "hỏng")).when(gateway).checkSentence(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        staff(post(url), ownerA, "a", Map.of("text", "I like cats")).andExpect(status().isOk()).andExpect(jsonPath("$.checked").value(false)).andExpect(jsonPath("$.supported").value(true));
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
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
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("DELETE FROM ai_studio_jobs");
        jdbc.update("DELETE FROM rate_limits");
    }
}
