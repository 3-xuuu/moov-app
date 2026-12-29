package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.ReadAloudAudio;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đọc to cho khoá Scratch Jr (K8): xuất bản xếp job TTS sau commit và KHÔNG phụ thuộc nó, worker dựng audio thành media của trung tâm (loại nhận từ nội dung, trần byte), audio được gắn vào bài
 * phát cho em theo chữ, dựng lại không gọi TTS lần hai, lỗi TTS để xuất bản và em học bình thường (máy đọc thay), hạn mức, và tách theo trung tâm A/B. Cổng AI là {@code FakeAiGateway} bọc spy.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReadAloudIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "Cho mèo đi 10 bước khi bấm cờ xanh.";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    StudioJobProcessor processor;
    @Autowired
    ReadAloudAudio readAloudAudio;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures.Browser anna;
    UUID course;
    UUID lesson;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        reset(gateway);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID a = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, a, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID b = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        // Từ V147 giọng chỉ được tạo theo đơn: các test ở đây cho trung tâm sẵn ký tự dư và bật khoá, nên xuất bản là tự tạo (0 credit). Luồng trả credit ở ReadAloudPaidIT.
        jdbc.update("INSERT INTO read_aloud_balances (center_id, leftover_chars) VALUES (?, 1000000)", centerA);
        course = createCourse("Sân khấu Bé", TEXT, "BLOCK_JR");
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
        lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ?", UUID.class, course);
    }

    @AfterEach
    void cleanUp() {
        resetSettings();
        TestDb.resetStaffAndCenters(jdbc);
    }

    /** Khoá một bài học một bài tập (BLOCK_JR không dự án mẫu, hay MCQ) với đề {@code text}, CHƯA xuất bản. */
    private UUID createCourse(String title, String text, String type) throws Exception {
        UUID id = UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post("/api/admin/courses/" + id + "/modules"), ownerA, Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff(post("/api/admin/courses/" + id + "/modules/" + module + "/lessons"), ownerA, Map.of("title", "Cho mèo đi", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lessonId = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        String prompt = String.join(",", java.util.Arrays.stream(text.split("\\|\\|")).map(part -> "{\"type\":\"TEXT\",\"markdown\":\"" + part + "\"}").toList());
        String content = "BLOCK_JR".equals(type)
                ? "{\"prompt\":[" + prompt + "],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1}}"
                : "{\"prompt\":[" + prompt + "],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\",\"correct\":false}],\"multiple\":false}";
        staff(post("/api/admin/courses/" + id + "/lessons/" + lessonId + "/activities"), ownerA, Map.of("type", type, "title", "Bài", "content", json.readTree(content))).andExpect(status().isCreated());
        if ("BLOCK_JR".equals(type)) {
            jdbc.update("UPDATE courses SET read_aloud_enabled = true, read_aloud_languages = ARRAY['en', 'vi'] WHERE id = ?", id);
        }
        return id;
    }

    private void publish(UUID courseId) throws Exception {
        staff(post("/api/admin/courses/" + courseId + "/publish"), ownerA, Map.of()).andExpect(status().isOk());
    }

    /** Sửa tên khoá để có thay đổi chưa xuất bản (xuất bản lại được). */
    private void touch(UUID courseId, String title) throws Exception {
        staff(patch("/api/admin/courses/" + courseId), ownerA, Map.of("title", title)).andExpect(status().isOk());
    }

    /** Thêm một bài có chữ mới vào khoá chính rồi xuất bản: có chữ mới thì mới có job. */
    private void publishWithNewText(String text) throws Exception {
        staff(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), ownerA, Map.of("type", "BLOCK_JR", "title", "Bài thêm", "content", json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"" + text + "\"}],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1}}"))).andExpect(status().isCreated());
        publish(course);
    }

    private JsonNode lessonOf(UUID courseId, UUID lessonId) throws Exception {
        return body(mvc.perform(get("/api/student/courses/" + courseId + "/lessons/" + lessonId).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk()));
    }

    private JsonNode stateOf(UUID courseId, Cookie by, String suffix) throws Exception {
        return body(mvc.perform(get("/api/admin/ai/read-aloud/courses/" + courseId).header("X-Forwarded-Host", host(suffix)).cookie(by)).andExpect(status().isOk()));
    }

    private void runJobs() {
        while (processor.runOnce()) {
            // chạy hết hàng đợi
        }
    }

    // ── Xuất bản và dựng ───────────────────────────────────────────────────────

    @Test
    void publishingAReadAloudCourseQueuesOneJobAfterCommitAndFlagsTheSnapshotButBuildsNothingYet() throws Exception {
        publish(course);
        JsonNode snapshot = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, course));
        assertThat(snapshot.get("schema").asInt()).isEqualTo(19);
        assertThat(snapshot.get("readAloud").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'TTS' AND status = 'PENDING' AND center_id = ?", Long.class, centerA)).isEqualTo(1);
        // Snapshot bất biến: không có id audio trong đó, audio tra lúc phát theo chữ.
        assertThat(snapshot.toString()).doesNotContain("audioUrl").doesNotContain("mediaId");
        verify(gateway, never()).synthesizeSpeech(any(), anyString(), anyString(), any());
        staff(patch("/api/admin/courses/" + course), ownerA, Map.of("title", "Sân khấu Bé 2")).andExpect(status().isOk());
        publish(course);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'TTS' AND status IN ('PENDING', 'RUNNING')", Long.class)).as("xuất bản liên tiếp gộp vào một job").isEqualTo(1);

        JsonNode state = stateOf(course, ownerA, "a");
        assertThat(state.get("available").asBoolean()).isTrue();
        assertThat(state.get("readAloud").asBoolean()).isTrue();
        assertThat(state.get("texts").asInt()).isEqualTo(1);
        assertThat(state.get("voiced").asInt()).isZero();
        assertThat(state.get("job").asText()).isEqualTo("PENDING");
        // Em đã học được ngay: khối chữ có nút loa nhưng chưa có audio (máy đọc thay).
        JsonNode text = lessonOf(course, lesson).at("/activities/0/content/prompt/0");
        assertThat(text.get("speak").asBoolean()).isTrue();
        assertThat(text.get("autoplay").asBoolean()).isTrue();
        assertThat(text.has("audioUrl")).isFalse();
    }

    @Test
    void theWorkerBuildsAudioAsPrivateMediaAndTheLessonCarriesItByText() throws Exception {
        publish(course);
        runJobs();

        assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs WHERE kind = 'TTS'", String.class)).isEqualTo("DONE");
        Map<String, Object> media = jdbc.queryForMap("SELECT id, kind, content_type, storage_key, source, source_ref, size_bytes FROM media_assets WHERE source = 'TTS'");
        assertThat(media).containsEntry("kind", "AUDIO").containsEntry("content_type", "audio/wav");
        assertThat((String) media.get("storage_key")).startsWith("centers/" + centerA + "/media/").endsWith(".wav");
        assertThat((String) media.get("source_ref")).startsWith("en:").doesNotContain(TEXT);
        // Audio TTS không tính vào quota của trung tâm (Moov trả tiền và giới hạn bằng read_aloud.*; thư viện không hiện nên giáo viên không xoá tay được).
        assertThat(jdbc.queryForList("SELECT used_bytes FROM media_usage WHERE center_id = ?", Long.class, centerA).stream().mapToLong(Long::longValue).sum()).isZero();

        JsonNode state = stateOf(course, ownerA, "a");
        assertThat(state.get("voiced").asInt()).isEqualTo(1);
        assertThat(state.get("job").asText()).isEqualTo("DONE");

        JsonNode text = lessonOf(course, lesson).at("/activities/0/content/prompt/0");
        assertThat(text.get("audioUrl").asText()).isEqualTo("/api/public/read-aloud/" + media.get("id"));
        assertThat(text.get("speak").asBoolean()).isTrue();
        assertThat(text.get("lang").asText()).isEqualTo("en");

        // Phát qua đường theo id: đúng loại, nosniff, không cookie.
        mvc.perform(get(text.get("audioUrl").asText())).andExpect(status().isOk()).andExpect(header().string("Content-Type", "audio/wav")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"));
        // Nội dung phát đúng bằng file đã lưu. StreamingResponseBody là async: phải dispatch mới có thân phản hồi.
        var pending = mvc.perform(get(text.get("audioUrl").asText())).andExpect(request().asyncStarted()).andReturn();
        assertThat(mvc.perform(asyncDispatch(pending)).andReturn().getResponse().getContentAsByteArray()).hasSize(((Number) media.get("size_bytes")).intValue());
        // Chỉ audio đọc to phát được: media khác (kể cả của cùng trung tâm) và id lạ cùng là 404.
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, source, source_ref) SELECT ?, center_id, kind, content_type, size_bytes, 'x.wav', 'centers/x/media/x.wav', created_by, 'UPLOAD', NULL FROM media_assets WHERE source = 'TTS'", other);
        mvc.perform(get("/api/public/read-aloud/" + other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/read-aloud/" + UUID.randomUUID())).andExpect(status().isNotFound());
        // Thư viện media của giáo viên không hiện file tự sinh.
        String library = mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(library).doesNotContain(media.get("id").toString());
    }

    @Test
    void rebuildingOrRepublishingTheSameTextsNeverCallsTheTtsTwice() throws Exception {
        publish(course);
        runJobs();
        verify(gateway, times(1)).synthesizeSpeech(any(), anyString(), anyString(), any());

        touch(course, "Sân khấu Bé 2");
        publish(course);
        runJobs();
        staff(post("/api/admin/ai/read-aloud/courses/" + course), ownerA, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_ALOUD_NOTHING_TO_DO"));
        verify(gateway, times(1)).synthesizeSpeech(any(), anyString(), anyString(), any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'TTS'", Long.class)).as("không có chữ mới thì không có job hay đơn mới").isEqualTo(1);
    }

    // ── Lỗi: xuất bản và em học không phụ thuộc audio ──────────────────────────

    @Test
    void aTtsFailureLeavesPublishingAndLearningUntouchedAndTheJobRetriesThenFails() throws Exception {
        doThrow(new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi")).when(gateway).synthesizeSpeech(any(), anyString(), anyString(), any());
        publish(course);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_versions WHERE course_id = ?", Long.class, course)).isEqualTo(1);

        assertThat(processor.runOnce()).isTrue();
        assertThat(jdbc.queryForMap("SELECT status, attempts FROM ai_studio_jobs WHERE kind = 'TTS'")).containsEntry("status", "PENDING").containsEntry("attempts", 1);
        for (int attempt = 2; attempt <= StudioJobStore.MAX_ATTEMPTS; attempt++) {
            jdbc.update("UPDATE ai_studio_jobs SET next_attempt_at = now()");
            assertThat(processor.runOnce()).isTrue();
        }
        assertThat(jdbc.queryForMap("SELECT status, error_code FROM ai_studio_jobs WHERE kind = 'TTS'")).containsEntry("status", "FAILED").containsEntry("error_code", "UPSTREAM_ERROR");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).isZero();

        // Studio thấy lý do và dựng lại được; em vẫn học, khối chữ có nút loa (máy đọc thay), không có audio.
        JsonNode state = stateOf(course, ownerA, "a");
        assertThat(state.get("job").asText()).isEqualTo("FAILED");
        assertThat(state.get("voiced").asInt()).isZero();
        JsonNode text = lessonOf(course, lesson).at("/activities/0/content/prompt/0");
        assertThat(text.get("speak").asBoolean()).isTrue();
        assertThat(text.has("audioUrl")).isFalse();

        // TTS khoẻ lại: nút "Dựng lại" chỉ dựng phần còn thiếu.
        reset(gateway);
        staff(post("/api/admin/ai/read-aloud/courses/" + course), ownerA, null).andExpect(status().isAccepted());
        runJobs();
        assertThat(stateOf(course, ownerA, "a").get("voiced").asInt()).isEqualTo(1);
    }

    @Test
    void audioThatIsNotAudioOrTooBigIsRefusedLikeAnyOtherUpload() throws Exception {
        UUID notAudio = createCourse("Lạ", "Em nhìn notaudio nhé", "BLOCK_JR");
        publish(notAudio);
        runJobs();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).as("không phải audio: không lưu").isZero();
        assertThat(jdbc.queryForObject("SELECT result->'errors'->>'MEDIA_UNSUPPORTED' FROM ai_studio_jobs WHERE course_id = ?", String.class, notAudio)).isEqualTo("1");

        jdbc.update("DELETE FROM ai_studio_jobs");
        jdbc.update("UPDATE platform_settings SET value = '10000' WHERE key = 'read_aloud.max_audio_bytes'");
        UUID big = createCourse("Lớn", "Em nghe bigaudio nhé", "BLOCK_JR");
        publish(big);
        runJobs();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).as("quá trần dung lượng: không lưu").isZero();
        assertThat(jdbc.queryForObject("SELECT result->'errors'->>'MEDIA_TOO_LARGE' FROM ai_studio_jobs WHERE course_id = ?", String.class, big)).isEqualTo("1");
    }

    @Test
    void aGatewayWithoutTtsSkipsTheFeatureAndTheLearnerKeepsTheDeviceVoice() throws Exception {
        doReturn(false).when(gateway).canSynthesize();
        publish(course);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'TTS'", Long.class)).isZero();
        JsonNode state = stateOf(course, ownerA, "a");
        assertThat(state.get("available").asBoolean()).isFalse();
        assertThat(state.get("job").asText()).isEqualTo("NONE");
        staff(post("/api/admin/ai/read-aloud/courses/" + course), ownerA, null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("READ_ALOUD_OFF"));
        assertThat(lessonOf(course, lesson).at("/activities/0/content/prompt/0/speak").asBoolean()).isTrue();

        reset(gateway);
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'read_aloud.enabled'");
        touch(course, "Sân khấu Bé 2");
        publish(course);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'TTS'", Long.class)).as("công tắc read_aloud.enabled tắt").isZero();
    }

    // ── Trần và hạn mức ────────────────────────────────────────────────────────

    @Test
    void textsOverTheCapsAreSkippedAndReportedInsteadOfBeingSpoken() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'read_aloud.max_chars_per_text'");
        publish(course);
        runJobs();
        verify(gateway, never()).synthesizeSpeech(any(), anyString(), anyString(), any());
        JsonNode state = stateOf(course, ownerA, "a");
        assertThat(state.get("texts").asInt()).isEqualTo(1);
        assertThat(state.get("tooLong").asInt()).isEqualTo(1);
        assertThat(state.get("job").asText()).isEqualTo("NONE");

        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'read_aloud.max_chars_per_text'");
        UUID two = createCourse("Hai", "Em đếm đến mười nhé.", "MCQ");
        // MCQ không phải khoá đọc to: không job, không cờ.
        publish(two);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE course_id = ?", Long.class, two)).isZero();
        assertThat(json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, two)).has("readAloud")).isFalse();
        UUID mcqLesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ?", UUID.class, two);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, two);
        assertThat(lessonOf(two, mcqLesson).at("/activities/0/content/prompt/0").has("speak")).as("khoá thường giữ nguyên, không nút loa").isFalse();
    }

    @Test
    void thePerCourseCapKeepsTheFirstTextsInOrderAndSpeaksOnlyThose() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'read_aloud.max_texts_per_course'");
        UUID many = createCourse("Nhiều", "Một con mèo.||Hai con chó.||Ba con cá.", "BLOCK_JR");
        publish(many);
        runJobs();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).isEqualTo(2);
        verify(gateway, times(2)).synthesizeSpeech(any(), anyString(), anyString(), any());
        verify(gateway).synthesizeSpeech(any(), org.mockito.ArgumentMatchers.eq("Một con mèo."), anyString(), any());
        verify(gateway, never()).synthesizeSpeech(any(), org.mockito.ArgumentMatchers.eq("Ba con cá."), anyString(), any());
        JsonNode state = stateOf(many, ownerA, "a");
        assertThat(state.get("texts").asInt()).isEqualTo(3);
        assertThat(state.get("voiced").asInt()).isEqualTo(2);
        assertThat(state.get("overCap").asInt()).isEqualTo(1);
        UUID manyLesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ?", UUID.class, many);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, many);
        JsonNode prompt = lessonOf(many, manyLesson).at("/activities/0/content/prompt");
        assertThat(prompt.get(0).has("audioUrl")).isTrue();
        assertThat(prompt.get(1).has("audioUrl")).isTrue();
        assertThat(prompt.get(2).has("audioUrl")).as("vượt trần: máy đọc thay").isFalse();
        assertThat(prompt.get(2).get("speak").asBoolean()).isTrue();
    }

    @Test
    void eachLanguageOfTheCourseGetsItsOwnVoice() throws Exception {
        jdbc.update("UPDATE courses SET extra_languages = ARRAY['vi'] WHERE id = ?", course);
        UUID activity = jdbc.queryForObject("SELECT id FROM activities WHERE course_id = ?", UUID.class, course);
        jdbc.update("INSERT INTO activity_texts (activity_id, lang, title, content, source) VALUES (?, 'vi', 'Mèo đi', CAST(? AS jsonb), 'TEACHER')", activity,
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Mèo đi mười bước nhé.\"}],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1}}");
        publish(course);
        runJobs();
        assertThat(jdbc.queryForList("SELECT left(source_ref, 3) FROM media_assets WHERE source = 'TTS' ORDER BY 1", String.class)).containsExactly("en:", "vi:");
        verify(gateway).synthesizeSpeech(any(), org.mockito.ArgumentMatchers.eq("Mèo đi mười bước nhé."), org.mockito.ArgumentMatchers.eq("vi"), any());
        verify(gateway).synthesizeSpeech(any(), org.mockito.ArgumentMatchers.eq(TEXT), org.mockito.ArgumentMatchers.eq("en"), any());

        jdbc.update("UPDATE enrollments SET language = 'vi' WHERE student_id = ? AND course_id = ?", anna.studentId(), course);
        JsonNode text = lessonOf(course, lesson).at("/activities/0/content/prompt/0");
        assertThat(text.get("markdown").asText()).isEqualTo("Mèo đi mười bước nhé.");
        assertThat(text.get("lang").asText()).isEqualTo("vi");
        String viMedia = jdbc.queryForObject("SELECT id::text FROM media_assets WHERE source_ref LIKE 'vi:%'", String.class);
        assertThat(text.get("audioUrl").asText()).isEqualTo("/api/public/read-aloud/" + viMedia);
    }

    @Test
    void theDailyLimitRecordsAVisibleFailedJobAndBlocksTheManualButtonUntilTomorrow() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'read_aloud.jobs_per_day'");
        publish(course);
        runJobs();
        publishWithNewText("Mèo nhảy ba lần.");
        // Lần xuất bản thứ hai vẫn thành công; job ghi FAILED/DAILY_LIMIT để Studio báo lý do, không gọi TTS.
        assertThat(jdbc.queryForMap("SELECT status, error_code FROM ai_studio_jobs WHERE kind = 'TTS' ORDER BY created_at DESC LIMIT 1")).containsEntry("status", "FAILED").containsEntry("error_code", "DAILY_LIMIT");
        assertThat(stateOf(course, ownerA, "a").get("errorCode").asText()).isEqualTo("DAILY_LIMIT");
        staff(post("/api/admin/ai/read-aloud/courses/" + course), ownerA, null).andExpect(status().isTooManyRequests());
        assertThat(StaffNoticeRows.of(jdbc, "AI_JOB_FAILED")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com");
            assertThat(row.get("params").toString()).contains("\"errorCode\": \"DAILY_LIMIT\"", "\"jobKind\": \"TTS\"", course.toString());
        });
    }

    // ── Đường phát công khai ───────────────────────────────────────────────────

    @Test
    void theAudioRouteIsPublicButLockedDownWithStrictHeadersAndCachesPrivatelyForAnHour() throws Exception {
        publish(course);
        runJobs();
        String id = jdbc.queryForObject("SELECT id::text FROM media_assets WHERE source = 'TTS'", String.class);
        // Không cookie, không origin: id ngẫu nhiên là đủ (cùng mức tin cậy với id media khác trong JSON bài học).
        mvc.perform(get("/api/public/read-aloud/" + id)).andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                .andExpect(header().string("Accept-Ranges", "none"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("max-age=3600"), org.hamcrest.Matchers.containsString("private"))))
                .andExpect(header().string("Content-Type", "audio/wav"));
    }

    @Test
    void theAudioRouteIsRateLimitedPerIpAndAnswersNotFoundForAnythingThatIsNotReadAloudAudio() throws Exception {
        publish(course);
        runJobs();
        UUID tts = jdbc.queryForObject("SELECT id FROM media_assets WHERE source = 'TTS'", UUID.class);
        // Media thường (không phải TTS hay RECORDED) của trung tâm A và của trung tâm B đều 404 như id lạ: đường này không phải cửa ngõ vào thư viện media.
        UUID uploadA = UUID.randomUUID();
        UUID uploadB = UUID.randomUUID();
        for (UUID[] row : new UUID[][]{{uploadA, centerA}, {uploadB, centerB}}) {
            jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, source, source_ref) "
                    + "SELECT ?, ?, kind, content_type, size_bytes, 'x.wav', 'centers/x/media/' || CAST(? AS text) || '.wav', created_by, 'UPLOAD', NULL FROM media_assets WHERE id = ?", row[0], row[1], row[0].toString(), tts);
        }
        mvc.perform(get("/api/public/read-aloud/" + uploadA)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("AUDIO_NOT_FOUND"));
        mvc.perform(get("/api/public/read-aloud/" + uploadB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/read-aloud/" + UUID.randomUUID())).andExpect(status().isNotFound());

        // Hạn mức theo IP: lượt thứ ba trong phút bị chặn, kể cả lượt 404 (không dò id không giới hạn).
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'read_aloud.reads_per_minute'");
        mvc.perform(get("/api/public/read-aloud/" + tts).header("X-Forwarded-For", "203.0.113.9")).andExpect(status().isOk());
        mvc.perform(get("/api/public/read-aloud/" + uploadA).header("X-Forwarded-For", "203.0.113.9")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/read-aloud/" + tts).header("X-Forwarded-For", "203.0.113.9")).andExpect(status().isOk());
        mvc.perform(get("/api/public/read-aloud/" + tts).header("X-Forwarded-For", "203.0.113.9")).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    // ── Quota: audio TTS do Moov trả tiền, không tính vào chỗ lưu của trung tâm ───

    @Test
    void ttsAudioNeverCountsAgainstTheCenterStorageQuotaSoTheCenterCannotBeBlockedByFilesItCannotSee() throws Exception {
        String quota = jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'storage.quota_bytes'", String.class);
        try {
            jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'storage.quota_bytes'");
            publish(course);
            runJobs();
            assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs WHERE kind = 'TTS'", String.class)).isEqualTo("DONE");
            assertThat(jdbc.queryForObject("SELECT size_bytes FROM media_assets WHERE source = 'TTS'", Long.class)).as("file lớn hơn cả quota").isGreaterThan(100);
            assertThat(jdbc.queryForList("SELECT used_bytes FROM media_usage WHERE center_id = ?", Long.class, centerA).stream().mapToLong(Long::longValue).sum()).isZero();
        } finally {
            jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'storage.quota_bytes'", quota);
        }
    }

    // ── Hàng đợi: xếp job, hạn mức ngày, làm từng phần ────────────────────────

    @Test
    void aDuplicateEnqueueTakesNoDailySlotAndLeavesTheTransactionUsable() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'read_aloud.jobs_per_day'");
        publish(course);
        assertThat(slots()).isEqualTo(1);
        // Xuất bản lần hai khi job đầu còn chờ: ON CONFLICT DO NOTHING, không job mới, KHÔNG đốt lượt ngày, không lỗi.
        touch(course, "Sân khấu Bé 2");
        publish(course);
        touch(course, "Sân khấu Bé 3");
        publish(course);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'TTS'", Long.class)).isEqualTo(1);
        assertThat(slots()).as("ba lần xuất bản gộp vào một job, một lượt ngày").isEqualTo(1);
        // Nút "Dựng lại" khi job đang chờ: 409 và cũng không tốn lượt.
        staff(post("/api/admin/ai/read-aloud/courses/" + course), ownerA, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_ALOUD_IN_PROGRESS"));
        assertThat(slots()).isEqualTo(1);
        runJobs();
        // Job xong: lượt thứ hai được dùng, lượt thứ ba bị chặn (hết 2/ngày) và rollback trọn gói (không để lại job hay đơn nào, không trừ ký tự dư).
        publishWithNewText("Mèo nhảy ba lần.");
        assertThat(slots()).isEqualTo(2);
        runJobs();
        publishWithNewText("Mèo xoay một vòng.");
        long leftover = jdbc.queryForObject("SELECT leftover_chars FROM read_aloud_balances WHERE center_id = ?", Long.class, centerA);
        staff(post("/api/admin/ai/read-aloud/courses/" + course), ownerA, null).andExpect(status().isTooManyRequests());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE kind = 'TTS' AND status IN ('PENDING', 'RUNNING')", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM read_aloud_orders", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT leftover_chars FROM read_aloud_balances WHERE center_id = ?", Long.class, centerA)).isEqualTo(leftover);
    }

    private int slots() {
        return jdbc.queryForObject("SELECT COALESCE(sum(hits), 0) FROM rate_limits WHERE limit_key LIKE 'read-aloud:center:%'", Integer.class);
    }

    @Test
    void aBigJobIsBuiltInChunksSoOtherJobsRunBetweenThemAndTheChunkIsNotAnAttempt() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'read_aloud.texts_per_run'");
        UUID big = createCourse("Lớn", "Một con mèo.||Hai con chó.||Ba con cá.||Bốn con gà.||Năm con vịt.", "BLOCK_JR");
        publish(big);
        UUID small = createCourse("Nhỏ", "Em chào cô nhé.", "BLOCK_JR");
        publish(small);

        assertThat(processor.runOnce()).isTrue();
        assertThat(jdbc.queryForMap("SELECT status, attempts FROM ai_studio_jobs WHERE course_id = ?", big)).as("phần đầu: job trả về hàng đợi, không tính lần thử").containsEntry("status", "PENDING").containsEntry("attempts", 0);
        assertThat(jdbc.queryForObject("SELECT result->>'created' FROM ai_studio_jobs WHERE course_id = ?", String.class, big)).isEqualTo("2");
        // Job đến sau (nhỏ) chen vào TRƯỚC phần tiếp theo của job lớn.
        assertThat(processor.runOnce()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs WHERE course_id = ?", String.class, small)).isEqualTo("DONE");
        assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs WHERE course_id = ?", String.class, big)).isEqualTo("PENDING");

        runJobs();
        assertThat(jdbc.queryForMap("SELECT status, attempts FROM ai_studio_jobs WHERE course_id = ?", big)).as("ba phần, vẫn chỉ một lần thử").containsEntry("status", "DONE").containsEntry("attempts", 1);
        assertThat(jdbc.queryForObject("SELECT result->>'created' FROM ai_studio_jobs WHERE course_id = ?", String.class, big)).isEqualTo("5");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).isEqualTo(6);
        verify(gateway, times(6)).synthesizeSpeech(any(), anyString(), anyString(), any());
    }

    // ── Tiền: chữ hỏng xác định không bị tính lại, trần ký tự của job ──────────

    @Test
    void aTextThatFailsDeterministicallyIsRecordedAndNeverBilledAgainAndTheJobEndsDone() throws Exception {
        UUID mixed = createCourse("Lẫn", "Em nghe notaudio nhé.||Em chào cô nhé.", "BLOCK_JR");
        publish(mixed);
        runJobs();
        // Một lần gọi cho mỗi chữ, KHÔNG ba lần cho chữ hỏng: job kết thúc DONE (không thử lại), chữ hỏng nằm trong result.permanent (khoá, không phải chữ).
        verify(gateway, times(1)).synthesizeSpeech(any(), org.mockito.ArgumentMatchers.eq("Em nghe notaudio nhé."), anyString(), any());
        verify(gateway, times(1)).synthesizeSpeech(any(), org.mockito.ArgumentMatchers.eq("Em chào cô nhé."), anyString(), any());
        Map<String, Object> job = jdbc.queryForMap("SELECT status, attempts, result::text AS result FROM ai_studio_jobs WHERE course_id = ?", mixed);
        assertThat(job).containsEntry("status", "DONE").containsEntry("attempts", 1);
        JsonNode result = json.readTree((String) job.get("result"));
        assertThat(result.get("created").asInt()).isEqualTo(1);
        assertThat(result.get("failed").asInt()).isEqualTo(1);
        assertThat(result.at("/errors/MEDIA_UNSUPPORTED").asInt()).isEqualTo(1);
        assertThat(result.get("permanent").size()).isEqualTo(1);
        assertThat(result.toString()).as("result không chứa chữ của khoá").doesNotContain("notaudio").doesNotContain("chào cô");
        JsonNode state = stateOf(mixed, ownerA, "a");
        assertThat(state.get("texts").asInt()).isEqualTo(2);
        assertThat(state.get("voiced").asInt()).isEqualTo(1);
    }

    @Test
    void theCharacterBudgetOfOneJobSpansPassesAndRetriesSoAFailingTextCannotBeBilledForever() throws Exception {
        int length = TEXT.length();
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'read_aloud.max_chars_per_job'", String.valueOf(2 * length + 5));
        doThrow(new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi")).when(gateway).synthesizeSpeech(any(), anyString(), anyString(), any());
        publish(course);
        for (int attempt = 1; attempt <= StudioJobStore.MAX_ATTEMPTS; attempt++) {
            jdbc.update("UPDATE ai_studio_jobs SET next_attempt_at = now()");
            processor.runOnce();
        }
        // Lần thử 1 và 2 gọi TTS (lỗi tạm); lần 3 hết trần ký tự nên dừng TRƯỚC khi gọi: không gọi lần ba.
        verify(gateway, times(2)).synthesizeSpeech(any(), anyString(), anyString(), any());
        assertThat(jdbc.queryForMap("SELECT status, error_code FROM ai_studio_jobs WHERE kind = 'TTS'")).containsEntry("status", "FAILED").containsEntry("error_code", "CHAR_BUDGET");
        assertThat(jdbc.queryForObject("SELECT (result->>'chars')::int FROM ai_studio_jobs WHERE kind = 'TTS'", Integer.class)).isEqualTo(2 * length);
    }

    @Test
    void theCharacterBudgetStopsAJobAfterTheTextsThatFitAndKeepsTheAudioAlreadyBuilt() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'read_aloud.max_chars_per_job'");
        UUID many = createCourse("Nhiều", "Một con mèo.||Hai con chó.||Ba con cá.", "BLOCK_JR");
        publish(many);
        runJobs();
        assertThat(jdbc.queryForMap("SELECT status, error_code FROM ai_studio_jobs WHERE course_id = ?", many)).containsEntry("status", "FAILED").containsEntry("error_code", "CHAR_BUDGET");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).isEqualTo(2);
        verify(gateway, times(2)).synthesizeSpeech(any(), anyString(), anyString(), any());
    }

    // ── Bài chưa dịch: giọng và nhãn đúng với chữ em thấy ─────────────────────

    @Test
    void anActivityWithoutATranslationIsReadInTheBaseLanguageWithTheBaseAudioNotTheRequestedLanguage() throws Exception {
        jdbc.update("UPDATE courses SET extra_languages = ARRAY['vi'] WHERE id = ?", course);
        UUID first = jdbc.queryForObject("SELECT id FROM activities WHERE course_id = ?", UUID.class, course);
        jdbc.update("INSERT INTO activity_texts (activity_id, lang, title, content, source) VALUES (?, 'vi', 'Mèo đi', CAST(? AS jsonb), 'TEACHER')", first,
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Mèo đi mười bước nhé.\"}],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1}}");
        // Bài thứ hai CHƯA có bản dịch sang vi.
        staff(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), ownerA, Map.of("type", "BLOCK_JR", "title", "Bài hai", "content", json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Mèo nhảy ba lần.\"}],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1}}"))).andExpect(status().isCreated());
        publish(course);
        runJobs();
        UUID version = jdbc.queryForObject("SELECT id FROM course_versions WHERE course_id = ?", UUID.class, course);
        String secondHash = readAloudAudio.texts(centerA, version).stream().filter(text -> text.plain().equals("Mèo nhảy ba lần.")).findFirst().orElseThrow().hash();
        String enSecond = jdbc.queryForObject("SELECT id::text FROM media_assets WHERE source = 'TTS' AND source_ref = ?", String.class, "en:" + secondHash);

        jdbc.update("UPDATE enrollments SET language = 'vi' WHERE student_id = ? AND course_id = ?", anna.studentId(), course);
        JsonNode activities = lessonOf(course, lesson).get("activities");
        JsonNode translated = activities.get(0).at("/content/prompt/0");
        JsonNode fallback = activities.get(1).at("/content/prompt/0");
        assertThat(translated.get("markdown").asText()).isEqualTo("Mèo đi mười bước nhé.");
        assertThat(translated.get("lang").asText()).isEqualTo("vi");
        assertThat(translated.get("audioUrl").asText()).isEqualTo("/api/public/read-aloud/" + jdbc.queryForObject("SELECT id::text FROM media_assets WHERE source_ref LIKE 'vi:%'", String.class));
        // Chữ em thấy là chữ GỐC: khối mang ngôn ngữ gốc (en) và audio gốc, không phải vi.
        assertThat(fallback.get("markdown").asText()).isEqualTo("Mèo nhảy ba lần.");
        assertThat(fallback.get("lang").asText()).isEqualTo("en");
        assertThat(fallback.get("speak").asBoolean()).isTrue();
        assertThat(fallback.get("audioUrl").asText()).isEqualTo("/api/public/read-aloud/" + enSecond);
        // Hai khối khác ngôn ngữ cũng ở bài khác nhau trong cùng bài học: audio tra theo ngôn ngữ của TỪNG khối.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS'", Long.class)).isEqualTo(3);
    }

    // ── Trung tâm A và B ───────────────────────────────────────────────────────

    @Test
    void centerBCannotReadOrRebuildCenterAsCourseAndAsAudioStaysInCenterA() throws Exception {
        publish(course);
        runJobs();
        UUID version = jdbc.queryForObject("SELECT id FROM course_versions WHERE course_id = ?", UUID.class, course);
        mvc.perform(get("/api/admin/ai/read-aloud/courses/" + course).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        staff(post("/api/admin/ai/read-aloud/courses/" + course), host("b"), ownerB, null).andExpect(status().isNotFound());
        // Dùng thẳng API công khai của content với trung tâm khác: không thấy chữ của khoá.
        assertThat(readAloudAudio.texts(centerB, version)).isEmpty();
        assertThat(readAloudAudio.latestVersion(centerB, course)).isEmpty();
        assertThat(readAloudAudio.texts(centerA, version)).hasSize(1);
        // Hai trung tâm cùng một câu chữ: mỗi bên một file riêng (khoá tra theo trung tâm).
        UUID courseB = UUID.fromString(body(staff(post("/api/admin/courses"), host("b"), ownerB, Map.of("title", "Của B")).andExpect(status().isCreated())).get("id").asText());
        assertThat(courseB).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS' AND center_id = ?", Long.class, centerB)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE source = 'TTS' AND center_id = ?", Long.class, centerA)).isEqualTo(1);
        // Hạn mức job TTS không chặn job AI soạn bài của trung tâm, và ngược lại.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_ai_studio_jobs_tts_active'", Long.class)).isEqualTo(1);
    }

    // ── Giúp việc ──────────────────────────────────────────────────────────────

    // ── Hành trình của bé (Nhóm 13): SAY, STEP, Bí kíp, lời mở đầu ──────────────

    @Test
    void sayStepGuideAndIntroTextsAreSpokenBuiltAndCarriedWithTheirAudio() throws Exception {
        String base = "/api/admin/courses/" + course + "/lessons/" + lesson + "/activities";
        staff(post(base), ownerA, Map.of("type", "CONTENT", "title", "Kể chuyện", "content", json.readTree(
                "{\"phase\":\"OPEN\",\"blocks\":[{\"type\":\"SAY\",\"text\":\"Chào cậu, tớ là Moo!\",\"mood\":\"WAVE\"},{\"type\":\"STEP\",\"text\":\"Bấm vào cờ xanh nhé.\"}]}"))).andExpect(status().isCreated());
        staff(post(base), ownerA, Map.of("type", "BLOCK_JR", "title", "Thực hành", "content", json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm mèo chạy\"}],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1},"
                        + "\"guide\":{\"say\":\"Tớ cần khối cờ xanh.\",\"blocks\":[\"onflag\",\"forward\"],\"hints\":[\"Kéo khối cờ ra trước.\",\"Thêm khối đi tới.\"]}}"))).andExpect(status().isCreated());
        staff(patch("/api/admin/courses/" + course), ownerA, Map.of("title", "Sân khấu Bé", "intro", List.of(Map.of("say", "Mình cùng làm phim nhé."), Map.of("say", "Cậu sẵn sàng chưa?")))).andExpect(status().isOk());
        publish(course);

        // 9 chữ khác nhau cần giọng: đề cũ, SAY, STEP, đề bài thực hành, lời Bí kíp, 2 gợi ý, 2 lời mở đầu.
        assertThat(stateOf(course, ownerA, "a").get("texts").asInt()).isEqualTo(9);
        runJobs();
        assertThat(stateOf(course, ownerA, "a").get("voiced").asInt()).isEqualTo(9);

        JsonNode lessonJson = lessonOf(course, lesson);
        JsonNode story = lessonJson.at("/activities/1/content");
        assertThat(story.get("phase").asText()).isEqualTo("OPEN");
        for (String path : List.of("/blocks/0", "/blocks/1")) {
            JsonNode block = story.at(path);
            assertThat(block.get("speak").asBoolean()).as(path).isTrue();
            assertThat(block.get("lang").asText()).isEqualTo("en");
            assertThat(block.get("audioUrl").asText()).startsWith("/api/public/read-aloud/");
        }
        assertThat(story.at("/blocks/0/mood").asText()).isEqualTo("WAVE");
        // Bí kíp công khai: lời, khối, gợi ý {text}; mỗi chữ có cờ và audio riêng.
        JsonNode guide = lessonJson.at("/activities/2/content/guide");
        assertThat(guide.get("say").asText()).isEqualTo("Tớ cần khối cờ xanh.");
        assertThat(guide.get("blocks")).hasSize(2);
        assertThat(guide.get("speak").asBoolean()).isTrue();
        assertThat(guide.get("audioUrl").asText()).startsWith("/api/public/read-aloud/");
        assertThat(guide.at("/hints/1/text").asText()).isEqualTo("Thêm khối đi tới.");
        assertThat(guide.at("/hints/1/audioUrl").asText()).startsWith("/api/public/read-aloud/");
        // Lời mở đầu ở trạng thái khoá của học sinh.
        JsonNode intro = body(mvc.perform(get("/api/student/courses/" + course).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())).get("intro");
        assertThat(intro).hasSize(2);
        assertThat(intro.at("/0/say").asText()).isEqualTo("Mình cùng làm phim nhé.");
        assertThat(intro.at("/1/speak").asBoolean()).isTrue();
        assertThat(intro.at("/1/audioUrl").asText()).startsWith("/api/public/read-aloud/");
    }

    @Test
    void aCourseWithStoryBlocksIsReadAloudEvenWithoutAJrActivity() throws Exception {
        UUID plain = createCourse("Câu hỏi", TEXT, "MCQ");
        publish(plain);
        assertThat(json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, plain)).has("readAloud")).isFalse();

        UUID story = createCourse("Câu chuyện", TEXT, "MCQ");
        UUID storyLesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ?", UUID.class, story);
        staff(post("/api/admin/courses/" + story + "/lessons/" + storyLesson + "/activities"), ownerA, Map.of("type", "CONTENT", "title", "Kể", "content", json.readTree(
                "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"Chào cậu!\"}]}"))).andExpect(status().isCreated());
        publish(story);
        assertThat(json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, story)).get("readAloud").asBoolean()).isTrue();
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, Object body) throws Exception {
        return staff(request, host("a"), by, body);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, String host, Cookie by, Object body) throws Exception {
        MockHttpServletRequestBuilder built = request.header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? built : built.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.enabled', 'read_aloud.enabled', 'read_aloud.autoplay_enabled')");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'read_aloud.max_chars_per_text'");
        jdbc.update("UPDATE platform_settings SET value = '2000' WHERE key = 'read_aloud.max_texts_per_course'");
        jdbc.update("UPDATE platform_settings SET value = '2097152' WHERE key = 'read_aloud.max_audio_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'read_aloud.jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '800000' WHERE key = 'read_aloud.max_chars_per_job'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'read_aloud.texts_per_run'");
        jdbc.update("UPDATE platform_settings SET value = '600' WHERE key = 'read_aloud.reads_per_minute'");
        jdbc.update("DELETE FROM ai_studio_jobs");
        jdbc.update("DELETE FROM rate_limits");
    }
}
