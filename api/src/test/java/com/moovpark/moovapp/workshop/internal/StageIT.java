package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.storage.FileStorage;
import com.moovpark.moovapp.testsupport.Sb3Fixtures;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sân khấu Khối (S1): dự án mẫu .sb3 trong thư viện media, lưu có kiểm version (409, file thua bị xoá), kiểm file, trần kích thước, chấm rubric từ facts do SERVER đọc, đường nộp chung
 * từ chối BLOCK_STAGE, giáo viên xem chỉ đọc, A/B giữa hai trung tâm, và janitor dọn file thừa.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StageIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    FileStorage storage;
    @Autowired
    StageFileJanitor janitor;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    StudentFixtures.Browser dan;
    UUID course;
    UUID lesson;
    UUID stage;
    UUID starter;
    byte[] starterBytes;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM stage_file_trash");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID a = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, a, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID b = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);
        dan = students.login("student3@example.com", null);

        starterBytes = Sb3Fixtures.project(List.of("Mèo"), Map.of("event_whenflagclicked", 1));
        starter = UUID.fromString(body(uploadStarter("a", ownerA, starterBytes).andExpect(status().isCreated())).get("id").asText());
        course = UUID.fromString(body(staff("a", ownerA, post("/api/admin/courses"), Map.of("title", "Sân khấu")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff("a", ownerA, post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "Cho mèo đi", "kind", "STANDARD")).andExpect(status().isCreated()));
        lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "BLOCK_STAGE");
        request.put("title", "Mèo đi bộ");
        request.put("content", json.readTree(content(starter.toString())));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        stage = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        for (StudentFixtures.Browser student : new StudentFixtures.Browser[]{anna, bea}) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, course);
        }
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE platform_settings SET value = '10485760' WHERE key = 'stage.max_project_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '12' WHERE key = 'stage.saves_per_minute'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    private static String content(String starterId) {
        return "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo đi 10 bước khi bấm cờ xanh.\"}]" + (starterId == null ? "" : ",\"starterMediaId\":\"" + starterId + "\"")
                + ",\"rubric\":{\"requiredSprites\":[\"mèo\"],\"requiredOpcodes\":[\"motion_movesteps\"],\"requiredEvents\":[\"event_whenflagclicked\"],\"minBlocks\":3},\"explanation\":\"EXPL-STAGE-secret\"}";
    }

    // ── Dự án mẫu và loại bài ─────────────────────────────────────────────────

    @Test
    void theStarterProjectLivesInTheMediaLibraryAsAProjectAndIsCheckedBeforeStoring() throws Exception {
        JsonNode view = body(uploadStarter("a", ownerA, starterBytes).andExpect(status().isCreated()));
        assertThat(view.get("kind").asText()).isEqualTo("PROJECT");
        assertThat(jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id = ?::uuid", String.class, view.get("id").asText())).matches("centers/" + centerA + "/media/.*\\.sb3");
        // File hỏng, hay zip bomb: không có dòng nào, không tốn quota.
        long before = jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class);
        uploadStarter("a", ownerA, "không phải zip".getBytes()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_PROJECT_INVALID"));
        uploadStarter("a", ownerA, Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Mèo"), Map.of(), "[\"videoSensing\"]", "{}"), Map.of(Sb3Fixtures.SVG, new byte[]{1}))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class)).isEqualTo(before);
        // Danh sách mặc định (ảnh và audio) không có dự án; hỏi đúng loại thì có.
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/media").param("kind", "PROJECT").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        // Đường tải ảnh và audio không nhận .sb3 (không nhận diện được).
        mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "x.png", "image/png", starterBytes)).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void theStarterMustBeAProjectOfTheSameCenterAndTheTypeIsNotAllowedInExams() throws Exception {
        UUID otherCenter = UUID.fromString(body(uploadStarter("b", ownerB, starterBytes).andExpect(status().isCreated())).get("id").asText());
        for (String id : List.of(otherCenter.toString(), UUID.randomUUID().toString())) {
            Map<String, Object> request = new HashMap<>();
            request.put("type", "BLOCK_STAGE");
            request.put("title", "Sai mẫu");
            request.put("content", json.readTree(content(id)));
            staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        }
        // Rubric trùng.
        Map<String, Object> dup = new HashMap<>();
        dup.put("type", "BLOCK_STAGE");
        dup.put("title", "Trùng");
        dup.put("content", json.readTree(content(null).replace("[\"mèo\"]", "[\"mèo\",\"MÈO\"]")));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), dup).andExpect(status().isBadRequest());
        // Đề thi không có loại này.
        UUID module = UUID.fromString(jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", String.class, course));
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "Thi", "kind", "EXAM")).andExpect(status().isCreated()));
        UUID exam = UUID.fromString(tree.at("/modules/0/lessons/1/id").asText());
        Map<String, Object> inExam = new HashMap<>();
        inExam.put("type", "BLOCK_STAGE");
        inExam.put("title", "Thi");
        inExam.put("content", json.readTree(content(null)));
        staff("a", ownerA, post(base("/lessons/" + exam + "/activities")), inExam).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        // Dự án mẫu đang được bài dùng: không xoá khỏi thư viện được.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/admin/media/" + starter).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isConflict());
    }

    @Test
    void deliveryHasTheRubricButNeitherTheExplanationNorTheStarterId() throws Exception {
        String delivered = mvc.perform(get("/api/student/courses/" + course + "/lessons/" + lesson).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].type").value("BLOCK_STAGE")).andExpect(jsonPath("$.activities[0].content.hasStarter").value(true))
                .andExpect(jsonPath("$.activities[0].content.rubric.requiredOpcodes[0]").value("motion_movesteps")).andExpect(jsonPath("$.activities[0].content.rubric.minBlocks").value(3))
                .andExpect(jsonPath("$.activities[0].content.rubric.minSprites").value(0))
                .andReturn().getResponse().getContentAsString();
        assertThat(delivered).doesNotContain("EXPL-STAGE").doesNotContain("explanation").doesNotContain(starter.toString());
    }

    @Test
    void aMinSpritesRubricIsStoredDeliveredAndScoredByCountingSprites() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", "BLOCK_STAGE");
        request.put("title", "Hai nhân vật");
        request.put("content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm hai nhân vật.\"}],\"rubric\":{\"requiredSprites\":[],\"requiredOpcodes\":[],\"requiredEvents\":[],\"minBlocks\":0,\"minSprites\":2}}"));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        UUID two = jdbc.queryForObject("SELECT id FROM activities WHERE title = 'Hai nhân vật'", UUID.class);
        assertThat(jdbc.queryForObject("SELECT content->'rubric'->>'minSprites' FROM activities WHERE id = ?", String.class, two)).isEqualTo("2");
        // Quá trần của api (10) bị từ chối ngay lúc lưu.
        ((Map<String, Object>) request).put("content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"x\"}],\"rubric\":{\"requiredSprites\":[],\"requiredOpcodes\":[],\"requiredEvents\":[],\"minBlocks\":0,\"minSprites\":11}}"));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isBadRequest());
    }

    // ── Lưu, tải, version ─────────────────────────────────────────────────────

    @Test
    void theProjectStartsFromTheStarterAndSavingChecksTheVersion() throws Exception {
        meta(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.hasStarter").value(true));
        // Chưa lưu: tải về là dự án mẫu (version 0).
        byte[] first = mvc.perform(get(stageUrl("/project.sb3")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(header().string("X-Project-Version", "0")).andExpect(header().string("X-Project-Saved", "false")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Type", "application/octet-stream")).andReturn().getResponse().getContentAsByteArray();
        assertThat(first).isEqualTo(starterBytes);

        byte[] v1 = Sb3Fixtures.project(List.of("Mèo"), Map.of("event_whenflagclicked", 1, "motion_movesteps", 2));
        save(anna, "a", 0, v1).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        byte[] v2 = Sb3Fixtures.project(List.of("Mèo", "Chó"), Map.of("event_whenflagclicked", 1, "motion_movesteps", 2));
        save(anna, "a", 1, v2).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        // Hai tab cùng sửa từ version 2: tab thứ hai (còn giữ version 2 cũ) bị 409, và lưu lần đầu hai lần cũng 409.
        save(anna, "a", 2, v1).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        save(anna, "a", 2, v2).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_VERSION_CONFLICT"));
        save(anna, "a", 0, v2).andExpect(status().isConflict());
        meta(anna, "a").andExpect(jsonPath("$.version").value(3)).andExpect(jsonPath("$.saved").value(true));
        byte[] loaded = mvc.perform(get(stageUrl("/project.sb3")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(header().string("X-Project-Version", "3"))
                .andExpect(header().string("X-Project-Saved", "true")).andReturn().getResponse().getContentAsByteArray();
        assertThat(loaded).isEqualTo(v1);

        // Bên thua đã xoá file của mình. H2: v1 cũ được giữ vào lịch sử (bản lịch sử đầu tiên); v2 bị thay chưa tới 10 phút sau nên chỉ v2 nằm trong danh sách dọn, file hiện hành thì không.
        String current = jdbc.queryForObject("SELECT storage_key FROM stage_projects WHERE student_id = ?", String.class, anna.studentId());
        List<String> trash = jdbc.queryForList("SELECT storage_key FROM stage_file_trash", String.class);
        assertThat(trash).hasSize(1).doesNotContain(current);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_history WHERE student_id = ?", Long.class, anna.studentId())).isEqualTo(1);
        assertThat(storage.openPrivate(current)).isPresent();
        // Chưa tới hạn thì janitor không xoá gì; tới hạn thì xoá file bị bỏ, để file hiện hành và file trong lịch sử.
        assertThat(janitor.runOnce()).isZero();
        jdbc.update("UPDATE stage_file_trash SET delete_after = now() - interval '1 minute'");
        assertThat(janitor.runOnce()).isEqualTo(1);
        for (String key : trash) {
            assertThat(storage.openPrivate(key)).isEmpty();
        }
        assertThat(storage.openPrivate(current)).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isZero();
    }

    @Test
    void aMarkedKeyThatAProjectStillOwnsIsNeverDeleted() throws Exception {
        save(anna, "a", 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        String current = jdbc.queryForObject("SELECT storage_key FROM stage_projects", String.class);
        jdbc.update("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (?, now() - interval '1 minute')", current);
        assertThat(janitor.runOnce()).isZero();
        assertThat(storage.openPrivate(current)).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isZero();
    }

    @Test
    void deletingAProjectRowByAnyMeansLeavesItsFileToTheJanitor() throws Exception {
        save(anna, "a", 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        String current = jdbc.queryForObject("SELECT storage_key FROM stage_projects WHERE student_id = ?", String.class, anna.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ?", Long.class, current)).isZero();
        // Dòng dự án bị xoá bằng đường nào cũng được (CASCADE khi xoá học sinh hay trung tâm, xoá tay): trigger đưa file vào danh sách dọn NGAY, nếu không file .sb3 của em ở lại bucket mãi.
        jdbc.update("DELETE FROM stage_projects WHERE student_id = ?", anna.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_projects", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ?", Long.class, current)).isEqualTo(1);
        assertThat(janitor.runOnce()).isEqualTo(1);
        assertThat(storage.openPrivate(current)).isEmpty();
    }

    @Test
    void theFileIsCheckedAndTheSizeIsCapped() throws Exception {
        save(anna, "a", 0, "không phải zip".getBytes()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_PROJECT_INVALID"));
        save(anna, "a", 0, new byte[0]).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_PROJECT_EMPTY"));
        save(anna, "a", 0, Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Mèo"), Map.of(), "[]", "{\"x\":\"https://evil.example/a.js\"}"), Map.of(Sb3Fixtures.SVG, new byte[]{1})))
                .andExpect(status().isBadRequest());
        byte[] ok = Sb3Fixtures.project(List.of("Mèo"), Map.of());
        jdbc.update("UPDATE platform_settings SET value = '" + (ok.length - 1) + "' WHERE key = 'stage.max_project_bytes'");
        save(anna, "a", 0, ok).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("STAGE_PROJECT_TOO_LARGE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_projects", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isZero();
        // Header version thiếu hay sai.
        mvc.perform(put(stageUrl("/project")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_OCTET_STREAM).content(ok))
                .andExpect(status().isBadRequest());
        mvc.perform(put(stageUrl("/project")).header("X-Project-Version", "-1").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(ok)).andExpect(status().isBadRequest());
    }

    @Test
    void savingIsRateLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'stage.saves_per_minute'");
        byte[] ok = Sb3Fixtures.project(List.of("Mèo"), Map.of());
        save(anna, "a", 0, ok).andExpect(status().isOk());
        save(anna, "a", 1, ok).andExpect(status().isOk());
        save(anna, "a", 2, ok).andExpect(status().isTooManyRequests());
    }

    // ── Chấm ──────────────────────────────────────────────────────────────────

    @Test
    void submittingScoresTheRubricFromTheStoredFileAndTheSharedEndpointRefusesTheType() throws Exception {
        submit(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_NOT_SAVED"));
        // Thiếu khối đi và số khối: 2 trong 4 điều kiện (sprite, sự kiện).
        save(anna, "a", 0, Sb3Fixtures.project(List.of("Mèo"), Map.of("event_whenflagclicked", 1))).andExpect(status().isOk());
        submit(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(0.5)).andExpect(jsonPath("$.feedback.checks.length()").value(4))
                .andExpect(jsonPath("$.feedback.blocks").value(1)).andExpect(jsonPath("$.feedback.explanation").value("EXPL-STAGE-secret"))
                .andExpect(jsonPath("$.counted").value(true));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE student_id = ? AND center_id = ? AND badge = 'CODE_STAGE'", Long.class, anna.studentId(), centerA)).as("chưa đủ tiêu chí thì chưa có huy hiệu").isZero();
        save(anna, "a", 1, Sb3Fixtures.project(List.of("Mèo"), Map.of("event_whenflagclicked", 1, "motion_movesteps", 2))).andExpect(status().isOk());
        submit(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(1.0)).andExpect(jsonPath("$.correct").value(true)).andExpect(jsonPath("$.counted").value(false));
        // Đủ tiêu chí ở lần nộp lại (không phải lần đầu): vẫn nhận huy hiệu cấp lập trình của chặng (L2).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE student_id = ? AND center_id = ? AND badge = 'CODE_STAGE'", Long.class, anna.studentId(), centerA)).isEqualTo(1);
        // Đường nộp chung từ chối loại này, kể cả khi client tự khai "facts" đủ điều kiện.
        String facts = "{\"sprites\":[\"Mèo\"],\"opcodes\":{\"motion_movesteps\":9,\"event_whenflagclicked\":1},\"blocks\":10}";
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + stage + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + facts + "}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        // Câu trả lời rỗng hay thiếu trường cũng là 400, không phải 500 (chấm đọc facts trước khi kiểm đường nộp).
        for (String broken : List.of("{}", "{\"sprites\":null,\"opcodes\":null}", "{\"sprites\":[null],\"opcodes\":{\"motion_movesteps\":null}}")) {
            mvc.perform(post("/api/student/courses/" + course + "/activities/" + stage + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + broken + "}")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE student_id = ?", Long.class, bea.studentId())).isZero();
    }

    @Test
    void theSubmitEndpointOnlyGradesStageActivities() throws Exception {
        // ProjectAttempts từ chối bài không phải BLOCK_STAGE: dùng id một bài khác trong cùng khoá.
        Map<String, Object> page = new HashMap<>();
        page.put("type", "CONTENT");
        page.put("title", "Đọc");
        page.put("content", json.readTree("{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"xin chào\"}]}"));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), page).andExpect(status().isCreated());
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        UUID other = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? AND type = 'CONTENT'", UUID.class, lesson);
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + other + "/stage/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isNotFound());
    }

    // ── Dữ liệu tách theo học sinh và trung tâm ───────────────────────────────

    @Test
    void projectsAreSeparatedByStudentAndCenterAndNeedAnEnrolment() throws Exception {
        byte[] mine = Sb3Fixtures.project(List.of("Mèo"), Map.of("motion_movesteps", 1));
        save(anna, "a", 0, mine).andExpect(status().isOk());
        // Bea thấy dự án mẫu, không thấy của Anna; Dan không có khoá: 404.
        byte[] beas = mvc.perform(get(stageUrl("/project.sb3")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(header().string("X-Project-Saved", "false")).andReturn()
                .getResponse().getContentAsByteArray();
        assertThat(beas).isEqualTo(starterBytes);
        meta(dan, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        save(dan, "a", 0, mine).andExpect(status().isNotFound());
        submit(dan, "a").andExpect(status().isNotFound());
        // Cùng học sinh đứng ở trung tâm khác: khoá không có ở đó.
        meta(anna, "b").andExpect(status().isNotFound());
        save(anna, "b", 0, mine).andExpect(status().isNotFound());
        // Hết hạn: 403, nhưng nộp lại cũng bị chặn.
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE student_id = ?", bea.studentId());
        meta(bea, "a").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        // Chưa đăng nhập.
        mvc.perform(get(stageUrl("/project")).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void teachersSeeProjectsReadOnlyAndOnlyOfTheirOwnCenter() throws Exception {
        byte[] mine = Sb3Fixtures.project(List.of("Mèo", "Chó"), Map.of("motion_movesteps", 3));
        save(anna, "a", 0, mine).andExpect(status().isOk());
        mvc.perform(get("/api/admin/stage-projects/" + stage).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].studentId").value(anna.studentId().toString())).andExpect(jsonPath("$[0].blocks").value(3)).andExpect(jsonPath("$[0].sprites").value(2))
                .andExpect(jsonPath("$[0].version").value(1));
        byte[] downloaded = mvc.perform(get("/api/admin/stage-projects/" + stage + "/students/" + anna.studentId() + "/project.sb3").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(header().string("Content-Disposition", "attachment; filename=\"project.sb3\"")).andReturn().getResponse().getContentAsByteArray();
        assertThat(downloaded).isEqualTo(mine);
        mvc.perform(get("/api/admin/stage-projects/" + stage + "/students/" + bea.studentId() + "/project.sb3").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isNotFound());
        // Trung tâm B không đọc được gì của trung tâm A.
        mvc.perform(get("/api/admin/stage-projects/" + stage).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/admin/stage-projects/" + stage + "/students/" + anna.studentId() + "/project.sb3").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/stage-projects/" + stage).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        // Dự án mẫu của trung tâm A không dùng được ở trung tâm B (id media của A không có ở B).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE center_id = ? AND kind = 'PROJECT'", Long.class, centerB)).isZero();
    }

    @Test
    void concurrentFirstSavesLetExactlyOneWin() throws Exception {
        byte[] ok = Sb3Fixtures.project(List.of("Mèo"), Map.of());
        AtomicInteger okCount = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        Thread[] threads = new Thread[4];
        for (int i = 0; i < threads.length; i++) {
            threads[i] = new Thread(() -> {
                try {
                    int code = save(anna, "a", 0, ok).andReturn().getResponse().getStatus();
                    (code == 200 ? okCount : conflicts).incrementAndGet();
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            threads[i].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        assertThat(okCount.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_projects", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT version FROM stage_projects", Integer.class)).isEqualTo(1);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private String stageUrl(String path) {
        return "/api/student/courses/" + course + "/activities/" + stage + "/stage" + path;
    }

    private ResultActions meta(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(get(stageUrl("/project")).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions save(StudentFixtures.Browser by, String suffix, int version, byte[] file) throws Exception {
        return mvc.perform(put(stageUrl("/project")).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).header("X-Project-Version", version).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(file));
    }

    private ResultActions submit(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(post(stageUrl("/submit")).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions uploadStarter(String suffix, Cookie owner, byte[] file) throws Exception {
        return mvc.perform(multipart(HttpMethod.POST, "/api/admin/media/projects").file(new MockMultipartFile("file", "mau.sb3", "application/octet-stream", file))
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner));
    }

    private ResultActions staff(String suffix, Cookie owner, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
