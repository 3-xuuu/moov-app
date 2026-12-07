package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Soạn thế giới riêng của trung tâm (Nhóm 9, W3): chép mẫu, lưu nháp có kiểm version, xuất bản, tải ảnh, gắn vào khoá, lưu trữ; trung tâm A không đọc, sửa, dùng lại thế giới hay ảnh của B (A/B);
 * học sinh chỉ thấy bản đã xuất bản.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WorldAdminIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String HOST_B = "center-b.app.moovpark.com";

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
    Cookie ownerB;
    Cookie teacherA;
    StudentFixtures.Browser anna;
    UUID course;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        fixtures.addMember(centerA, fixtures.createStaff("owner-a@example.com", "NONE"), "OWNER", "ACTIVE");
        fixtures.addMember(centerB, fixtures.createStaff("owner-b@example.com", "NONE"), "OWNER", "ACTIVE");
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        ownerB = fixtures.login("owner-b@example.com");
        teacherA = fixtures.login("teacher-a@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("anna@example.com", null);
        course = newCourse(ownerA, HOST_A);
        // Khoá có một bài tập để xuất bản được.
        String base = "/api/admin/courses/" + course;
        UUID module = UUID.fromString(body(as(ownerA, HOST_A, post(base + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        as(ownerA, HOST_A, post(base + "/modules/" + module + "/lessons"), Map.of("title", "L1", "kind", "STANDARD")).andExpect(status().isCreated());
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, module);
        as(ownerA, HOST_A, post(base + "/lessons/" + lesson + "/activities"), Map.of("type", "MCQ", "title", "Q", "content", json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"1+1?\"}],\"options\":[{\"id\":\"a\",\"text\":\"2\",\"correct\":true},{\"id\":\"b\",\"text\":\"3\",\"correct\":false}]}"))).andExpect(status().isCreated());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        for (String key : new String[]{"world.max_per_center", "world.max_assets_per_center", "world.uploads_per_hour"}) {
            jdbc.update("UPDATE platform_settings SET value = ?::jsonb WHERE key = ?", switch (key) {
                case "world.max_per_center" -> "10";
                case "world.max_assets_per_center" -> "200";
                default -> "30";
            }, key);
        }
    }

    @Test
    void templatesListTheEightMoovWorldsWithTheirRoomCount() throws Exception {
        JsonNode templates = body(as(ownerA, HOST_A, get("/api/admin/worlds/templates")).andExpect(status().isOk()));
        assertThat(templates).hasSize(8);
        JsonNode castle = null;
        for (JsonNode template : templates) {
            if ("castle".equals(template.get("slug").asText())) {
                castle = template;
            }
        }
        assertThat(castle).isNotNull();
        assertThat(castle.get("rooms").asInt()).isEqualTo(8);
        assertThat(castle.get("nameVi").asText()).isNotBlank();
    }

    @Test
    void copyingATemplateMakesADraftThatStudentsCannotSeeUntilItIsPublished() throws Exception {
        JsonNode created = body(as(teacherA, HOST_A, post("/api/admin/worlds"), Map.of("baseWorld", "castle", "name", "Lâu đài của lớp")).andExpect(status().isCreated()));
        UUID id = UUID.fromString(created.get("id").asText());
        assertThat(created.get("draftVersion").asInt()).isEqualTo(1);
        assertThat(created.get("publishedVersion").asInt()).isZero();
        assertThat(created.get("unpublishedChanges").asBoolean()).isTrue();
        assertThat(created.at("/scene/rooms")).hasSize(8);
        // Bản xem trước đã đổi ảnh Moov ra đường dẫn, cùng hình với bản học sinh nhận.
        assertThat(created.at("/preview/rooms/0/art/src").asText()).startsWith("/site/rooms/castle/");

        // Chưa xuất bản: học sinh 404 (cùng mã với "không có").
        mvc.perform(get("/api/student/worlds/" + id).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WORLD_NOT_FOUND"));

        JsonNode published = body(as(teacherA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk()));
        assertThat(published.get("publishedVersion").asInt()).isEqualTo(1);
        assertThat(published.get("unpublishedChanges").asBoolean()).isFalse();
        mvc.perform(get("/api/student/worlds/" + id).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));

        // Xuất bản lại khi không đổi gì: không tăng version.
        assertThat(body(as(teacherA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk())).get("publishedVersion").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.world_publish' AND center_id = ?", Integer.class, centerA)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.world_create' AND center_id = ?", Integer.class, centerA)).isEqualTo(1);
    }

    @Test
    void savingTheDraftChecksTheVersionAndNeverTouchesWhatStudentsSee() throws Exception {
        JsonNode world = createWorld("jungle", "Rừng của lớp");
        UUID id = UUID.fromString(world.get("id").asText());
        as(ownerA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk());

        ObjectNode scene = (ObjectNode) world.get("scene").deepCopy();
        ((ObjectNode) scene.get("rooms").get(0)).put("name", "Cổng rừng của lớp 5A");
        JsonNode saved = body(as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "name", "Rừng 5A", "scene", scene)).andExpect(status().isOk()));
        assertThat(saved.get("draftVersion").asInt()).isEqualTo(2);
        assertThat(saved.get("name").asText()).isEqualTo("Rừng 5A");
        assertThat(saved.get("unpublishedChanges").asBoolean()).isTrue();
        assertThat(saved.at("/preview/rooms/0/name").asText()).isEqualTo("Cổng rừng của lớp 5A");

        // Học sinh vẫn thấy bản xuất bản cũ (không có tên phòng riêng).
        JsonNode seen = body(mvc.perform(get("/api/student/worlds/" + id).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isOk()));
        assertThat(seen.at("/scene/rooms/0/name").isMissingNode()).isTrue();

        // Lưu lại với version cũ: 409, và không ghi đè.
        as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "scene", scene)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WORLD_VERSION_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT draft_version FROM center_worlds WHERE id = ?", Integer.class, id)).isEqualTo(2);

        as(ownerA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk()).andExpect(jsonPath("$.publishedVersion").value(2));
        assertThat(body(mvc.perform(get("/api/student/worlds/" + id).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isOk())).at("/scene/rooms/0/name").asText())
                .isEqualTo("Cổng rừng của lớp 5A");
    }

    @Test
    void aSceneThatBreaksTheRulesIsRefusedAndTheDraftStaysAsItWas() throws Exception {
        JsonNode world = createWorld("sky", "Trời");
        UUID id = UUID.fromString(world.get("id").asText());
        ObjectNode scene = (ObjectNode) world.get("scene").deepCopy();

        ((ObjectNode) scene.get("rooms").get(0)).put("name", "Gọi 0912345678 nhé");
        as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "scene", scene)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WORLD_SCENE_INVALID"));

        scene = (ObjectNode) world.get("scene").deepCopy();
        ((ObjectNode) scene.get("rooms").get(0)).putObject("art").put("moov", "castle/khong-co-that");
        as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "scene", scene)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WORLD_SCENE_INVALID"));

        scene = (ObjectNode) world.get("scene").deepCopy();
        ((ObjectNode) scene.get("rooms").get(0)).putObject("art").put("asset", UUID.randomUUID().toString());
        as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "scene", scene)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WORLD_SCENE_INVALID"));

        as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "name", "Gọi 0912345678", "scene", world.get("scene"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WORLD_NAME_INVALID"));
        assertThat(jdbc.queryForObject("SELECT draft_version FROM center_worlds WHERE id = ?", Integer.class, id)).isEqualTo(1);
        as(ownerA, HOST_A, post("/api/admin/worlds"), Map.of("baseWorld", "atlantis", "name", "X")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WORLD_UNAVAILABLE"));
    }

    @Test
    void uploadedArtIsResizedStoredOnceAndUsableInTheCentersOwnScene() throws Exception {
        JsonNode room = body(upload(ownerA, HOST_A, "room", image(900, 900, Color.ORANGE, true)).andExpect(status().isCreated()));
        assertThat(room.get("kind").asText()).isEqualTo("ROOM");
        assertThat(room.get("url").asText()).endsWith("/room.jpg");
        assertThat(room.get("urlSm").asText()).endsWith("/room-sm.jpg");
        // Cùng ảnh gốc: trả lại đúng bản ghi cũ, không tạo bản thứ hai.
        JsonNode again = body(upload(ownerA, HOST_A, "room", image(900, 900, Color.ORANGE, true)).andExpect(status().isCreated()));
        assertThat(again.get("id").asText()).isEqualTo(room.get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM center_world_assets WHERE center_id = ?", Integer.class, centerA)).isEqualTo(1);
        // Ảnh phòng ra đúng cỡ 720×1080 và bản nhỏ 360×540 (cắt giữa về 2:3).
        BufferedImage big = readStored(room.get("url").asText());
        BufferedImage small = readStored(room.get("urlSm").asText());
        assertThat(new int[]{big.getWidth(), big.getHeight()}).containsExactly(720, 1080);
        assertThat(new int[]{small.getWidth(), small.getHeight()}).containsExactly(360, 540);

        JsonNode sticker = body(upload(ownerA, HOST_A, "sticker", image(1000, 500, Color.PINK, false)).andExpect(status().isCreated()));
        assertThat(sticker.get("urlSm").isNull()).isTrue();
        BufferedImage stickerImage = readStored(sticker.get("url").asText());
        assertThat(new int[]{stickerImage.getWidth(), stickerImage.getHeight()}).containsExactly(256, 128);

        // Dùng cả hai trong cảnh, xuất bản: học sinh nhận địa chỉ ảnh của trung tâm.
        JsonNode world = createWorld("castle", "Của lớp");
        UUID id = UUID.fromString(world.get("id").asText());
        ObjectNode scene = (ObjectNode) world.get("scene").deepCopy();
        ((ObjectNode) scene.get("rooms").get(0)).putObject("art").put("asset", room.get("id").asText());
        ObjectNode object = (ObjectNode) scene.get("rooms").get(0).get("objects").get(0);
        object.putObject("art").put("asset", sticker.get("id").asText());
        as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "scene", scene)).andExpect(status().isOk());
        as(ownerA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk());
        JsonNode seen = body(mvc.perform(get("/api/student/worlds/" + id).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isOk()));
        assertThat(seen.at("/scene/rooms/0/art/src").asText()).isEqualTo(room.get("url").asText());
        assertThat(seen.at("/scene/rooms/0/art/srcSm").asText()).isEqualTo(room.get("urlSm").asText());
        assertThat(seen.at("/scene/rooms/0/objects/0/src").asText()).isEqualTo(sticker.get("url").asText());

        // Ảnh phòng không dùng làm đồ vật được (sai loại).
        object.putObject("art").put("asset", room.get("id").asText());
        as(ownerA, HOST_A, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 2, "scene", scene)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.world_asset_upload' AND center_id = ?", Integer.class, centerA)).isEqualTo(2);
        assertThat(body(as(ownerA, HOST_A, get("/api/admin/worlds/assets?kind=STICKER")).andExpect(status().isOk()))).hasSize(1);
    }

    @Test
    void badUploadsAreRefusedBeforeTheyCostAnything() throws Exception {
        upload(ownerA, HOST_A, "room", image(300, 300, Color.RED, false)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        upload(ownerA, HOST_A, "sticker", image(16, 16, Color.RED, false)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        upload(ownerA, HOST_A, "room", new byte[]{1, 2, 3}).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        upload(ownerA, HOST_A, "banner", image(800, 800, Color.RED, false)).andExpect(status().isBadRequest());
        upload(ownerA, HOST_A, "sticker", new byte[2 * 1024 * 1024 + 1]).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM center_world_assets", Integer.class)).isZero();
        // Chưa đăng nhập, hay không phải thành viên trung tâm: bị chặn trước khi phân tích file.
        mvc.perform(multipart(HttpMethod.POST, "/api/admin/worlds/assets/room").file(new MockMultipartFile("file", "a.png", "image/png", new byte[]{1})).header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN))
                .andExpect(status().isUnauthorized());
        upload(ownerB, HOST_A, "room", image(800, 800, Color.RED, false)).andExpect(status().isForbidden());
    }

    @Test
    void limitsOnWorldsAssetsAndUploadsPerHourAreReadFromSettings() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'world.max_per_center'");
        createWorld("castle", "Một");
        JsonNode second = createWorld("sky", "Hai");
        as(ownerA, HOST_A, post("/api/admin/worlds"), Map.of("baseWorld", "ice", "name", "Ba")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WORLD_LIMIT"));
        as(ownerA, HOST_A, post("/api/admin/worlds/" + second.get("id").asText() + "/duplicate")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WORLD_LIMIT"));
        // Lưu trữ một thế giới trả lại chỗ.
        as(ownerA, HOST_A, delete("/api/admin/worlds/" + second.get("id").asText())).andExpect(status().isNoContent());
        as(ownerA, HOST_A, post("/api/admin/worlds"), Map.of("baseWorld", "ice", "name", "Ba")).andExpect(status().isCreated());

        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'world.max_assets_per_center'");
        upload(ownerA, HOST_A, "sticker", image(100, 100, Color.RED, false)).andExpect(status().isCreated());
        upload(ownerA, HOST_A, "sticker", image(100, 100, Color.RED, false)).andExpect(status().isCreated());
        upload(ownerA, HOST_A, "sticker", image(100, 100, Color.BLUE, false)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WORLD_ASSET_LIMIT"));

        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'world.max_assets_per_center'");
        // Bộ đếm tính mọi lượt gọi trong giờ (đã 3 lượt ở trên): lượt thứ 4 qua, lượt thứ 5 bị chặn.
        jdbc.update("UPDATE platform_settings SET value = '4' WHERE key = 'world.uploads_per_hour'");
        upload(ownerA, HOST_A, "sticker", image(100, 100, Color.GREEN, false)).andExpect(status().isCreated());
        upload(ownerA, HOST_A, "sticker", image(100, 100, Color.YELLOW, false)).andExpect(status().isTooManyRequests());
    }

    @Test
    void aCourseCanOnlyUseAPublishedWorldBuiltOnItsOwnTemplateAndPublishingTheCourseRecordsIt() throws Exception {
        String base = "/api/admin/courses/" + course;
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "world", "castle")).andExpect(status().isOk());
        JsonNode world = createWorld("castle", "Lâu đài lớp");
        UUID id = UUID.fromString(world.get("id").asText());

        // Chưa xuất bản: không gắn được.
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "customWorldId", id.toString())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WORLD_UNAVAILABLE"));
        as(ownerA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk());

        // Thế giới riêng chép từ mẫu khác với thế giới của khoá: 409.
        JsonNode jungle = createWorld("jungle", "Rừng");
        as(ownerA, HOST_A, post("/api/admin/worlds/" + jungle.get("id").asText() + "/publish")).andExpect(status().isOk());
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "customWorldId", jungle.get("id").asText())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_WORLD_MISMATCH"));
        // Đổi cả thế giới mẫu của khoá cho khớp trong cùng một lần: được.
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "world", "jungle", "customWorldId", jungle.get("id").asText())).andExpect(status().isOk()).andExpect(jsonPath("$.customWorldId").value(jungle.get("id").asText()));
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "world", "castle", "customWorldId", id.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.customWorldId").value(id.toString()));
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "customWorldId", id.toString(), "clearCustomWorld", true)).andExpect(status().isBadRequest());

        // Khoá xuất bản: snapshot ghi id; học sinh thấy customWorld.
        as(ownerA, HOST_A, post(base + "/publish")).andExpect(status().isOk());
        mvc.perform(get("/api/student/courses/" + course).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.customWorld.id").value(id.toString())).andExpect(jsonPath("$.customWorld.version").value(1));
        // Gắn là một thay đổi chưa xuất bản của khoá; gỡ cũng vậy.
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "clearCustomWorld", true)).andExpect(status().isOk()).andExpect(jsonPath("$.customWorldId").doesNotExist())
                .andExpect(jsonPath("$.hasUnpublishedChanges").value(true));

        // Gắn lại và thử lưu trữ: đang dùng thì 409.
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "customWorldId", id.toString())).andExpect(status().isOk());
        as(ownerA, HOST_A, delete("/api/admin/worlds/" + id)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WORLD_IN_USE"));
        as(ownerA, HOST_A, get("/api/admin/worlds/" + id)).andExpect(jsonPath("$.courses").value(1));
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "clearCustomWorld", true)).andExpect(status().isOk());
        // Bản NHÁP đã gỡ nhưng bản xuất bản mới nhất (cái học sinh đang đọc) vẫn trỏ tới thế giới: chưa lưu trữ được, nếu không các em âm thầm mất cảnh riêng.
        as(ownerA, HOST_A, delete("/api/admin/worlds/" + id)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WORLD_IN_USE"));
        as(ownerA, HOST_A, get("/api/admin/worlds/" + id)).andExpect(jsonPath("$.courses").value(1));
        as(ownerA, HOST_A, post(base + "/publish")).andExpect(status().isOk());
        as(ownerA, HOST_A, delete("/api/admin/worlds/" + id)).andExpect(status().isNoContent());
        as(ownerA, HOST_A, delete("/api/admin/worlds/" + id)).andExpect(status().isNoContent());
        as(ownerA, HOST_A, get("/api/admin/worlds/" + id)).andExpect(status().isNotFound());
        // Thế giới đã lưu trữ không gắn được nữa, và học sinh không còn thấy.
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "customWorldId", id.toString())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/student/worlds/" + id).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isNotFound());
        assertThat(body(as(ownerA, HOST_A, get("/api/admin/worlds")).andExpect(status().isOk())).findValuesAsText("id")).doesNotContain(id.toString());
    }

    @Test
    void publishingTheCourseIsRefusedWhenItsWorldWasMadeUnavailableBehindItsBack() throws Exception {
        String base = "/api/admin/courses/" + course;
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "world", "castle")).andExpect(status().isOk());
        UUID id = UUID.fromString(createWorld("castle", "Lâu đài lớp").get("id").asText());
        as(ownerA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk());
        as(ownerA, HOST_A, patch(base), Map.of("title", "Math", "customWorldId", id.toString())).andExpect(status().isOk());
        jdbc.update("UPDATE center_worlds SET archived_at = now() WHERE id = ?", id);
        as(ownerA, HOST_A, post(base + "/publish")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_WORLD_INVALID"));
    }

    @Test
    void centerBCannotReadChangeUseOrReuseCenterAsWorldsOrArt() throws Exception {
        JsonNode world = createWorld("castle", "Của A");
        UUID id = UUID.fromString(world.get("id").asText());
        as(ownerA, HOST_A, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isOk());
        JsonNode roomA = body(upload(ownerA, HOST_A, "room", image(800, 1200, Color.RED, false)).andExpect(status().isCreated()));

        // B không thấy, không đọc, không sửa, không xuất bản, không chép, không lưu trữ thế giới của A: tất cả đều 404.
        assertThat(body(as(ownerB, HOST_B, get("/api/admin/worlds")).andExpect(status().isOk()))).isEmpty();
        as(ownerB, HOST_B, get("/api/admin/worlds/" + id)).andExpect(status().isNotFound());
        as(ownerB, HOST_B, put("/api/admin/worlds/" + id + "/draft"), Map.of("version", 1, "scene", world.get("scene"))).andExpect(status().isNotFound());
        as(ownerB, HOST_B, post("/api/admin/worlds/" + id + "/publish")).andExpect(status().isNotFound());
        as(ownerB, HOST_B, post("/api/admin/worlds/" + id + "/duplicate")).andExpect(status().isNotFound());
        as(ownerB, HOST_B, delete("/api/admin/worlds/" + id)).andExpect(status().isNotFound());
        assertThat(body(as(ownerB, HOST_B, get("/api/admin/worlds/assets")).andExpect(status().isOk()))).isEmpty();
        // Chủ A nhưng gõ host của B: không phải thành viên.
        as(ownerA, HOST_B, get("/api/admin/worlds/" + id)).andExpect(status().isForbidden());

        // B dùng ảnh của A trong cảnh của chính B: bị từ chối như ảnh không có.
        JsonNode mine = createWorldAs(ownerB, HOST_B, "castle", "Của B");
        ObjectNode scene = (ObjectNode) mine.get("scene").deepCopy();
        ((ObjectNode) scene.get("rooms").get(0)).putObject("art").put("asset", roomA.get("id").asText());
        as(ownerB, HOST_B, put("/api/admin/worlds/" + mine.get("id").asText() + "/draft"), Map.of("version", 1, "scene", scene)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WORLD_SCENE_INVALID"));

        // B gắn thế giới của A vào khoá của B: bị từ chối như thế giới không có (kể cả khi nó đã xuất bản).
        UUID courseB = newCourse(ownerB, HOST_B);
        as(ownerB, HOST_B, patch("/api/admin/courses/" + courseB), Map.of("title", "Math", "world", "castle", "customWorldId", id.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WORLD_UNAVAILABLE"));
        // Học sinh của A: thế giới của B là 404.
        as(ownerB, HOST_B, post("/api/admin/worlds/" + mine.get("id").asText() + "/publish")).andExpect(status().isOk());
        mvc.perform(get("/api/student/worlds/" + mine.get("id").asText()).header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isNotFound());
        // Mọi thứ của A còn nguyên.
        assertThat(jdbc.queryForObject("SELECT draft_version FROM center_worlds WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT archived_at IS NULL FROM center_worlds WHERE id = ?", Boolean.class, id)).isTrue();
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private JsonNode createWorld(String base, String name) throws Exception {
        return createWorldAs(ownerA, HOST_A, base, name);
    }

    private JsonNode createWorldAs(Cookie cookie, String host, String base, String name) throws Exception {
        return body(as(cookie, host, post("/api/admin/worlds"), Map.of("baseWorld", base, "name", name)).andExpect(status().isCreated()));
    }

    private UUID newCourse(Cookie cookie, String host) throws Exception {
        return UUID.fromString(body(as(cookie, host, post("/api/admin/courses"), Map.of("title", "Math", "subject", "MATH", "teachingLanguage", "en")).andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions as(Cookie cookie, String host, MockHttpServletRequestBuilder request) throws Exception {
        return as(cookie, host, request, null);
    }

    private ResultActions as(Cookie cookie, String host, MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions upload(Cookie cookie, String host, String kind, byte[] bytes) throws Exception {
        return mvc.perform(multipart(HttpMethod.POST, "/api/admin/worlds/assets/" + kind).file(new MockMultipartFile("file", "a.png", "image/png", bytes))
                .header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Đọc lại file đã lưu: dev và test dùng LocalFileStorage, URL dạng {@code /api/public/files/<key>}. */
    private BufferedImage readStored(String url) throws Exception {
        byte[] bytes = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static byte[] image(int width, int height, Color color, boolean jpeg) throws Exception {
        BufferedImage image = new BufferedImage(width, height, jpeg ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, jpeg ? "jpeg" : "png", out);
        return out.toByteArray();
    }
}
