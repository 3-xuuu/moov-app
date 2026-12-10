package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.workshop.ProjectShares;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Link chạy thử dự án cho phụ huynh (Nhóm 11, K7b): chỉ tạo cho dự án ĐÃ LƯU, mở không cần đăng nhập nhưng chỉ ở host của trung tâm chủ dự án, hết hạn và thu hồi thì 404 như sai token,
 * mọi phản hồi noindex và không có dữ liệu cá nhân của em, trần số link còn sống thu hồi link cũ nhất.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProjectShareIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]}";
    private static final String APP = "{\"prompt\":[" + TEXT + "],\"design\":" + DESIGN + ",\"blocks\":[],\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[],\"minBlocks\":0},"
            + "\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"x\"}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    @Autowired ProjectShares shares;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID app;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Xưởng App")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Làm app", "kind", "STANDARD")).andExpect(status().isCreated());
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
        Map<String, Object> request = new HashMap<>();
        request.put("type", "APP_BUILDER");
        request.put("title", "App của em");
        request.put("content", json.readTree(APP));
        request.put("points", null);
        staff(post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        app = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lesson);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        enroll(anna, centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'workshop.shares_per_student'");
    }

    @Test
    void aLinkExistsOnlyForASavedProjectAndOpensOnlyAtTheCentersHost() throws Exception {
        assertThat(shares.create(anna.studentId(), centerA, course, app)).isEmpty();
        saveProject();
        ProjectShares.Share share = shares.create(anna.studentId(), centerA, course, app).orElseThrow();
        assertThat(share.kind()).isEqualTo("APP");
        assertThat(share.token()).hasSize(43);
        // DB chỉ giữ băm, không giữ token.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_shares WHERE token_hash = ?", Long.class, share.token())).isZero();

        mvc.perform(get("/api/public/project-shares/" + share.token()).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(jsonPath("$.kind").value("APP")).andExpect(jsonPath("$.title").value("App của em")).andExpect(jsonPath("$.studentId").doesNotExist()).andExpect(jsonPath("$.nickname").doesNotExist());
        mvc.perform(get("/api/public/project-shares/" + share.token() + "/run").header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(jsonPath("$.design.components[0].id").value("Button1"))
                .andExpect(jsonPath("$.visibility").value("SHARE"));
        // File dành cho Sân khấu: APP không có file.
        mvc.perform(get("/api/public/project-shares/" + share.token() + "/file").header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        // Sai host, sai token, sai dạng, link đã hết hạn: cùng một 404.
        mvc.perform(get("/api/public/project-shares/" + share.token()).header("X-Forwarded-Host", host("b"))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHARE_NOT_FOUND"));
        mvc.perform(get("/api/public/project-shares/" + "A".repeat(43)).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/project-shares/short").header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        jdbc.update("UPDATE project_shares SET expires_at = now() - interval '1 second', created_at = now() - interval '31 days'");
        mvc.perform(get("/api/public/project-shares/" + share.token() + "/run").header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
    }

    @Test
    void anEditedProjectWithContactTextStopsOpeningAndTheLiveLimitRevokesTheOldestLink() throws Exception {
        saveProject();
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'workshop.shares_per_student'");
        ProjectShares.Share first = shares.create(anna.studentId(), centerA, course, app).orElseThrow();
        ProjectShares.Share second = shares.create(anna.studentId(), centerA, course, app).orElseThrow();
        ProjectShares.Share third = shares.create(anna.studentId(), centerA, course, app).orElseThrow();
        mvc.perform(get("/api/public/project-shares/" + first.token()).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/project-shares/" + second.token()).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());
        mvc.perform(get("/api/public/project-shares/" + third.token()).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());

        // Em sửa chữ thành số điện thoại sau khi link đã gửi: không phát ra ngoài nữa.
        jdbc.update("UPDATE app_projects SET design = jsonb_set(design, '{components,0,props,Text}', '\"gọi 0912345678\"') WHERE student_id = ?", anna.studentId());
        mvc.perform(get("/api/public/project-shares/" + third.token() + "/run").header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        assertThat(shares.create(anna.studentId(), centerA, course, app)).isEmpty();
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private void saveProject() throws Exception {
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"design\":" + DESIGN + ",\"blocks\":[]}")).andExpect(status().isOk());
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses" + (path.isEmpty() ? "" : "/" + course + path);
    }

    private Cookie owner(StaffFixtures fixtures, UUID center, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(center, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private void enroll(StudentFixtures.Browser student, UUID center) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
