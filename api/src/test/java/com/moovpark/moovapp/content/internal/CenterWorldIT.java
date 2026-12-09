package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.internal.world.WorldTemplates;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thế giới riêng của trung tâm, phía học sinh (Nhóm 9, W1, V87): chỉ bản XUẤT BẢN ra học sinh, đúng trung tâm (A/B), thế giới ẩn hay chưa xuất bản rơi về cảnh mẫu, snapshot khoá chỉ ghi id,
 * và DB chặn gắn thế giới của trung tâm khác cho khoá.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CenterWorldIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures.Browser anna;
    UUID course;
    UUID world;
    UUID roomAsset;
    UUID stickerAsset;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("anna@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Math", "subject", "MATH", "teachingLanguage", "en")).andExpect(status().isCreated())).get("id").asText());
        String base = "/api/admin/courses/" + course;
        UUID module = UUID.fromString(body(staff(post(base + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        body(staff(post(base + "/modules/" + module + "/lessons"), Map.of("title", "L1", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, module);
        staff(post(base + "/lessons/" + lesson + "/activities"), Map.of("type", "MCQ", "title", "Q", "content", json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"1+1?\"}],\"options\":[{\"id\":\"a\",\"text\":\"2\",\"correct\":true},{\"id\":\"b\",\"text\":\"3\",\"correct\":false}]}"))).andExpect(status().isCreated());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);

        roomAsset = asset(centerA, "ROOM", "r".repeat(64));
        stickerAsset = asset(centerA, "STICKER", "s".repeat(64));
        world = insertWorld(centerA, "Lâu đài của Mầm", true);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void studentGetsThePublishedSceneWithAssetsResolvedAndNeverTheDraft() throws Exception {
        // Nháp khác bản xuất bản: học sinh chỉ thấy bản xuất bản.
        jdbc.update("UPDATE center_worlds SET draft_scene = '{\"rooms\":[]}'::jsonb, draft_version = 7 WHERE id = ?", world);
        mvc.perform(studentGet("/api/student/worlds/" + world)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(world.toString())).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.name").value("Lâu đài của Mầm"))
                .andExpect(jsonPath("$.baseWorld").value("castle"))
                .andExpect(jsonPath("$.scene.rooms.length()").value(2))
                .andExpect(jsonPath("$.scene.rooms[0].art.src").value("https://files.test/room-r.jpg"))
                .andExpect(jsonPath("$.scene.rooms[0].art.srcSm").value("https://files.test/room-r-sm.jpg"))
                .andExpect(jsonPath("$.scene.rooms[0].objects[0].src").value("https://files.test/sticker-s.png"))
                .andExpect(jsonPath("$.scene.rooms[1].art.src").value("/site/rooms/castle/courtyard.webp"))
                .andExpect(jsonPath("$.scene.rooms[1].objects[3].collectible").value("castle-key"))
                // Bản xem không mang khoá nội bộ (asset, moov) ra ngoài.
                .andExpect(jsonPath("$.scene.rooms[0].objects[0].art").doesNotExist());
    }

    @Test
    void unpublishedArchivedForeignAndUnknownWorldsAreTheSame404() throws Exception {
        UUID unpublished = insertWorld(centerA, "Chưa xuất bản", false);
        UUID archived = insertWorld(centerA, "Đã lưu trữ", true);
        jdbc.update("UPDATE center_worlds SET archived_at = now() WHERE id = ?", archived);
        UUID foreign = insertWorld(centerB, "Của trung tâm B", true);
        for (UUID id : new UUID[]{unpublished, archived, foreign, UUID.randomUUID()}) {
            mvc.perform(studentGet("/api/student/worlds/" + id)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WORLD_NOT_FOUND"));
        }
        // Chưa đăng nhập thì không thấy gì.
        mvc.perform(get("/api/student/worlds/" + world).header("X-Forwarded-Host", host())).andExpect(status().isUnauthorized());
    }

    @Test
    void anAssetOfAnotherCenterNeverResolves() throws Exception {
        UUID other = asset(centerB, "ROOM", "b".repeat(64));
        jdbc.update("UPDATE center_worlds SET published_scene = replace(published_scene::text, ?, ?)::jsonb WHERE id = ?", roomAsset.toString(), other.toString(), world);
        // Ảnh phòng thuộc trung tâm khác không được dịch ra URL (chốt thứ hai ở phía đọc): phòng chỉ còn nền màu.
        mvc.perform(studentGet("/api/student/worlds/" + world)).andExpect(status().isOk()).andExpect(jsonPath("$.scene.rooms[0].art").doesNotExist());
    }

    @Test
    void courseStateCarriesTheCustomWorldOnlyOnceBothCourseAndWorldArePublished() throws Exception {
        String base = "/api/admin/courses/" + course;
        // Trước khi gắn: không có.
        staff(post(base + "/publish"), Map.of()).andExpect(status().isOk());
        mvc.perform(studentGet("/api/student/courses/" + course)).andExpect(status().isOk()).andExpect(jsonPath("$.customWorld").doesNotExist());

        // Gắn thế giới (bằng SQL; WorldAdminIT thử đường PATCH) rồi xuất bản lại khoá: snapshot ghi id, học sinh thấy tóm tắt. Khoá phải đang dùng đúng thế giới mẫu (castle) mà thế giới riêng được chép từ.
        jdbc.update("UPDATE courses SET custom_world_id = ?, world = 'castle', updated_at = clock_timestamp() WHERE id = ?", world, course);
        mvc.perform(get(base).header("X-Forwarded-Host", host()).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.customWorldId").value(world.toString()));
        staff(post(base + "/publish"), Map.of()).andExpect(status().isOk());
        JsonNode snapshot = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ? ORDER BY version DESC LIMIT 1", String.class, course));
        assertThat(snapshot.get("schema").asInt()).isEqualTo(14);
        assertThat(snapshot.get("customWorldId").asText()).isEqualTo(world.toString());
        // Cảnh không nằm trong snapshot (học sinh luôn thấy bản mới nhất của thế giới).
        assertThat(snapshot.toString()).doesNotContain("rooms");
        mvc.perform(studentGet("/api/student/courses/" + course)).andExpect(status().isOk())
                .andExpect(jsonPath("$.world").value(jdbc.queryForObject("SELECT world FROM courses WHERE id = ?", String.class, course)))
                .andExpect(jsonPath("$.customWorld.id").value(world.toString())).andExpect(jsonPath("$.customWorld.version").value(1))
                .andExpect(jsonPath("$.customWorld.name").value("Lâu đài của Mầm"));

        // Xuất bản thế giới lần nữa (version tăng): học sinh thấy ngay, không cần xuất bản lại khoá.
        jdbc.update("UPDATE center_worlds SET published_version = 2 WHERE id = ?", world);
        mvc.perform(studentGet("/api/student/courses/" + course)).andExpect(jsonPath("$.customWorld.version").value(2));

        // Thế giới bị ẩn (lưu trữ): rơi về cảnh mẫu, không lỗi.
        jdbc.update("UPDATE center_worlds SET archived_at = now() WHERE id = ?", world);
        mvc.perform(studentGet("/api/student/courses/" + course)).andExpect(status().isOk()).andExpect(jsonPath("$.customWorld").doesNotExist());
    }

    @Test
    void studentWorldIsRevalidatedWithAnETagSoAStaleSceneNeverFollowsANewVersion() throws Exception {
        String etag = mvc.perform(studentGet("/api/student/worlds/" + world)).andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag");
        assertThat(etag).isEqualTo("\"" + world + "-1\"");
        mvc.perform(studentGet("/api/student/worlds/" + world).header("If-None-Match", etag)).andExpect(status().isNotModified());
        // Xuất bản lại (version 2): ETag cũ không còn khớp, trả bản mới kèm ETag mới.
        jdbc.update("UPDATE center_worlds SET published_version = 2 WHERE id = ?", world);
        mvc.perform(studentGet("/api/student/worlds/" + world).header("If-None-Match", etag)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("ETag", "\"" + world + "-2\""));
        // Thế giới của trung tâm khác vẫn là 404 dù gửi ETag.
        mvc.perform(studentGet("/api/student/worlds/" + insertWorld(centerB, "B", true)).header("If-None-Match", etag)).andExpect(status().isNotFound());
    }

    @Test
    void changingTheCourseWorldIsRefusedWhileItUsesACustomWorldBuiltOnAnotherTemplate() throws Exception {
        jdbc.update("UPDATE courses SET custom_world_id = ? WHERE id = ?", world, course);
        String base = "/api/admin/courses/" + course;
        // Cùng mẫu gốc (castle) thì đổi thế nào cũng không lệch: lưu lại chính nó được.
        staff(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(base), Map.of("title", "Math", "world", "castle")).andExpect(status().isOk());
        staff(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(base), Map.of("title", "Math", "world", "sky")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_WORLD_MISMATCH"));
        assertThat(jdbc.queryForObject("SELECT world FROM courses WHERE id = ?", String.class, course)).isNotEqualTo("sky");
        // Bỏ thế giới riêng thì đổi được.
        jdbc.update("UPDATE courses SET custom_world_id = NULL WHERE id = ?", course);
        staff(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(base), Map.of("title", "Math", "world", "sky")).andExpect(status().isOk());
    }

    @Test
    void aMalformedCustomWorldIdInASnapshotOnlyFallsBackToTheTemplateScene() throws Exception {
        staff(post("/api/admin/courses/" + course + "/publish"), Map.of()).andExpect(status().isOk());
        jdbc.update("UPDATE course_versions SET snapshot = jsonb_set(snapshot, '{customWorldId}', '\"not-a-uuid\"') WHERE course_id = ?", course);
        mvc.perform(studentGet("/api/student/courses/" + course)).andExpect(status().isOk()).andExpect(jsonPath("$.customWorld").doesNotExist());
    }

    @Test
    void theDatabaseRefusesAWorldOfAnotherCenter() {
        UUID foreign = insertWorld(centerB, "Của B", true);
        assertThatThrownBy(() -> jdbc.update("UPDATE courses SET custom_world_id = ? WHERE id = ?", foreign, course)).isInstanceOf(DataIntegrityViolationException.class);
        // Của chính trung tâm thì được.
        assertThat(jdbc.update("UPDATE courses SET custom_world_id = ? WHERE id = ?", world, course)).isEqualTo(1);
    }

    @Test
    void publishedStateAndNameConstraintsHold() {
        assertThatThrownBy(() -> jdbc.update("UPDATE center_worlds SET published_scene = NULL WHERE id = ?", world)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE center_worlds SET name = '' WHERE id = ?", world)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE center_worlds SET base_world = 'atlantis' WHERE id = ?", world)).isInstanceOf(DataIntegrityViolationException.class);
        // Cùng ảnh (cùng hash, cùng loại) của một trung tâm chỉ lưu một lần.
        assertThatThrownBy(() -> asset(centerA, "ROOM", "r".repeat(64))).isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID asset(UUID center, String kind, String hash) {
        boolean room = "ROOM".equals(kind);
        String name = (room ? "room-" : "sticker-") + hash.charAt(0);
        return jdbc.queryForObject("""
                INSERT INTO center_world_assets (center_id, kind, url, url_sm, key, sha256, bytes) VALUES (?, ?, ?, ?, ?, ?, 1000) RETURNING id""", UUID.class,
                center, kind, "https://files.test/" + name + (room ? ".jpg" : ".png"), room ? "https://files.test/" + name + "-sm.jpg" : null, "center-worlds/" + name, hash);
    }

    /** Thế giới mẫu lâu đài rút còn 2 phòng: phòng 1 dùng ảnh trung tâm, phòng 2 dùng ảnh Moov. */
    private UUID insertWorld(UUID center, String name, boolean published) {
        com.fasterxml.jackson.databind.node.ObjectNode scene = WorldTemplates.scene("castle");
        com.fasterxml.jackson.databind.node.ArrayNode rooms = (com.fasterxml.jackson.databind.node.ArrayNode) scene.get("rooms");
        while (rooms.size() > 2) {
            rooms.remove(rooms.size() - 1);
        }
        UUID room = center.equals(centerA) ? roomAsset : null;
        UUID sticker = center.equals(centerA) ? stickerAsset : null;
        if (room != null) {
            ((com.fasterxml.jackson.databind.node.ObjectNode) rooms.get(0)).putObject("art").put("asset", room.toString());
            ((com.fasterxml.jackson.databind.node.ObjectNode) ((com.fasterxml.jackson.databind.node.ArrayNode) rooms.get(0).get("objects")).get(0)).putObject("art").put("asset", sticker.toString());
        }
        String text = scene.toString();
        return jdbc.queryForObject("""
                INSERT INTO center_worlds (center_id, base_world, name, draft_scene, published_scene, published_version, published_at)
                VALUES (?, 'castle', ?, ?::jsonb, CASE WHEN ? THEN ?::jsonb END, CASE WHEN ? THEN 1 ELSE 0 END, CASE WHEN ? THEN now() END) RETURNING id""", UUID.class,
                center, name, text, published, text, published, published);
    }

    private MockHttpServletRequestBuilder studentGet(String path) {
        return get(path).header("X-Forwarded-Host", host()).cookie(anna.cookies());
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host()).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static String host() {
        return "center-a.app.moovpark.com";
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
