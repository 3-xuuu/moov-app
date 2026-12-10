package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.storage.FileStorage;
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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cài app của em lên điện thoại (E1): xuất bản bản chụp dự án, SELF mặc định, LINK cần phụ huynh và công tắc nền tảng, link chỉ mở ở đúng host, đổi link, gỡ, quét chữ, chỉ media đã chụp, tách theo
 * học sinh và trung tâm, và không có dữ liệu cá nhân nào trong phản hồi công khai.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AppPublicationIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}},{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":null,\"props\":{\"Text\":\"0\"}}]}";
    private static final String CLICK = "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"đã bấm\"}}]}]";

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
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    Cookie teacherA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    UUID course;
    UUID app;
    UUID mediaIn;
    UUID mediaOut;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID a = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, a, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID t = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, t, "TEACHER", "ACTIVE");
        teacherA = fixtures.login("teacher-a@example.com");
        UUID b = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);

        mediaIn = media(a, "image/png", "app-pub-in");
        mediaOut = media(a, "image/png", "app-pub-out");
        String content = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app.\"}],\"design\":" + DESIGN + ",\"blocks\":[],\"rubric\":{\"requiredComponents\":[],\"requiredEvents\":[],\"minBlocks\":0},"
                + "\"imageMediaIds\":[\"" + mediaIn + "\",\"" + mediaOut + "\"],\"audioMediaIds\":[],\"explanation\":\"EXPL-secret\"}";
        course = UUID.fromString(body(staff("a", ownerA, post("/api/admin/courses"), Map.of("title", "App")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff("a", ownerA, post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "App đầu tay", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "APP_BUILDER");
        request.put("title", "App có nút");
        request.put("content", json.readTree(content));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        app = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        for (StudentFixtures.Browser student : new StudentFixtures.Browser[]{anna, bea}) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, course);
        }
        jdbc.update("DELETE FROM rate_limits");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'workshop.link_publish_enabled'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'workshop.max_publications_per_student'");
        jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'workshop.public_reads_per_minute'");
        jdbc.update("UPDATE platform_settings SET value = '600' WHERE key = 'workshop.public_media_reads_per_minute'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void publishingNeedsASavedProjectThenSelfAppOpensOnlyForItsOwner() throws Exception {
        publish(anna, "a", "SELF", "App của An", "rocket").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_NOT_SAVED"));
        current(anna, "a").andExpect(jsonPath("$.published").value(false));
        save(anna, 0, DESIGN, CLICK);
        String token = body(publish(anna, "a", "SELF", "App của An", "rocket").andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true)).andExpect(jsonPath("$.visibility").value("SELF"))
                .andExpect(jsonPath("$.token").value(org.hamcrest.Matchers.matchesPattern("[0-9a-f]{32}")))).get("token").asText();
        // Token không nằm ở DB dạng rõ.
        assertThat(jdbc.queryForObject("SELECT token_hash FROM app_publications", String.class)).isNotEqualTo(token).hasSize(64);
        current(anna, "a").andExpect(jsonPath("$.published").value(true)).andExpect(jsonPath("$.token").value(token));
        open(anna, "a", token).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("App của An")).andExpect(jsonPath("$.design.components[0].id").value("Button1"))
                .andExpect(jsonPath("$.blocks[0].component").value("Button1"));
        // K9a: cảm biến thật của app đã xuất bản theo công tắc HIỆN TẠI của phụ huynh chủ app (mặc định tắt; tắt lại thì ngừng ngay).
        open(anna, "a", token).andExpect(jsonPath("$.sensors").value(false));
        jdbc.update("INSERT INTO student_parent_settings (student_id, sensors_enabled) VALUES (?, true)", anna.studentId());
        open(anna, "a", token).andExpect(jsonPath("$.sensors").value(true));
        jdbc.update("UPDATE student_parent_settings SET sensors_enabled = false WHERE student_id = ?", anna.studentId());
        open(anna, "a", token).andExpect(jsonPath("$.sensors").value(false));
        // Em khác, trung tâm khác, và người chưa đăng nhập đều không mở được app SELF.
        open(bea, "a", token).andExpect(status().isNotFound());
        open(anna, "b", token).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("APP_NOT_FOUND"));
        mvc.perform(get("/api/student/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        // Khoá hết hạn thì app SELF không mở nữa.
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE student_id = ?", anna.studentId());
        open(anna, "a", token).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
    }

    @Test
    void theAppIsASnapshotAndRepublishingKeepsTheLink() throws Exception {
        save(anna, 0, DESIGN, CLICK);
        String token = body(publish(anna, "a", "SELF", "Bản một", "star").andExpect(status().isOk())).get("token").asText();
        save(anna, 1, DESIGN, "[]");
        open(anna, "a", token).andExpect(jsonPath("$.blocks[0].component").value("Button1")).andExpect(jsonPath("$.version").value(1));
        publish(anna, "a", "SELF", "Bản hai", "cat").andExpect(status().isOk()).andExpect(jsonPath("$.token").value(token)).andExpect(jsonPath("$.version").value(2));
        open(anna, "a", token).andExpect(jsonPath("$.name").value("Bản hai")).andExpect(jsonPath("$.icon").value("cat")).andExpect(jsonPath("$.blocks").isEmpty());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_publications", Long.class)).isEqualTo(1);
    }

    @Test
    void linkSharingNeedsTheParentAndThePlatformSwitchAndOpensOnlyAtTheOwnersHost() throws Exception {
        save(anna, 0, DESIGN, CLICK);
        // Chưa mở khoá phụ huynh: chặn trước mọi việc khác.
        publish(anna, "a", "LINK", "Chia sẻ", "heart", anna.cookies()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        Cookie unlocked = unlocked(anna);
        Cookie[] withParent = {anna.access(), anna.device(), unlocked};
        // Công tắc nền tảng tắt (mặc định).
        publish(anna, "a", "LINK", "Chia sẻ", "heart", withParent).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LINK_PUBLISH_OFF"));
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'workshop.link_publish_enabled'");
        String token = body(publish(anna, "a", "LINK", "Chia sẻ", "heart", withParent).andExpect(status().isOk()).andExpect(jsonPath("$.visibility").value("LINK"))).get("token").asText();

        // Không đăng nhập, đúng host: mở được, và không lộ dữ liệu cá nhân nào.
        String opened = mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.name").value("Chia sẻ")).andExpect(jsonPath("$.design.components[0].id").value("Button1")).andReturn().getResponse().getContentAsString();
        assertThat(opened).doesNotContain(anna.studentId().toString()).doesNotContain("nickname").doesNotContain("student");
        // Host của trung tâm khác, token sai dạng, token lạ: cùng 404.
        mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("b"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/not-a-token").header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + "0".repeat(32)).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        // Khoá hết hạn: app LINK vẫn mở (thành quả của em). Trung tâm bị khoá thì không.
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE student_id = ?", anna.studentId());
        mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
    }

    @Test
    void theKillSwitchStopsEveryPublishedLinkAppButNotSelfApps() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'workshop.link_publish_enabled'");
        save(anna, 0, DESIGN, CLICK);
        Cookie[] withParent = {anna.access(), anna.device(), unlocked(anna)};
        String token = body(publish(anna, "a", "LINK", "Chia sẻ", "heart", withParent).andExpect(status().isOk())).get("token").asText();
        mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'workshop.link_publish_enabled'");
        mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + token + "/meta").header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        // Chính em vẫn mở app của mình ở app học sinh.
        open(anna, "a", token).andExpect(status().isOk());
    }

    @Test
    void switchingALinkAppToSelfKillsTheOldLinkEvenIfItIsSharedAgain() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'workshop.link_publish_enabled'");
        save(anna, 0, DESIGN, CLICK);
        Cookie[] withParent = {anna.access(), anna.device(), unlocked(anna)};
        String shared = body(publish(anna, "a", "LINK", "Chia sẻ", "heart", withParent).andExpect(status().isOk())).get("token").asText();
        String self = body(publish(anna, "a", "SELF", "Chia sẻ", "heart").andExpect(status().isOk())).get("token").asText();
        assertThat(self).as("chuyển về SELF đổi link").isNotEqualTo(shared);
        String again = body(publish(anna, "a", "LINK", "Chia sẻ", "heart", withParent).andExpect(status().isOk())).get("token").asText();
        // SELF sang LINK cũng đổi link: link SELF có nút sao chép nên có thể đã tới tay người khác, phụ huynh chỉ mở cho mọi người link mới.
        assertThat(again).isNotEqualTo(self).isNotEqualTo(shared);
        // Bản sao của link cũ (bạn bè đã lưu) không sống lại.
        mvc.perform(get("/api/public/apps/" + shared).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + self).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + again).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());
    }

    @Test
    void failedPublishAttemptsStillCountAgainstTheHourlyLimit() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'workshop.publishes_per_hour'");
        try {
            // Chưa lưu dự án nào: mỗi lần xuất bản đều 409, nhưng vẫn tốn một lượt (bộ đếm không bị rollback cùng lần xuất bản lỗi).
            publish(anna, "a", "SELF", "Chưa lưu", "star").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_NOT_SAVED"));
            publish(anna, "a", "SELF", "Chưa lưu", "star").andExpect(status().isConflict());
            publish(anna, "a", "SELF", "Chưa lưu", "star").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'workshop.publishes_per_hour'");
        }
    }

    @Test
    void mediaSetOnlyFromABlockIsCapturedAndAMediaIdInATextBlockIsNotMistakenForAPhone() throws Exception {
        String uuidLikePhone = "12345678-1234-1234-1234-123456789012";
        String blocks = "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Image1\",\"prop\":\"Picture\",\"value\":{\"type\":\"text\",\"value\":\"" + mediaIn + "\"}},"
                + "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"" + uuidLikePhone + "\"}}]}]";
        String design = DESIGN.replace("]}", ",{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{}}]}");
        save(anna, 0, design, blocks);
        publish(anna, "a", "SELF", "Ảnh từ khối", "star").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT asset_ids::text FROM app_publications", String.class)).isEqualTo("{" + mediaIn + "}");
    }

    @Test
    void metaForTheManifestNeedsNoLoginEvenForSelfAppsAndCarriesOnlyNameAndIcon() throws Exception {
        save(anna, 0, DESIGN, CLICK);
        String token = body(publish(anna, "a", "SELF", "Máy tính", "robot").andExpect(status().isOk())).get("token").asText();
        String meta = mvc.perform(get("/api/public/apps/" + token + "/meta").header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Máy tính"))
                .andExpect(jsonPath("$.icon").value("robot")).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(meta).size()).isEqualTo(2);
        mvc.perform(get("/api/public/apps/" + token + "/meta").header("X-Forwarded-Host", host("b"))).andExpect(status().isNotFound());
    }

    @Test
    void rotatingTheLinkKillsTheOldOneAndUnpublishingKillsEverything() throws Exception {
        save(anna, 0, DESIGN, CLICK);
        String first = body(publish(anna, "a", "SELF", "Đổi link", "dog").andExpect(status().isOk())).get("token").asText();
        String second = body(mvc.perform(post(pubUrl() + "/rotate").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk())).get("token").asText();
        assertThat(second).isNotEqualTo(first);
        open(anna, "a", first).andExpect(status().isNotFound());
        open(anna, "a", second).andExpect(status().isOk());
        current(anna, "a").andExpect(jsonPath("$.token").value(second));
        // Xuất bản lại sau khi đổi link: link mới giữ nguyên.
        publish(anna, "a", "SELF", "Đổi link", "dog").andExpect(jsonPath("$.token").value(second));

        mvc.perform(delete(pubUrl()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isNoContent());
        mvc.perform(delete(pubUrl()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isNoContent());
        open(anna, "a", second).andExpect(status().isNotFound());
        current(anna, "a").andExpect(jsonPath("$.published").value(false));
        mvc.perform(post(pubUrl() + "/rotate").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("APP_NOT_PUBLISHED"));
    }

    @Test
    void textsWithContactDetailsAreRejectedButEmojiAndSlashesPass() throws Exception {
        save(anna, 0, DESIGN.replace("\"Text\":\"Bấm\"", "\"Text\":\"Gọi 0901 234 567\""), CLICK);
        publish(anna, "a", "SELF", "Có số", "star").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_TEXT_NOT_ALLOWED")).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Button1.Text")));
        save(anna, 1, DESIGN, CLICK.replace("đã bấm", "kết bạn: be@example.com"));
        publish(anna, "a", "SELF", "Có email", "star").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_TEXT_NOT_ALLOWED"));
        save(anna, 2, DESIGN.replace("\"Text\":\"Bấm\"", "\"Text\":\"🎉\"").replace("\"Text\":\"0\"", "\"Text\":\"Thắng/Thua\""), CLICK);
        publish(anna, "a", "SELF", "Vui vẻ", "star").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_publications", Long.class)).isEqualTo(1);
    }

    @Test
    void nameIconAndVisibilityAreValidatedAndTheCountIsCapped() throws Exception {
        save(anna, 0, DESIGN, CLICK);
        publish(anna, "a", "SELF", "", "star").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_NAME_INVALID"));
        publish(anna, "a", "SELF", "x".repeat(31), "star").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_NAME_INVALID"));
        publish(anna, "a", "SELF", "zalo.me/abc", "star").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_NAME_INVALID"));
        publish(anna, "a", "SELF", "Tên đẹp", "../evil").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_ICON_INVALID"));
        publish(anna, "a", "FRIENDS", "Tên đẹp", "star").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_VISIBILITY_INVALID"));
        // Đã có một app khác của em ở trung tâm này và trần là 1: xuất bản mới bị chặn, nhưng xuất bản lại chính app đó thì không.
        jdbc.update("""
                INSERT INTO app_publications (student_id, center_id, course_id, activity_id, token_hash, name, icon, design, blocks)
                VALUES (?, ?, ?, ?, ?, 'Cũ', 'star', '{"components":[]}', '[]')""", anna.studentId(), centerA, course, UUID.randomUUID(), "f".repeat(64));
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'workshop.max_publications_per_student'");
        publish(anna, "a", "SELF", "Tên đẹp", "star").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("APP_LIMIT"));
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'workshop.max_publications_per_student'");
        publish(anna, "a", "SELF", "Tên đẹp", "star").andExpect(status().isOk());
        publish(anna, "a", "SELF", "Tên đẹp hơn", "star").andExpect(status().isOk());
    }

    @Test
    void onlyMediaCapturedAtPublishTimeIsServedAndTheFileIsStreamedWithSafeHeaders() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'workshop.link_publish_enabled'");
        String withImage = DESIGN.replace("]}", ",{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{\"Picture\":\"" + mediaIn + "\"}}]}");
        save(anna, 0, withImage, CLICK);
        Cookie[] withParent = {anna.access(), anna.device(), unlocked(anna)};
        String token = body(publish(anna, "a", "LINK", "Có ảnh", "star", withParent).andExpect(status().isOk())).get("token").asText();
        assertThat(jdbc.queryForObject("SELECT asset_ids::text FROM app_publications", String.class)).isEqualTo("{" + mediaIn + "}");

        String run = mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(jsonPath("$.assets.length()").value(1))
                .andExpect(jsonPath("$.assets[0].id").value(mediaIn.toString())).andExpect(jsonPath("$.assets[0].kind").value("IMAGE"))
                .andExpect(jsonPath("$.assets[0].url").value("/api/public/apps/" + token + "/media/" + mediaIn)).andReturn().getResponse().getContentAsString();
        // Không có URL ký hay key của bucket trong phản hồi.
        assertThat(run).doesNotContain("signature").doesNotContain("Signature").doesNotContain("expires").doesNotContain("app-pub-in");
        awaitBody(mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a")))).andExpect(status().isOk()).andExpect(content().bytes("PNG-app-pub-in".getBytes(StandardCharsets.UTF_8)))
                .andExpect(header().string("Content-Type", "image/png")).andExpect(header().string("X-Content-Type-Options", "nosniff")).andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=300")));
        // Safari luôn gửi Range cho thẻ audio: không được 500 hay cắt cụt, trả nguyên file.
        awaitBody(mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a")).header("Range", "bytes=0-1"))).andExpect(status().isOk())
                .andExpect(content().bytes("PNG-app-pub-in".getBytes(StandardCharsets.UTF_8))).andExpect(header().string("Accept-Ranges", "none"));
        // Media khác của cùng bài nhưng không được chụp, id lạ, host khác: 404.
        mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaOut).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + token + "/media/" + UUID.randomUUID()).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("b"))).andExpect(status().isNotFound());
        // Chính em mở qua đường của học sinh (cache riêng, không immutable công khai).
        mvc.perform(get("/api/student/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("private")));
        mvc.perform(get("/api/student/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isNotFound());
    }

    /** Media trả StreamingResponseBody: MockMvc ghi body ở thread khác, phải chờ ghi xong trước khi đọc content (runner CI chậm hay thấy body rỗng). */
    private static org.springframework.test.web.servlet.ResultActions awaitBody(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        org.springframework.test.web.servlet.MvcResult result = actions.andReturn();
        if (result.getRequest().isAsyncStarted()) {
            result.getAsyncResult(10_000);
        }
        return actions;
    }

    @Test
    void publicReadsAreRateLimitedPerIp() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'workshop.public_reads_per_minute'");
        try {
            for (int i = 0; i < 2; i++) {
                mvc.perform(get("/api/public/apps/" + "1".repeat(32)).header("X-Forwarded-Host", host("a"))).andExpect(status().isNotFound());
            }
            mvc.perform(get("/api/public/apps/" + "1".repeat(32)).header("X-Forwarded-Host", host("a"))).andExpect(status().isTooManyRequests());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'workshop.public_reads_per_minute'");
        }
    }

    @Test
    void mediaReadsHaveTheirOwnHigherBucketSoLoadingOneAppDoesNotUseUpTheOpenBudget() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'workshop.link_publish_enabled'");
        String withImage = DESIGN.replace("]}", ",{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{\"Picture\":\"" + mediaIn + "\"}}]}");
        save(anna, 0, withImage, CLICK);
        Cookie[] withParent = {anna.access(), anna.device(), unlocked(anna)};
        String token = body(publish(anna, "a", "LINK", "Có ảnh", "star", withParent).andExpect(status().isOk())).get("token").asText();
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'workshop.public_reads_per_minute'");
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());
        }
        mvc.perform(get("/api/public/apps/" + token).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'workshop.public_media_reads_per_minute'");
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a"))).andExpect(status().isOk());
        }
        mvc.perform(get("/api/public/apps/" + token + "/media/" + mediaIn).header("X-Forwarded-Host", host("a"))).andExpect(status().isTooManyRequests());
    }

    @Test
    void teachersListAppsWithNicknamesOnlyAndOnlyTheOwnerTakesOneDownWithAnAuditLine() throws Exception {
        save(anna, 0, DESIGN, CLICK);
        String token = body(publish(anna, "a", "SELF", "Cho thầy cô", "book").andExpect(status().isOk())).get("token").asText();
        UUID id = jdbc.queryForObject("SELECT id FROM app_publications", UUID.class);
        String list = mvc.perform(get("/api/admin/app-publications").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Cho thầy cô")).andExpect(jsonPath("$[0].activityId").value(app.toString())).andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain(token).doesNotContain("design").doesNotContain("email");
        // Trung tâm khác không thấy và không gỡ được.
        mvc.perform(get("/api/admin/app-publications").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete("/api/admin/app-publications/" + id).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB)).andExpect(status().isNotFound());
        // Giáo viên thường không gỡ được; chủ trung tâm gỡ được và có nhật ký.
        mvc.perform(delete("/api/admin/app-publications/" + id).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/app-publications/" + id).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'workshop.app_takedown' AND center_id = ?", Long.class, centerA)).isEqualTo(1);
        open(anna, "a", token).andExpect(status().isNotFound());
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private String pubUrl() {
        return "/api/student/courses/" + course + "/activities/" + app + "/publication";
    }

    /** Một media của trung tâm A: dòng ở DB và file ở bucket riêng tư (nội dung "PNG-<nhãn>" để đối chiếu byte). */
    private UUID media(UUID staff, String contentType, String label) {
        UUID id = UUID.randomUUID();
        String key = "media/" + centerA + "/" + label + ".png";
        byte[] bytes = ("PNG-" + label).getBytes(StandardCharsets.UTF_8);
        storage.putPrivate(key, new ByteArrayInputStream(bytes), bytes.length, contentType);
        jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by) VALUES (?, ?, 'IMAGE', ?, ?, 'a.png', ?, ?)", id, centerA, contentType, bytes.length, key, staff);
        return id;
    }

    private ResultActions current(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(get(pubUrl()).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions open(StudentFixtures.Browser by, String suffix, String token) throws Exception {
        return mvc.perform(get("/api/student/apps/" + token).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions publish(StudentFixtures.Browser by, String suffix, String visibility, String name, String icon) throws Exception {
        return publish(by, suffix, visibility, name, icon, by.cookies());
    }

    private ResultActions publish(StudentFixtures.Browser by, String suffix, String visibility, String name, String icon, Cookie[] cookies) throws Exception {
        // LINK đi đường `/parent/...` như trình duyệt (cookie `moov_pm` chỉ đi kèm request tới /api/student/parent); MockMvc gửi cookie ở mọi đường nên test này chỉ kiểm đường đó có mặt.
        String url = "LINK".equals(visibility) ? pubUrl().replace("/api/student/", "/api/student/parent/") : pubUrl();
        return mvc.perform(put(url).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(cookies).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("visibility", visibility, "name", name, "icon", icon))));
    }

    private void save(StudentFixtures.Browser by, int version, String design, String blocks) throws Exception {
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + ",\"design\":" + design + ",\"blocks\":" + blocks + "}")).andExpect(status().isOk());
    }

    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }

    private ResultActions staff(String suffix, Cookie owner, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
