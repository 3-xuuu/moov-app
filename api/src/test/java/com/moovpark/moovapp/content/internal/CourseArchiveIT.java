package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.CourseCatalog;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Lưu trữ, khôi phục và xoá hẳn khoá học của trung tâm (V85). Lưu trữ: khoá biến khỏi danh sách và không phát mã mới, không sửa được,
 * nhưng mã đã phát vẫn kích hoạt được; khôi phục hoàn tác. Xoá hẳn chỉ cho khoá chưa từng xuất bản, chưa có lô mã. Chỉ chủ trung tâm,
 * và trung tâm khác không đụng được.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CourseArchiveIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String MCQ = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Which is a cat?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Dog\",\"correct\":false}],\"multiple\":false}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    CourseCatalog catalog;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID owner;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID teacher = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, teacher, "TEACHER", "ACTIVE");
        teacherA = fixtures.login("teacher-a@example.com");
        UUID otherOwner = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, otherOwner, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void anArchivedCourseLeavesTheListCannotBeEditedOrGetNewCodesButComesBackOnRestore() throws Exception {
        UUID course = course("Khoá cần cất");
        publish(course);

        // Giáo viên không lưu trữ được; trung tâm khác thấy như không có.
        call(post(url(course) + "/archive"), teacherA, "a", null).andExpect(status().isForbidden());
        call(post(url(course) + "/archive"), ownerB, "b", null).andExpect(status().isNotFound());
        assertThat(archivedAt(course)).isNull();

        call(post(url(course) + "/archive"), ownerA, "a", null).andExpect(status().isNoContent());
        call(post(url(course) + "/archive"), ownerA, "a", null).andExpect(status().isNoContent());
        assertThat(archivedAt(course)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.course_archive' AND target_id = ?", Integer.class, course.toString()))
                .as("lưu trữ lặp lại chỉ ghi nhật ký một lần").isEqualTo(1);

        // Danh sách mặc định không còn khoá; mục "đã lưu trữ" có nó; trung tâm khác không thấy.
        call(get("/api/admin/courses"), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        call(get("/api/admin/courses?archived=true"), ownerA, "a", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(course.toString())).andExpect(jsonPath("$.items[0].archivedAt").isNotEmpty());
        call(get("/api/admin/courses?archived=true"), ownerB, "b", null).andExpect(jsonPath("$.total").value(0));

        // Mở được để xem (và khôi phục) nhưng không sửa, không xuất bản.
        call(get(url(course)), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.archivedAt").isNotEmpty());
        call(post(url(course) + "/modules"), ownerA, "a", Map.of("title", "Chương mới")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ARCHIVED"));
        call(post(url(course) + "/publish"), ownerA, "a", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ARCHIVED"));

        // Không phát mã mới, nhưng mã đã phát vẫn kích hoạt được và báo cáo cũ vẫn nhìn thấy khoá.
        assertThat(catalog.findUsable(centerA, course)).isEmpty();
        assertThat(catalog.findKnown(centerA, course)).isPresent();
        assertThat(catalog.isLive(course)).isTrue();

        call(post(url(course) + "/restore"), teacherA, "a", null).andExpect(status().isForbidden());
        call(post(url(course) + "/restore"), ownerA, "a", null).andExpect(status().isNoContent());
        call(post(url(course) + "/restore"), ownerA, "a", null).andExpect(status().isNoContent());
        assertThat(archivedAt(course)).isNull();
        call(get("/api/admin/courses"), ownerA, "a", null).andExpect(jsonPath("$.total").value(1));
        call(get("/api/admin/courses?archived=true"), ownerA, "a", null).andExpect(jsonPath("$.total").value(0));
        assertThat(catalog.findUsable(centerA, course)).isPresent();
        call(post(url(course) + "/modules"), ownerA, "a", Map.of("title", "Chương mới")).andExpect(status().isCreated());
    }

    @Test
    void anUnpublishedCourseWithNoCodesCanBeDeletedForGoodWithItsWholeTree() throws Exception {
        UUID course = course("Khoá nháp bỏ đi");
        UUID module = UUID.fromString(body(call(post(url(course) + "/modules"), ownerA, "a", Map.of("title", "Chương 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(call(post(url(course) + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Bài 1", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        call(post(url(course) + "/lessons/" + lesson + "/activities"), ownerA, "a", Map.of("type", "MCQ", "title", "Quiz", "content", json.readTree(MCQ))).andExpect(status().isCreated());
        call(post(url(course) + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        jdbc.update("INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, kind, status, finished_at) VALUES (?, ?, ?, 'TRANSLATE', 'DONE', now())", centerA, owner, course);

        call(delete(url(course)), teacherA, "a", null).andExpect(status().isForbidden());
        call(delete(url(course)), ownerB, "b", null).andExpect(status().isNotFound());
        assertThat(count("courses", "id", course)).isEqualTo(1);

        call(delete(url(course)), ownerA, "a", null).andExpect(status().isNoContent());
        for (String table : new String[]{"activities", "lessons", "course_modules", "course_texts", "ai_studio_jobs"}) {
            assertThat(count(table, "course_id", course)).as(table).isZero();
        }
        assertThat(count("courses", "id", course)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.course_delete' AND target_id = ?", Integer.class, course.toString())).isEqualTo(1);
        call(get(url(course)), ownerA, "a", null).andExpect(status().isNotFound());
        call(delete(url(course)), ownerA, "a", null).andExpect(status().isNotFound());
    }

    @Test
    void aCourseThatWasPublishedHasCodesOrAnAiJobRunningCannotBeDeleted() throws Exception {
        UUID published = course("Đã xuất bản");
        publish(published);
        call(delete(url(published)), ownerA, "a", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_PUBLISHED"));
        // Lưu trữ thì được.
        call(post(url(published) + "/archive"), ownerA, "a", null).andExpect(status().isNoContent());
        call(delete(url(published)), ownerA, "a", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_PUBLISHED"));
        assertThat(count("courses", "id", published)).isEqualTo(1);

        UUID withCodes = course("Đã có lô mã");
        jdbc.update("""
                INSERT INTO code_batches (id, center_id, course_id, request_id, quantity, duration_months, validity_from, course_source, credit_per_code, created_by, number)
                VALUES (gen_random_uuid(), ?, ?, gen_random_uuid(), 1, 12, 'ACTIVATION', 'OWN', 1, ?, 1)""", centerA, withCodes, owner);
        call(delete(url(withCodes)), ownerA, "a", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_HAS_CODES"));

        UUID busy = course("AI đang dịch");
        jdbc.update("INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, kind, status) VALUES (?, ?, ?, 'TRANSLATE', 'RUNNING')", centerA, owner, busy);
        call(delete(url(busy)), ownerA, "a", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_JOB_RUNNING"));
        assertThat(count("courses", "id", busy)).isEqualTo(1);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private UUID course(String title) throws Exception {
        return UUID.fromString(body(call(post("/api/admin/courses"), ownerA, "a", Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
    }

    /** Xuất bản được khi mọi bài học có bài tập. */
    private void publish(UUID course) throws Exception {
        UUID module = UUID.fromString(body(call(post(url(course) + "/modules"), ownerA, "a", Map.of("title", "Chương 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(call(post(url(course) + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Bài 1", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        call(post(url(course) + "/lessons/" + lesson + "/activities"), ownerA, "a", Map.of("type", "MCQ", "title", "Quiz", "content", json.readTree(MCQ))).andExpect(status().isCreated());
        call(post(url(course) + "/publish"), ownerA, "a", Map.of()).andExpect(status().is2xxSuccessful());
    }

    private Object archivedAt(UUID course) {
        return jdbc.queryForObject("SELECT archived_at FROM courses WHERE id = ?", Object.class, course);
    }

    private int count(String table, String column, UUID value) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, value);
    }

    private static String url(UUID course) {
        return "/api/admin/courses/" + course;
    }

    private ResultActions call(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
