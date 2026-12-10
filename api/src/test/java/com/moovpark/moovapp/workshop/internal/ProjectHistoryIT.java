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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Lịch sử bản lưu của dự án (Nhóm 10, H2, V94): bản cũ được giữ khi đủ cách bản lịch sử trước, giáo viên xem dòng thời gian và mở lại một bản bất kỳ (chỉ đọc, chỉ trung tâm của
 * mình), janitor giữ {@code workshop.history_keep} bản mới nhất và xoá file của các bản bị bỏ. Sân khấu Khối đi cùng code với Sân khấu Bé (cùng {@code ProjectHistoryStore.keep}).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProjectHistoryIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm %s\"}}]}";
    private static final String APP = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app có nút.\"}],\"design\":{\"components\":[]},\"blocks\":[],"
            + "\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[],\"minBlocks\":0},\"imageMediaIds\":[],\"audioMediaIds\":[]}";
    private static final String JR = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo đi.\"}],\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[],\"minBlocks\":0}}";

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
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures.Browser anna;
    UUID course;
    UUID jr;
    UUID app;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM stage_file_trash");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        UUID a = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, a, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID b = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Dự án")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Dự án đầu", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        jr = activity(lesson, "BLOCK_JR", JR);
        app = activity(lesson, "APP_BUILDER", APP);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);
    }

    @AfterEach
    void cleanUp() {
        setting("workshop.history_keep", "10");
        setting("workshop.history_interval_minutes", "10");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void oldVersionsAreKeptOnlyWhenSpacedAndTeachersOpenAnyOfThemReadOnly() throws Exception {
        byte[] v1 = JrFixtures.project(List.of("Mèo"), Map.of("onflag", 1));
        byte[] v2 = JrFixtures.project(List.of("Mèo"), Map.of("onflag", 1, "forward", 1));
        byte[] v3 = JrFixtures.project(List.of("Mèo", "Chó"), Map.of("onflag", 1, "forward", 2));
        byte[] v4 = JrFixtures.project(List.of("Mèo", "Chó"), Map.of("onflag", 1, "forward", 3));
        saveJr(0, v1).andExpect(status().isOk());
        // Chưa có bản lịch sử nào: bản 1 bị thay thì được giữ, file của nó không vào danh sách dọn.
        saveJr(1, v2).andExpect(status().isOk());
        // Bản 2 chỉ cách bản lịch sử trước vài mili giây (dưới 10 phút): bỏ như trước, file của nó vào danh sách dọn.
        saveJr(2, v3).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT version FROM project_history WHERE kind = 'JR' ORDER BY version", Integer.class)).containsExactly(1);
        String v2Key = jdbc.queryForObject("SELECT storage_key FROM stage_file_trash", String.class);
        assertThat(v2Key).contains("/jr/");
        // Một giờ sau: bản 3 đủ cách nên được giữ.
        jdbc.update("UPDATE project_history SET saved_at = saved_at - interval '1 hour'");
        saveJr(3, v4).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT version FROM project_history WHERE kind = 'JR' ORDER BY version", Integer.class)).containsExactly(1, 3);

        // Giáo viên: dòng thời gian mới nhất trước, bản đang lưu đứng đầu; số khối, nhân vật, trang của từng bản.
        String history = "/api/admin/jr-projects/" + jr + "/students/" + anna.studentId() + "/history";
        teacher("a", ownerA, history).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].version").value(4)).andExpect(jsonPath("$[0].current").value(true)).andExpect(jsonPath("$[0].blocks").value(4))
                .andExpect(jsonPath("$[1].version").value(3)).andExpect(jsonPath("$[1].current").value(false)).andExpect(jsonPath("$[1].sprites").value(2))
                .andExpect(jsonPath("$[2].version").value(1)).andExpect(jsonPath("$[2].blocks").value(1)).andExpect(jsonPath("$[2].pages").value(1));
        // Mở lại đúng file của từng bản, kể cả bản đang lưu; bản đã bỏ là 404.
        assertThat(teacher("a", ownerA, history + "/1/project.json").andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Type", "application/octet-stream")).andReturn().getResponse().getContentAsByteArray()).isEqualTo(v1);
        assertThat(teacher("a", ownerA, history + "/3/project.json").andReturn().getResponse().getContentAsByteArray()).isEqualTo(v3);
        assertThat(teacher("a", ownerA, history + "/4/project.json").andReturn().getResponse().getContentAsByteArray()).isEqualTo(v4);
        teacher("a", ownerA, history + "/2/project.json").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROJECT_NOT_FOUND"));

        // Trung tâm khác: cùng 404, không lộ gì; học sinh không vào được khu giáo viên; em chưa lưu là 404.
        teacher("b", ownerB, history).andExpect(status().isNotFound());
        teacher("b", ownerB, history + "/1/project.json").andExpect(status().isNotFound());
        assertThat(mvc.perform(get(history).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andReturn().getResponse().getStatus()).isIn(401, 403);
        teacher("a", ownerA, "/api/admin/jr-projects/" + jr + "/students/" + UUID.randomUUID() + "/history").andExpect(status().isNotFound());

        // Janitor không xoá file của bản lịch sử, chỉ xoá file đã bỏ (bản 2) khi tới hạn.
        jdbc.update("UPDATE stage_file_trash SET delete_after = now() - interval '1 minute'");
        assertThat(janitor.runOnce()).isEqualTo(1);
        assertThat(storage.openPrivate(v2Key)).isEmpty();
        for (String key : jdbc.queryForList("SELECT storage_key FROM project_history", String.class)) {
            assertThat(storage.openPrivate(key)).isPresent();
        }
    }

    @Test
    void theJanitorKeepsTheNewestVersionsAndDeletesTheFilesOfTheRest() throws Exception {
        setting("workshop.history_interval_minutes", "0");
        setting("workshop.history_keep", "3");
        for (int v = 0; v < 6; v++) {
            saveJr(v, JrFixtures.project(List.of("Mèo"), Map.of("forward", v + 1))).andExpect(status().isOk());
        }
        // Khoảng cách 0: mọi bản bị thay đều được giữ (bản 1 tới 5), không file nào vào danh sách dọn.
        assertThat(jdbc.queryForList("SELECT version FROM project_history ORDER BY version", Integer.class)).containsExactly(1, 2, 3, 4, 5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isZero();
        List<String> dropped = jdbc.queryForList("SELECT storage_key FROM project_history WHERE version <= 2", String.class);

        // Dọn bớt bản cũ: dòng đi ngay, nhưng file có hạn 10 phút (giáo viên đang tải một bản vừa bị dọn vẫn tải xong), nên lần chạy này chưa xoá file nào.
        assertThat(janitor.runOnce()).isZero();
        assertThat(jdbc.queryForList("SELECT version FROM project_history ORDER BY version", Integer.class)).containsExactly(3, 4, 5);
        assertThat(jdbc.queryForList("SELECT storage_key FROM stage_file_trash", String.class)).containsExactlyInAnyOrderElementsOf(dropped);
        for (String key : dropped) {
            assertThat(storage.openPrivate(key)).isPresent();
        }
        jdbc.update("UPDATE stage_file_trash SET delete_after = now() - interval '1 minute'");
        assertThat(janitor.runOnce()).isEqualTo(2);
        for (String key : dropped) {
            assertThat(storage.openPrivate(key)).isEmpty();
        }
        for (String key : jdbc.queryForList("SELECT storage_key FROM project_history", String.class)) {
            assertThat(storage.openPrivate(key)).isPresent();
        }
        assertThat(storage.openPrivate(jdbc.queryForObject("SELECT storage_key FROM jr_projects", String.class))).isPresent();

        // Xoá học sinh (CASCADE): file của các bản lịch sử cũng vào danh sách dọn.
        List<String> rest = jdbc.queryForList("SELECT storage_key FROM project_history", String.class);
        jdbc.update("DELETE FROM project_history WHERE student_id = ?", anna.studentId());
        assertThat(jdbc.queryForList("SELECT storage_key FROM stage_file_trash", String.class)).containsAll(rest);
    }

    @Test
    void appProjectsKeepTheirDesignAndBlocksAsHistory() throws Exception {
        setting("workshop.history_interval_minutes", "0");
        for (int v = 0; v < 3; v++) {
            saveApp(v, String.format(DESIGN, v + 1)).andExpect(status().isOk());
        }
        // Lưu lệch version vẫn là 409 và không thêm bản lịch sử.
        saveApp(1, String.format(DESIGN, 9)).andExpect(status().isConflict());
        assertThat(jdbc.queryForList("SELECT version FROM project_history WHERE kind = 'APP' ORDER BY version", Integer.class)).containsExactly(1, 2);

        String history = "/api/admin/app-projects/" + app + "/students/" + anna.studentId() + "/history";
        teacher("a", ownerA, history).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[0].version").value(3))
                .andExpect(jsonPath("$[0].current").value(true)).andExpect(jsonPath("$[2].version").value(1)).andExpect(jsonPath("$[2].sizeBytes").isNumber());
        teacher("a", ownerA, history + "/1").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.design.components[0].props.Text").value("Bấm 1")).andExpect(jsonPath("$.blocks").isArray());
        teacher("a", ownerA, history + "/3").andExpect(jsonPath("$.design.components[0].props.Text").value("Bấm 3"));
        teacher("a", ownerA, history + "/7").andExpect(status().isNotFound());
        teacher("b", ownerB, history).andExpect(status().isNotFound());
        teacher("b", ownerB, history + "/1").andExpect(status().isNotFound());
    }

    private ResultActions saveJr(int version, byte[] file) throws Exception {
        return mvc.perform(put("/api/student/courses/" + course + "/activities/" + jr + "/jr/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .header("X-Project-Version", version).cookie(anna.cookies()).contentType(MediaType.APPLICATION_OCTET_STREAM).content(file));
    }

    private ResultActions saveApp(int version, String design) throws Exception {
        return mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + ",\"design\":" + design + ",\"blocks\":[]}"));
    }

    private ResultActions teacher(String suffix, Cookie owner, String url) throws Exception {
        return mvc.perform(get(url).header("X-Forwarded-Host", host(suffix)).cookie(owner));
    }

    private UUID activity(UUID lesson, String type, String content) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", type);
        request.put("content", json.readTree(content));
        staff(post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? AND type = ?", UUID.class, lesson, type);
    }

    private void setting(String key, String value) {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
