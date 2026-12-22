package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.storage.FileStorage;
import com.moovpark.moovapp.testsupport.JrFixtures;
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
 * Sân khấu Bé (J1): dự án mẫu .json trong thư viện media, lưu có kiểm version (409, file thua bị xoá), kiểm file, trần kích thước, chấm rubric từ facts do SERVER đọc, đường nộp chung
 * từ chối BLOCK_JR, giáo viên xem chỉ đọc, A/B giữa hai trung tâm, và janitor dọn file thừa.
 */
@SpringBootTest
@AutoConfigureMockMvc
class JrIT {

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
    @Autowired
    com.moovpark.moovapp.learning.ProjectAttempts attempts;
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
    UUID jr;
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

        starterBytes = JrFixtures.project(List.of("Mèo"), Map.of("onflag", 1));
        starter = UUID.fromString(body(uploadStarter("a", ownerA, starterBytes).andExpect(status().isCreated())).get("id").asText());
        course = UUID.fromString(body(staff("a", ownerA, post("/api/admin/courses"), Map.of("title", "Sân khấu")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff("a", ownerA, post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "Cho mèo đi", "kind", "STANDARD")).andExpect(status().isCreated()));
        lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "BLOCK_JR");
        request.put("title", "Mèo đi bộ");
        request.put("content", json.readTree(content(starter.toString())));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        jr = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        for (StudentFixtures.Browser student : new StudentFixtures.Browser[]{anna, bea}) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, course);
        }
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE platform_settings SET value = '10485760' WHERE key = 'jr.max_project_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '12' WHERE key = 'jr.saves_per_minute'");
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'jr.submits_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'jr.starter_uploads_per_hour'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    private static String content(String starterId) {
        return "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo đi 10 bước khi bấm cờ xanh.\"}]" + (starterId == null ? "" : ",\"starterMediaId\":\"" + starterId + "\"")
                + ",\"rubric\":{\"minSprites\":2,\"minPages\":1,\"requiredOpcodes\":[\"onflag\",\"forward\"],\"minBlocks\":4},\"explanation\":\"EXPL-JR-secret\"}";
    }

    // ── Dự án tốt nghiệp ──────────────────────────────────────────────────────

    @Test
    void theTeacherOpensTheProjectAsItWasSubmittedAndOnlyInTheirOwnCenter() throws Exception {
        staff("a", ownerA, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(base("/lessons/" + lesson + "/capstone")), Map.of("capstone", true)).andExpect(status().isOk());
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());

        // Thiếu yêu cầu của đề (một nhân vật, thiếu khối): lưu được nhưng chưa nộp được.
        save(anna, "a", 0, JrFixtures.project(List.of("Mèo"), Map.of("onflag", 1))).andExpect(status().isOk());
        capstone(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_REQUIREMENTS"));

        byte[] first = JrFixtures.project(List.of("Mèo", "Chó"), Map.of("onflag", 1, "forward", 3));
        save(anna, "a", 1, first).andExpect(status().isOk());
        UUID id = UUID.fromString(body(capstone(anna, "a").andExpect(status().isOk())).get("id").asText());

        // Em sửa tiếp sau khi nộp: giáo viên vẫn mở đúng bản đã nộp, kể cả sau khi janitor dọn file bị thay.
        byte[] later = JrFixtures.project(List.of("Mèo", "Chó", "Gấu"), Map.of("onflag", 1, "forward", 5));
        save(anna, "a", 2, later).andExpect(status().isOk());
        jdbc.update("UPDATE stage_file_trash SET delete_after = now() - interval '1 minute'");
        janitor.runOnce();
        submittedFile(id, "a", ownerA).andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(first));
        mvc.perform(get("/api/admin/reports/capstones/" + id + "/project").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.activityType").value("BLOCK_JR")).andExpect(jsonPath("$.snapshot").value(true)).andExpect(jsonPath("$.projectVersion").value(2));
        submittedFile(id, "b", ownerB).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/reports/capstones/" + id + "/project").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());

        // Nộp lại lúc đang chờ chấm: bản chụp đổi theo, bản chụp cũ được dọn.
        String old = jdbc.queryForObject("SELECT storage_key FROM capstone_snapshots WHERE submission_id = ?", String.class, id);
        capstone(anna, "a").andExpect(status().isOk());
        submittedFile(id, "a", ownerA).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(later));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ?", Long.class, old)).isEqualTo(1);

        // Bài nộp từ trước khi giữ bản chụp: mở bản đang lưu và nói rõ.
        jdbc.update("DELETE FROM capstone_snapshots WHERE submission_id = ?", id);
        submittedFile(id, "a", ownerA).andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(later));
        mvc.perform(get("/api/admin/reports/capstones/" + id + "/project").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.snapshot").value(false));
    }

    private ResultActions capstone(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Mèo và chó chơi đuổi bắt trong vườn.\"}"));
    }

    private ResultActions submittedFile(UUID id, String suffix, Cookie by) throws Exception {
        return mvc.perform(get("/api/admin/reports/capstones/" + id + "/project-file").header("X-Forwarded-Host", host(suffix)).cookie(by));
    }

    // ── Dự án mẫu và loại bài ─────────────────────────────────────────────────

    @Test
    void theStarterProjectLivesInTheMediaLibraryAsAProjectAndIsCheckedBeforeStoring() throws Exception {
        JsonNode view = body(uploadStarter("a", ownerA, starterBytes).andExpect(status().isCreated()));
        assertThat(view.get("kind").asText()).isEqualTo("JR_PROJECT");
        assertThat(jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id = ?::uuid", String.class, view.get("id").asText())).matches("centers/" + centerA + "/media/.*\\.json");
        // File hỏng, hay có khối ngoài danh sách: không có dòng nào, không tốn quota.
        long before = jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class);
        uploadStarter("a", ownerA, "không phải json".getBytes()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("JR_PROJECT_INVALID"));
        uploadStarter("a", ownerA, JrFixtures.project(List.of("Mèo"), Map.of("eval", 1))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("JR_PROJECT_INVALID"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class)).isEqualTo(before);
        // Danh sách mặc định (ảnh và audio) không có dự án; hỏi đúng loại thì có.
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/media").param("kind", "JR_PROJECT").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        // Đường tải ảnh và audio không nhận file dự án (không nhận diện được); đường dự án Sân khấu Khối cũng không nhận (không phải zip).
        mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "x.png", "image/png", starterBytes)).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(multipart(HttpMethod.POST, "/api/admin/media/projects").file(new MockMultipartFile("file", "mau.sb3", "application/octet-stream", starterBytes)).header("X-Forwarded-Host", host("a"))
                .header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_PROJECT_INVALID"));
    }

    @Test
    void theStarterFileComesBackToTeachersOfItsOwnCenterOnly() throws Exception {
        // Studio mở lại dự án mẫu để sửa (J3): đúng từng byte, header như file dự án của em.
        mvc.perform(get("/api/admin/media/" + starter + "/file").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(starterBytes)).andExpect(header().string("Content-Type", "application/octet-stream")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "private, no-store")).andExpect(header().string("Content-Disposition", "attachment; filename=\"project.json\""));
        // Trung tâm khác, id lạ: cùng 404. Ảnh không phát qua đường này (chỉ dự án).
        mvc.perform(get("/api/admin/media/" + starter + "/file").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
        mvc.perform(get("/api/admin/media/" + UUID.randomUUID() + "/file").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isNotFound());
        UUID image = UUID.randomUUID();
        jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by) SELECT ?, center_id, 'IMAGE', 'image/png', size_bytes, 'x.png', ?, created_by FROM media_assets WHERE id = ?",
                image, "centers/" + centerA + "/media/" + image + ".png", starter);
        mvc.perform(get("/api/admin/media/" + image + "/file").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isNotFound());
        // Học sinh không vào được khu quản trị.
        mvc.perform(get("/api/admin/media/" + starter + "/file").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().is4xxClientError());
    }

    @Test
    void theStarterMustBeAProjectOfTheSameCenterAndTheTypeIsNotAllowedInExams() throws Exception {
        UUID otherCenter = UUID.fromString(body(uploadStarter("b", ownerB, starterBytes).andExpect(status().isCreated())).get("id").asText());
        for (String id : List.of(otherCenter.toString(), UUID.randomUUID().toString())) {
            Map<String, Object> request = new HashMap<>();
            request.put("type", "BLOCK_JR");
            request.put("title", "Sai mẫu");
            request.put("content", json.readTree(content(id)));
            staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        }
        // Rubric trùng.
        Map<String, Object> dup = new HashMap<>();
        dup.put("type", "BLOCK_JR");
        dup.put("title", "Trùng");
        dup.put("content", json.readTree(content(null).replace("[\"onflag\",\"forward\"]", "[\"onflag\",\"onflag\"]")));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), dup).andExpect(status().isBadRequest());
        // Khối bắt buộc ngoài danh sách của Sân khấu Bé (opcode của Scratch, không phải của ScratchJr).
        Map<String, Object> foreign = new HashMap<>();
        foreign.put("type", "BLOCK_JR");
        foreign.put("title", "Sai khối");
        foreign.put("content", json.readTree(content(null).replace("[\"onflag\",\"forward\"]", "[\"motion\"]")));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), foreign).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        // Dự án mẫu của Sân khấu Khối (kind PROJECT) không dùng được ở bài Sân khấu Bé.
        UUID stageStarter = UUID.randomUUID();
        jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by) SELECT ?, center_id, 'PROJECT', content_type, size_bytes, 'x.sb3', ?, created_by FROM media_assets WHERE id = ?",
                stageStarter, "centers/" + centerA + "/media/" + stageStarter + ".sb3", starter);
        Map<String, Object> wrongKind = new HashMap<>();
        wrongKind.put("type", "BLOCK_JR");
        wrongKind.put("title", "Sai loại mẫu");
        wrongKind.put("content", json.readTree(content(stageStarter.toString())));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), wrongKind).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        // Đề thi không có loại này.
        UUID module = UUID.fromString(jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", String.class, course));
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "Thi", "kind", "EXAM")).andExpect(status().isCreated()));
        UUID exam = UUID.fromString(tree.at("/modules/0/lessons/1/id").asText());
        Map<String, Object> inExam = new HashMap<>();
        inExam.put("type", "BLOCK_JR");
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
                .andExpect(jsonPath("$.activities[0].type").value("BLOCK_JR")).andExpect(jsonPath("$.activities[0].content.hasStarter").value(true))
                .andExpect(jsonPath("$.activities[0].content.rubric.requiredOpcodes[0]").value("onflag")).andExpect(jsonPath("$.activities[0].content.rubric.minBlocks").value(4)).andExpect(jsonPath("$.activities[0].content.rubric.minSprites").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(delivered).doesNotContain("EXPL-JR").doesNotContain("explanation").doesNotContain(starter.toString());
    }

    // ── Lưu, tải, version ─────────────────────────────────────────────────────

    @Test
    void theProjectStartsFromTheStarterAndSavingChecksTheVersion() throws Exception {
        meta(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.hasStarter").value(true));
        // Chưa lưu: tải về là dự án mẫu (version 0).
        byte[] first = mvc.perform(get(jrUrl("/project.json")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(header().string("X-Project-Version", "0")).andExpect(header().string("X-Project-Saved", "false")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Type", "application/octet-stream")).andReturn().getResponse().getContentAsByteArray();
        assertThat(first).isEqualTo(starterBytes);

        byte[] v1 = JrFixtures.project(List.of("Mèo"), Map.of("onflag", 1, "forward", 2));
        save(anna, "a", 0, v1).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        byte[] v2 = JrFixtures.project(List.of("Mèo", "Chó"), Map.of("onflag", 1, "forward", 2));
        save(anna, "a", 1, v2).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        // Hai tab cùng sửa từ version 2: tab thứ hai (còn giữ version 2 cũ) bị 409, và lưu lần đầu hai lần cũng 409.
        save(anna, "a", 2, v1).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        save(anna, "a", 2, v2).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_VERSION_CONFLICT"));
        save(anna, "a", 0, v2).andExpect(status().isConflict());
        meta(anna, "a").andExpect(jsonPath("$.version").value(3)).andExpect(jsonPath("$.saved").value(true));
        byte[] loaded = mvc.perform(get(jrUrl("/project.json")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(header().string("X-Project-Version", "3"))
                .andExpect(header().string("X-Project-Saved", "true")).andReturn().getResponse().getContentAsByteArray();
        assertThat(loaded).isEqualTo(v1);

        // Bên thua đã xoá file của mình. H2: v1 cũ được giữ vào lịch sử (bản lịch sử đầu tiên); v2 bị thay chưa tới 10 phút sau nên chỉ v2 nằm trong danh sách dọn, file hiện hành thì không.
        String current = jdbc.queryForObject("SELECT storage_key FROM jr_projects WHERE student_id = ?", String.class, anna.studentId());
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
        save(anna, "a", 0, JrFixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        String current = jdbc.queryForObject("SELECT storage_key FROM jr_projects", String.class);
        jdbc.update("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (?, now() - interval '1 minute')", current);
        assertThat(janitor.runOnce()).isZero();
        assertThat(storage.openPrivate(current)).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isZero();
    }

    @Test
    void deletingAProjectRowByAnyMeansLeavesItsFileToTheJanitor() throws Exception {
        save(anna, "a", 0, JrFixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        String current = jdbc.queryForObject("SELECT storage_key FROM jr_projects WHERE student_id = ?", String.class, anna.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ?", Long.class, current)).isZero();
        // Dòng dự án bị xoá bằng đường nào cũng được (CASCADE khi xoá học sinh hay trung tâm, xoá tay): trigger đưa file vào danh sách dọn NGAY, nếu không file .json của em ở lại bucket mãi.
        jdbc.update("DELETE FROM jr_projects WHERE student_id = ?", anna.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jr_projects", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ?", Long.class, current)).isEqualTo(1);
        assertThat(janitor.runOnce()).isEqualTo(1);
        assertThat(storage.openPrivate(current)).isEmpty();
    }

    @Test
    void theFileIsCheckedAndTheSizeIsCapped() throws Exception {
        save(anna, "a", 0, "không phải json".getBytes()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("JR_PROJECT_INVALID"));
        save(anna, "a", 0, new byte[0]).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("JR_PROJECT_EMPTY"));
        save(anna, "a", 0, JrFixtures.project(List.of("Mèo"), Map.of("eval", 1))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("JR_PROJECT_INVALID"));
        byte[] ok = JrFixtures.project(List.of("Mèo"), Map.of());
        jdbc.update("UPDATE platform_settings SET value = '" + (ok.length - 1) + "' WHERE key = 'jr.max_project_bytes'");
        save(anna, "a", 0, ok).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("JR_PROJECT_TOO_LARGE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jr_projects", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isZero();
        // Header version thiếu hay sai.
        mvc.perform(put(jrUrl("/project")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_OCTET_STREAM).content(ok))
                .andExpect(status().isBadRequest());
        mvc.perform(put(jrUrl("/project")).header("X-Project-Version", "-1").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(ok)).andExpect(status().isBadRequest());
    }

    @Test
    void savingIsRateLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'jr.saves_per_minute'");
        byte[] ok = JrFixtures.project(List.of("Mèo"), Map.of());
        save(anna, "a", 0, ok).andExpect(status().isOk());
        save(anna, "a", 1, ok).andExpect(status().isOk());
        save(anna, "a", 2, ok).andExpect(status().isTooManyRequests());
    }

    // ── Chấm ──────────────────────────────────────────────────────────────────

    @Test
    void submittingScoresTheRubricFromTheStoredFileAndTheSharedEndpointRefusesTheType() throws Exception {
        submit(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_NOT_SAVED"));
        meta(anna, "a").andExpect(jsonPath("$.checks.length()").value(0));
        // Một nhân vật, một khối cờ: đạt số trang và khối "onflag", trượt số nhân vật, khối "forward" và số khối (2 trong 5 điều kiện).
        // Gợi ý tất định (H1): lưu xong là thấy từng tiêu chí, không cần nộp; không có lời giải thích (chỉ có sau khi nộp).
        String saved = save(anna, "a", 0, JrFixtures.project(List.of("Mèo"), Map.of("onflag", 1))).andExpect(status().isOk())
                .andExpect(jsonPath("$.checks.length()").value(5)).andExpect(jsonPath("$.checks[0].kind").value("SPRITES")).andExpect(jsonPath("$.checks[0].ok").value(false))
                .andExpect(jsonPath("$.checks[2].name").value("onflag")).andExpect(jsonPath("$.checks[2].ok").value(true)).andExpect(jsonPath("$.checks[3].name").value("forward"))
                .andExpect(jsonPath("$.checks[3].ok").value(false)).andReturn().getResponse().getContentAsString();
        assertThat(saved).doesNotContain("EXPL-JR-secret");
        meta(anna, "a").andExpect(jsonPath("$.checks.length()").value(5)).andExpect(jsonPath("$.checks[1].kind").value("PAGES")).andExpect(jsonPath("$.checks[1].ok").value(true));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE student_id = ?", Long.class, anna.studentId())).as("xem tiêu chí không phải lần nộp").isZero();
        submit(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(0.4)).andExpect(jsonPath("$.feedback.checks.length()").value(5))
                .andExpect(jsonPath("$.feedback.checks[0].kind").value("SPRITES")).andExpect(jsonPath("$.feedback.checks[0].ok").value(false))
                .andExpect(jsonPath("$.feedback.checks[1].kind").value("PAGES")).andExpect(jsonPath("$.feedback.checks[1].ok").value(true))
                .andExpect(jsonPath("$.feedback.checks[2].name").value("onflag")).andExpect(jsonPath("$.feedback.checks[2].ok").value(true))
                .andExpect(jsonPath("$.feedback.checks[4].kind").value("MIN_BLOCKS"))
                .andExpect(jsonPath("$.feedback.blocks").value(1)).andExpect(jsonPath("$.feedback.explanation").value("EXPL-JR-secret"))
                .andExpect(jsonPath("$.counted").value(true));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE student_id = ? AND center_id = ? AND badge = 'CODE_JR'", Long.class, anna.studentId(), centerA)).as("chưa đủ tiêu chí thì chưa có huy hiệu").isZero();
        save(anna, "a", 1, JrFixtures.project(List.of("Mèo", "Chó"), Map.of("onflag", 1, "forward", 3))).andExpect(status().isOk());
        submit(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(1.0)).andExpect(jsonPath("$.correct").value(true)).andExpect(jsonPath("$.counted").value(false));
        // Đủ tiêu chí ở lần nộp lại (không phải lần đầu): vẫn nhận huy hiệu cấp lập trình của chặng (CODE_JR).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE student_id = ? AND center_id = ? AND badge = 'CODE_JR'", Long.class, anna.studentId(), centerA)).isEqualTo(1);
        // Đường nộp chung từ chối loại này, kể cả khi client tự khai "facts" đủ điều kiện.
        String facts = "{\"pages\":1,\"sprites\":[\"Mèo\",\"Chó\"],\"opcodes\":{\"forward\":9,\"onflag\":1},\"blocks\":10}";
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + jr + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + facts + "}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        // Câu trả lời rỗng hay thiếu trường cũng là 400, không phải 500 (chấm đọc facts trước khi kiểm đường nộp).
        for (String broken : List.of("{}", "{\"sprites\":null,\"opcodes\":null}", "{\"sprites\":[null],\"opcodes\":{\"forward\":null}}")) {
            mvc.perform(post("/api/student/courses/" + course + "/activities/" + jr + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + broken + "}")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE student_id = ?", Long.class, bea.studentId())).isZero();
    }

    @Test
    void submitIsRateLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'jr.submits_per_hour'");
        save(anna, "a", 0, JrFixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        submit(anna, "a").andExpect(status().isOk());
        submit(anna, "a").andExpect(status().isTooManyRequests());
    }

    @Test
    void theStarterUploadIsRateLimitedPerCenter() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'jr.starter_uploads_per_hour'");
        // setUp đã tải một dự án mẫu (tính vào hạn mức): lần kế tiếp bị chặn.
        uploadStarter("a", ownerA, starterBytes).andExpect(status().isTooManyRequests());
    }

    @Test
    void eachTrustedEndpointOnlyGradesItsOwnTypeAndOtherTypesGetNoJrEndpoint() throws Exception {
        // Thêm một bài Sân khấu Khối và một bài nội dung cùng khoá.
        Map<String, Object> stage = new HashMap<>();
        stage.put("type", "BLOCK_STAGE");
        stage.put("title", "Khối");
        stage.put("content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"x\"}],\"rubric\":{\"requiredSprites\":[],\"requiredOpcodes\":[],\"requiredEvents\":[],\"minBlocks\":0}}"));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), stage).andExpect(status().isCreated());
        Map<String, Object> page = new HashMap<>();
        page.put("type", "CONTENT");
        page.put("title", "Đọc");
        page.put("content", json.readTree("{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"xin chào\"}]}"));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), page).andExpect(status().isCreated());
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        UUID stageActivity = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? AND type = 'BLOCK_STAGE'", UUID.class, lesson);
        UUID other = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? AND type = 'CONTENT'", UUID.class, lesson);
        // Endpoint Sân khấu Bé không có ngữ cảnh cho bài loại khác: 404.
        for (UUID id : List.of(stageActivity, other)) {
            mvc.perform(post("/api/student/courses/" + course + "/activities/" + id + "/jr/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                    .andExpect(status().isNotFound());
            mvc.perform(get("/api/student/courses/" + course + "/activities/" + id + "/jr/project").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isNotFound());
        }
        // Và endpoint Sân khấu Khối không có ngữ cảnh cho bài Sân khấu Bé.
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + jr + "/stage/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isNotFound());
        // Lớp chặn thứ hai, ở learning: ProjectAttempts chỉ chấm đúng loại endpoint khai, bài loại khác là 400 trước mọi ghi DB.
        JsonNode facts = json.readTree("{\"pages\":1,\"sprites\":[\"Mèo\"],\"opcodes\":{},\"blocks\":0}");
        for (Object[] mismatch : new Object[][]{{stageActivity, "BLOCK_JR"}, {jr, "BLOCK_STAGE"}, {other, "BLOCK_JR"}, {jr, "CONTENT"}}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> attempts.submit(anna.studentId(), centerA, course, (UUID) mismatch[0], (String) mismatch[1], facts, null))
                    .isInstanceOfSatisfying(com.moovpark.moovapp.shared.error.ApiException.class, e -> assertThat(e.code()).isEqualTo("ANSWER_INVALID"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE student_id = ?", Long.class, anna.studentId())).isZero();
        assertThat(attempts.submit(anna.studentId(), centerA, course, jr, "BLOCK_JR", facts, null).pointsPossible()).isPositive();
        // Đường nộp chung vẫn từ chối bài Sân khấu Khối (không bị đổi bởi J1).
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + stageActivity + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"sprites\":[],\"opcodes\":{},\"blocks\":0}}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
    }

    // ── Dữ liệu tách theo học sinh và trung tâm ───────────────────────────────

    @Test
    void projectsAreSeparatedByStudentAndCenterAndNeedAnEnrolment() throws Exception {
        byte[] mine = JrFixtures.project(List.of("Mèo"), Map.of("forward", 1));
        save(anna, "a", 0, mine).andExpect(status().isOk());
        // Bea thấy dự án mẫu, không thấy của Anna; Dan không có khoá: 404.
        byte[] beas = mvc.perform(get(jrUrl("/project.json")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(header().string("X-Project-Saved", "false")).andReturn()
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
        mvc.perform(get(jrUrl("/project")).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void teachersSeeProjectsReadOnlyAndOnlyOfTheirOwnCenter() throws Exception {
        byte[] mine = JrFixtures.project(List.of("Mèo", "Chó"), Map.of("forward", 3));
        save(anna, "a", 0, mine).andExpect(status().isOk());
        mvc.perform(get("/api/admin/jr-projects/" + jr).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].studentId").value(anna.studentId().toString())).andExpect(jsonPath("$[0].blocks").value(3)).andExpect(jsonPath("$[0].sprites").value(2)).andExpect(jsonPath("$[0].pages").value(1))
                .andExpect(jsonPath("$[0].version").value(1));
        byte[] downloaded = mvc.perform(get("/api/admin/jr-projects/" + jr + "/students/" + anna.studentId() + "/project.json").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(header().string("Content-Disposition", "attachment; filename=\"project.json\"")).andReturn().getResponse().getContentAsByteArray();
        assertThat(downloaded).isEqualTo(mine);
        mvc.perform(get("/api/admin/jr-projects/" + jr + "/students/" + bea.studentId() + "/project.json").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isNotFound());
        // Trung tâm B không đọc được gì của trung tâm A.
        mvc.perform(get("/api/admin/jr-projects/" + jr).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/admin/jr-projects/" + jr + "/students/" + anna.studentId() + "/project.json").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/jr-projects/" + jr).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        // Dự án mẫu của trung tâm A không dùng được ở trung tâm B (id media của A không có ở B).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE center_id = ? AND kind = 'JR_PROJECT'", Long.class, centerB)).isZero();
    }

    @Test
    void concurrentFirstSavesLetExactlyOneWin() throws Exception {
        byte[] ok = JrFixtures.project(List.of("Mèo"), Map.of());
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
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jr_projects", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT version FROM jr_projects", Integer.class)).isEqualTo(1);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private String jrUrl(String path) {
        return "/api/student/courses/" + course + "/activities/" + jr + "/jr" + path;
    }

    private ResultActions meta(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(get(jrUrl("/project")).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions save(StudentFixtures.Browser by, String suffix, int version, byte[] file) throws Exception {
        return mvc.perform(put(jrUrl("/project")).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).header("X-Project-Version", version).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(file));
    }

    private ResultActions submit(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(post(jrUrl("/submit")).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions uploadStarter(String suffix, Cookie owner, byte[] file) throws Exception {
        return mvc.perform(multipart(HttpMethod.POST, "/api/admin/media/jr-projects").file(new MockMultipartFile("file", "mau.json", "application/octet-stream", file))
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner));
    }

    private ResultActions staff(String suffix, Cookie owner, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
