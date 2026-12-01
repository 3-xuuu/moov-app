package com.moovpark.moovapp.content.internal;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mẫu khoá học thay Kho Moov (C2): Moov admin soạn khung, xuất bản hay ẩn; trung tâm chỉ thấy mẫu đã xuất bản và dựng khoá nháp của CHÍNH mình từ mẫu; gợi ý ({@code lessons.plan}) chỉ ở
 * Studio, không vào snapshot xuất bản và không tới học sinh; khoá kho cũ vẫn chạy (xem {@code LibraryIT}).
 */
@SpringBootTest
@AutoConfigureMockMvc
class CourseTemplateIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PLATFORM = "app.moovpark.com";
    private static final String SECRET_TOPIC = "TOPIC-SECRET-do-not-leak";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    UUID moov;
    UUID centerA;
    UUID centerB;
    Cookie admin;
    Cookie teacherA;
    Cookie ownerA;
    Cookie ownerB;
    Cookie moovOwner;
    String world;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        admin = fixtures.newAdmin().cookie();
        teacherA = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        ownerA = member(fixtures, centerA, "owner-a@example.com", "OWNER");
        ownerB = member(fixtures, centerB, "owner-b@example.com", "OWNER");
        moovOwner = member(fixtures, moov, "moov-owner@example.com", "OWNER");
        world = jdbc.queryForObject("SELECT slug FROM worlds ORDER BY position LIMIT 1", String.class);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    private Map<String, Object> request(String title, Object outline) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("description", "Khung mẫu");
        body.put("world", world);
        body.put("teachingLanguage", "en");
        body.put("levels", List.of("Starters", "A1"));
        body.put("outline", outline);
        return body;
    }

    private JsonNode outline() throws Exception {
        return json.readTree("""
                {"modules":[
                  {"title":"Unit 1","lessons":[
                    {"title":"Animals","objective":"Biết tên con vật","plan":[{"type":"MCQ","topic":"%s"},{"type":"CODE_GRID","topic":"Robot nhặt xu"}]},
                    {"title":"Colours","objective":null,"plan":[]}]},
                  {"title":"Unit 2","lessons":[{"title":"Numbers","plan":[{"type":"FLASHCARD","topic":"Numbers 1 to 10"}]}]}]}""".formatted(SECRET_TOPIC));
    }

    private UUID createTemplate(String title) throws Exception {
        return UUID.fromString(body(send(post("/api/moov-admin/templates"), PLATFORM, admin, request(title, outline())).andExpect(status().isCreated())).at("/summary/id").asText());
    }

    // ── Moov admin ────────────────────────────────────────────────────────────

    @Test
    void moovAdminCreatesAnEmptySkeletonTemplateAndTheCountsComeFromTheOutline() throws Exception {
        send(post("/api/moov-admin/templates"), PLATFORM, admin, request("Cambridge Starters", outline())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.title").value("Cambridge Starters")).andExpect(jsonPath("$.summary.world").value(world)).andExpect(jsonPath("$.summary.teachingLanguage").value("en"))
                .andExpect(jsonPath("$.summary.levels[1]").value("A1")).andExpect(jsonPath("$.summary.modules").value(2)).andExpect(jsonPath("$.summary.lessons").value(3))
                .andExpect(jsonPath("$.summary.activities").value(3)).andExpect(jsonPath("$.summary.publishedAt").doesNotExist())
                .andExpect(jsonPath("$.outline.modules[0].lessons[0].plan[0].type").value("MCQ")).andExpect(jsonPath("$.outline.title").value("Cambridge Starters"));
        assertThat(jdbc.queryForMap("SELECT action, actor_type FROM audit_log WHERE action = 'content.template_create'")).containsEntry("actor_type", "STAFF");
        send(get("/api/moov-admin/templates"), PLATFORM, admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void invalidTemplatesAreRefusedAndNothingIsSaved() throws Exception {
        send(post("/api/moov-admin/templates"), PLATFORM, admin, request("   ", outline())).andExpect(status().isBadRequest());
        Map<String, Object> unknownWorld = request("Mẫu", outline());
        unknownWorld.put("world", "khong-co");
        send(post("/api/moov-admin/templates"), PLATFORM, admin, unknownWorld).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TEMPLATE_INVALID"));
        Map<String, Object> badLanguage = request("Mẫu", outline());
        badLanguage.put("teachingLanguage", "fr");
        send(post("/api/moov-admin/templates"), PLATFORM, admin, badLanguage).andExpect(status().isBadRequest());
        ObjectNode badType = (ObjectNode) outline();
        ((ObjectNode) badType.at("/modules/0/lessons/0/plan/0")).put("type", "NOPE");
        send(post("/api/moov-admin/templates"), PLATFORM, admin, request("Mẫu", badType)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        send(post("/api/moov-admin/templates"), PLATFORM, admin, request("Mẫu", json.readTree("{\"modules\":[]}"))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTLINE_INVALID"));
        ObjectNode noTopic = (ObjectNode) outline();
        ((ObjectNode) noTopic.at("/modules/0/lessons/0/plan/0")).put("topic", " ");
        send(post("/api/moov-admin/templates"), PLATFORM, admin, request("Mẫu", noTopic)).andExpect(status().isBadRequest());
        Map<String, Object> sevenLevels = request("Mẫu", outline());
        sevenLevels.put("levels", List.of("1", "2", "3", "4", "5", "6", "7"));
        send(post("/api/moov-admin/templates"), PLATFORM, admin, sevenLevels).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_templates", Long.class)).isZero();
    }

    @Test
    void aSkeletonWithoutAnyHintIsValidButCannotBePublishedWithoutALesson() throws Exception {
        // Khung trống: bài học không có gợi ý bài tập vẫn hợp lệ.
        UUID id = UUID.fromString(body(send(post("/api/moov-admin/templates"), PLATFORM, admin,
                request("Khung trống", json.readTree("{\"modules\":[{\"title\":\"U\",\"lessons\":[{\"title\":\"L\",\"plan\":[]}]}]}"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.activities").value(0))).at("/summary/id").asText());
        send(post("/api/moov-admin/templates/" + id + "/publish"), PLATFORM, admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.summary.publishedAt").isNotEmpty());
    }

    @Test
    void updatingReplacesTheSkeletonAndPublishingAndHidingAreIdempotent() throws Exception {
        UUID id = createTemplate("Mẫu 1");
        send(put("/api/moov-admin/templates/" + id), PLATFORM, admin, request("Mẫu 1 đổi tên", json.readTree("{\"modules\":[{\"title\":\"Chỉ một chương\",\"lessons\":[{\"title\":\"Bài\",\"plan\":[]}]}]}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary.title").value("Mẫu 1 đổi tên")).andExpect(jsonPath("$.summary.modules").value(1)).andExpect(jsonPath("$.summary.activities").value(0));
        send(post("/api/moov-admin/templates/" + id + "/publish"), PLATFORM, admin, null).andExpect(status().isOk());
        String firstPublish = jdbc.queryForObject("SELECT published_at::text FROM course_templates WHERE id = ?", String.class, id);
        send(post("/api/moov-admin/templates/" + id + "/publish"), PLATFORM, admin, null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT published_at::text FROM course_templates WHERE id = ?", String.class, id)).as("xuất bản lại không đổi mốc").isEqualTo(firstPublish);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.template_publish'", Long.class)).isEqualTo(1);
        send(post("/api/moov-admin/templates/" + id + "/unpublish"), PLATFORM, admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.summary.publishedAt").doesNotExist());
        send(post("/api/moov-admin/templates/" + id + "/unpublish"), PLATFORM, admin, null).andExpect(status().isOk());
        send(put("/api/moov-admin/templates/" + UUID.randomUUID()), PLATFORM, admin, request("x", outline())).andExpect(status().isNotFound());
        send(post("/api/moov-admin/templates/" + UUID.randomUUID() + "/publish"), PLATFORM, admin, null).andExpect(status().isNotFound());
        send(delete("/api/moov-admin/templates/" + id), PLATFORM, admin, null).andExpect(status().isNoContent());
        send(get("/api/moov-admin/templates/" + id), PLATFORM, admin, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TEMPLATE_NOT_FOUND"));
    }

    @Test
    void theSkeletonCanBeTakenFromACourseOfTheMoovCenterWithoutSavingAnything() throws Exception {
        UUID course = UUID.fromString(body(send(post("/api/admin/courses"), "moov.app.moovpark.com", moovOwner, Map.of("title", "Kho cũ")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(send(post("/api/admin/courses/" + course + "/modules"), "moov.app.moovpark.com", moovOwner, Map.of("title", "Unit 1")).andExpect(status().isCreated()))
                .at("/modules/0/id").asText());
        JsonNode tree = body(send(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), "moov.app.moovpark.com", moovOwner, Map.of("title", "Animals", "kind", "STANDARD"))
                .andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        send(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), "moov.app.moovpark.com", moovOwner,
                Map.of("type", "MCQ", "title", "Chọn con mèo", "content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Q\"}],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}]}")))
                .andExpect(status().isCreated());
        // Một chương rỗng không đưa vào khung.
        send(post("/api/admin/courses/" + course + "/modules"), "moov.app.moovpark.com", moovOwner, Map.of("title", "Chương trống")).andExpect(status().isCreated());

        send(get("/api/moov-admin/templates/source-courses"), PLATFORM, admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].title").value("Kho cũ"));
        send(get("/api/moov-admin/templates/from-course/" + course), PLATFORM, admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Kho cũ"))
                .andExpect(jsonPath("$.outline.modules.length()").value(1)).andExpect(jsonPath("$.outline.modules[0].lessons[0].title").value("Animals"))
                .andExpect(jsonPath("$.outline.modules[0].lessons[0].plan[0].type").value("MCQ")).andExpect(jsonPath("$.outline.modules[0].lessons[0].plan[0].topic").value("Chọn con mèo"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_templates", Long.class)).as("chưa lưu gì").isZero();
        // Khoá của trung tâm khác không lấy được khung (không phải khoá của trung tâm MOOV).
        UUID other = UUID.fromString(body(send(post("/api/admin/courses"), "center-a.app.moovpark.com", ownerA, Map.of("title", "Của A")).andExpect(status().isCreated())).get("id").asText());
        send(get("/api/moov-admin/templates/from-course/" + other), PLATFORM, admin, null).andExpect(status().isNotFound());
    }

    // ── Trung tâm ─────────────────────────────────────────────────────────────

    @Test
    void centersOnlySeePublishedTemplatesAndAnyTeacherCanListThem() throws Exception {
        UUID id = createTemplate("Mẫu ẩn rồi hiện");
        send(get("/api/admin/templates"), "center-a.app.moovpark.com", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        send(get("/api/admin/templates/" + id), "center-a.app.moovpark.com", teacherA, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TEMPLATE_NOT_FOUND"));
        send(post("/api/admin/templates/" + id + "/use"), "center-a.app.moovpark.com", teacherA, null).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Long.class, centerA)).isZero();

        send(post("/api/moov-admin/templates/" + id + "/publish"), PLATFORM, admin, null).andExpect(status().isOk());
        send(get("/api/admin/templates"), "center-a.app.moovpark.com", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].lessons").value(3)).andExpect(jsonPath("$[0].outline").doesNotExist());
        send(get("/api/admin/templates/" + id), "center-b.app.moovpark.com", ownerB, null).andExpect(status().isOk()).andExpect(jsonPath("$.outline.modules.length()").value(2));
        // Ẩn lại: biến mất khỏi trung tâm.
        send(post("/api/moov-admin/templates/" + id + "/unpublish"), PLATFORM, admin, null).andExpect(status().isOk());
        send(get("/api/admin/templates"), "center-a.app.moovpark.com", teacherA, null).andExpect(jsonPath("$.length()").value(0));
        // Người ngoài trung tâm không đọc được.
        send(get("/api/admin/templates"), "center-b.app.moovpark.com", teacherA, null).andExpect(status().isForbidden());
    }

    @Test
    void usingATemplateBuildsADraftCourseOfThatCenterOnlyWithTheHintsAndNothingIsLeakedToStudents() throws Exception {
        UUID id = createTemplate("Mẫu dùng");
        send(post("/api/moov-admin/templates/" + id + "/publish"), PLATFORM, admin, null).andExpect(status().isOk());

        UUID course = UUID.fromString(body(send(post("/api/admin/templates/" + id + "/use"), "center-a.app.moovpark.com", teacherA, null).andExpect(status().isCreated())).get("courseId").asText());
        assertThat(jdbc.queryForMap("SELECT center_id, title, teaching_language, world, cardinality(levels) AS levels, published_at FROM courses WHERE id = ?", course))
                .containsEntry("center_id", centerA).containsEntry("title", "Mẫu dùng").containsEntry("teaching_language", "en").containsEntry("world", world).containsEntry("levels", 2)
                .containsEntry("published_at", null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Long.class, centerB)).as("trung tâm khác không có khoá").isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities WHERE course_id = ?", Long.class, course)).as("khung trống, chưa có bài tập").isZero();

        send(get("/api/admin/courses/" + course), "center-a.app.moovpark.com", teacherA, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules.length()").value(2)).andExpect(jsonPath("$.modules[0].title").value("Unit 1")).andExpect(jsonPath("$.modules[0].lessons[0].title").value("Animals"))
                .andExpect(jsonPath("$.modules[0].lessons[0].plan.length()").value(2)).andExpect(jsonPath("$.modules[0].lessons[0].plan[0].topic").value(SECRET_TOPIC))
                .andExpect(jsonPath("$.modules[0].lessons[1].plan.length()").value(0)).andExpect(jsonPath("$.modules[1].lessons[0].plan[0].type").value("FLASHCARD"));
        // Trung tâm khác không mở được khoá vừa dựng.
        send(get("/api/admin/courses/" + course), "center-b.app.moovpark.com", ownerB, null).andExpect(status().isNotFound());
        assertThat(jdbc.queryForMap("SELECT actor_type, center_id FROM audit_log WHERE action = 'content.template_use'")).containsEntry("center_id", centerA);

        // Điền bài vào từng bài học rồi xuất bản: gợi ý KHÔNG vào snapshot.
        JsonNode tree = body(send(get("/api/admin/courses/" + course), "center-a.app.moovpark.com", teacherA, null));
        for (JsonNode module : tree.get("modules")) {
            for (JsonNode lesson : module.get("lessons")) {
                send(post("/api/admin/courses/" + course + "/lessons/" + lesson.get("id").asText() + "/activities"), "center-a.app.moovpark.com", teacherA,
                        Map.of("type", "MCQ", "title", "Bài", "content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Q\"}],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}]}")))
                        .andExpect(status().isCreated());
            }
        }
        send(post("/api/admin/courses/" + course + "/publish"), "center-a.app.moovpark.com", teacherA, null).andExpect(status().is2xxSuccessful());
        String snapshot = jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, course);
        assertThat(snapshot).doesNotContain(SECRET_TOPIC).doesNotContain("Robot nhặt xu").doesNotContain("\"plan\"");
    }

    @Test
    void aTemplateThatIsDeletedOrHiddenAfterUseDoesNotAffectTheCourseAlreadyBuilt() throws Exception {
        UUID id = createTemplate("Mẫu sẽ xoá");
        send(post("/api/moov-admin/templates/" + id + "/publish"), PLATFORM, admin, null).andExpect(status().isOk());
        UUID course = UUID.fromString(body(send(post("/api/admin/templates/" + id + "/use"), "center-a.app.moovpark.com", ownerA, null).andExpect(status().isCreated())).get("courseId").asText());
        send(delete("/api/moov-admin/templates/" + id), PLATFORM, admin, null).andExpect(status().isNoContent());
        send(get("/api/admin/courses/" + course), "center-a.app.moovpark.com", ownerA, null).andExpect(status().isOk()).andExpect(jsonPath("$.modules.length()").value(2));
    }

    @Test
    void theNewApiNeedsAMemberAndAMoovAdmin() throws Exception {
        UUID id = createTemplate("Mẫu quyền");
        // Chủ trung tâm không phải Moov admin.
        send(get("/api/moov-admin/templates"), PLATFORM, ownerA, null).andExpect(status().isForbidden());
        send(post("/api/moov-admin/templates"), PLATFORM, ownerA, request("x", outline())).andExpect(status().isForbidden());
        send(post("/api/moov-admin/templates/" + id + "/publish"), PLATFORM, ownerA, null).andExpect(status().isForbidden());
        // Chưa đăng nhập.
        mvc.perform(get("/api/admin/templates").header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
        // Host của nền tảng không có trung tâm.
        send(get("/api/admin/templates"), PLATFORM, ownerA, null).andExpect(status().isNotFound());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ResultActions send(MockHttpServletRequestBuilder request, String host, Cookie by, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request.header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(by);
        if (body != null) {
            builder = builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID staff = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, staff, role, "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
