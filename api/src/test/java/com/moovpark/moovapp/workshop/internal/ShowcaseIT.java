package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.storage.FileStorage;
import com.moovpark.moovapp.testsupport.JrFixtures;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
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
 * Phòng trưng bày (G1): gửi bản chụp APP, STAGE, JR (độc lập với dự án sau đó, gửi lại về chờ duyệt, trần, quét chữ), danh sách chỉ mục đã duyệt của đúng trung tâm với biệt danh, phát dự án và file
 * với header an toàn, giáo viên duyệt, ẩn, xoá (nhật ký), công tắc khẩn, cảm xúc (một em một cảm xúc, bộ đếm khớp), báo cáo (một lần, tự ẩn khi đủ ngưỡng), và janitor dọn file của mục đã xoá.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShowcaseIT {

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
    @Autowired
    StageFileJanitor janitor;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    Cookie teacherA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    StudentFixtures.Browser dan;
    StudentFixtures.Browser eli;
    UUID course;
    UUID courseB;
    UUID app;
    UUID stage;
    UUID jr;
    UUID mediaIn;
    UUID mediaOut;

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
        UUID t = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, t, "TEACHER", "ACTIVE");
        teacherA = fixtures.login("teacher-a@example.com");
        UUID b = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);
        dan = students.login("student3@example.com", null);
        eli = students.login("student4@example.com", null);

        mediaIn = media(a, "show-in");
        mediaOut = media(a, "show-out");
        course = UUID.fromString(body(staff("a", ownerA, post("/api/admin/courses"), Map.of("title", "Trưng bày")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff("a", ownerA, post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        String appContent = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app.\"}],\"design\":" + DESIGN + ",\"blocks\":[],\"rubric\":{\"requiredComponents\":[],\"requiredEvents\":[],\"minBlocks\":0},"
                + "\"imageMediaIds\":[\"" + mediaIn + "\",\"" + mediaOut + "\"],\"audioMediaIds\":[],\"explanation\":\"EXPL-secret\"}";
        String stageContent = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo đi.\"}],\"rubric\":{\"requiredSprites\":[],\"requiredOpcodes\":[],\"requiredEvents\":[],\"minBlocks\":0},\"explanation\":\"EXPL-STAGE-secret\"}";
        String jrContent = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo đi.\"}],\"rubric\":{\"minSprites\":0,\"minPages\":0,\"requiredOpcodes\":[],\"minBlocks\":0},\"explanation\":\"EXPL-JR-secret\"}";
        app = activity(module, "APP_BUILDER", "App có nút", appContent);
        stage = activity(module, "BLOCK_STAGE", "Mèo đi bộ", stageContent);
        jr = activity(module, "BLOCK_JR", "Mèo đi bộ bé", jrContent);
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        courseB = UUID.fromString(body(staff("b", ownerB, post("/api/admin/courses"), Map.of("title", "Khoá của B")).andExpect(status().isCreated())).get("id").asText());
        for (StudentFixtures.Browser student : new StudentFixtures.Browser[]{anna, bea, dan}) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, course);
        }
        // Em "bea" cũng học ở trung tâm B (để thử phòng trưng bày của B không lẫn với A).
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", bea.studentId(), centerB, courseB);
        jdbc.update("DELETE FROM rate_limits");
        setting("showcase.enabled", "true");
    }

    @AfterEach
    void cleanUp() {
        setting("showcase.enabled", "false");
        setting("showcase.max_items_per_student", "10");
        setting("showcase.submits_per_hour", "10");
        setting("showcase.reactions_per_minute", "60");
        setting("showcase.reports_per_hour", "20");
        setting("showcase.report_hide_threshold", "3");
        setting("showcase.page_size_max", "50");
        setting("showcase.free_projects_max", "10");
        setting("showcase.remixes_per_hour", "20");
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Gửi: bản chụp ─────────────────────────────────────────────────────────

    @Test
    void submittingTakesASnapshotOfAppStageAndJrThatLaterEditsDoNotChange() throws Exception {
        // APP: thiết kế và khối được chụp.
        saveApp(anna, 0, DESIGN, CLICK);
        UUID appItem = submitOk(anna, app, "App của An");
        assertThat(jdbc.queryForObject("SELECT status FROM showcase_items WHERE id = ?", String.class, appItem)).isEqualTo("PENDING");
        // Em sửa tiếp dự án: mục đã gửi không đổi.
        saveApp(anna, 1, DESIGN.replace("\"Bấm\"", "\"Đã sửa\""), CLICK);
        approve(appItem, ownerA).andExpect(status().isNoContent());
        run(bea, appItem).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("App của An")).andExpect(jsonPath("$.design.components[0].props.Text").value("Bấm"))
                .andExpect(jsonPath("$.blocks[0].component").value("Button1")).andExpect(jsonPath("$.visibility").value("SHOWCASE"));
        assertThat(jdbc.queryForObject("SELECT kind FROM showcase_items WHERE id = ?", String.class, appItem)).isEqualTo("APP");
        assertThat(jdbc.queryForObject("SELECT file_key IS NULL FROM showcase_items WHERE id = ?", Boolean.class, appItem)).isTrue();

        // STAGE: file được sao sang key MỚI ở bucket riêng tư; lưu tiếp không đổi bản sao.
        byte[] first = Sb3Fixtures.project(List.of("Mèo"), Map.of("event_whenflagclicked", 1));
        saveStage(anna, 0, first).andExpect(status().isOk());
        UUID stageItem = submitOk(anna, stage, "Mèo đi bộ");
        String stageKey = jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, stageItem);
        assertThat(stageKey).matches("centers/" + centerA + "/showcase/[0-9a-f-]{36}\\.sb3");
        assertThat(stageKey).isNotEqualTo(jdbc.queryForObject("SELECT storage_key FROM stage_projects WHERE student_id = ?", String.class, anna.studentId()));
        saveStage(anna, 1, Sb3Fixtures.project(List.of("Mèo", "Chó"), Map.of("event_whenflagclicked", 2))).andExpect(status().isOk());
        approve(stageItem, ownerA).andExpect(status().isNoContent());
        mvc.perform(get(s("/items/" + stageItem + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(content().bytes(first));

        // JR: cùng khuôn.
        byte[] jrFirst = JrFixtures.project(List.of("Mèo"), Map.of("onflag", 1));
        saveJr(anna, 0, jrFirst).andExpect(status().isOk());
        UUID jrItem = submitOk(anna, jr, "Mèo bé");
        assertThat(jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, jrItem)).matches("centers/" + centerA + "/showcase/[0-9a-f-]{36}\\.json");
        saveJr(anna, 1, JrFixtures.project(List.of("Mèo", "Chó"), Map.of("onflag", 2))).andExpect(status().isOk());
        approve(jrItem, ownerA).andExpect(status().isNoContent());
        mvc.perform(get(s("/items/" + jrItem + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(content().bytes(jrFirst));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isEqualTo(3);
    }

    @Test
    void onlyASavedProjectOfARealActivityCanBeSubmitted() throws Exception {
        for (UUID activity : new UUID[]{app, stage, jr}) {
            submit(anna, activity, "Chưa lưu").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_NOT_SAVED"));
        }
        submit(anna, UUID.randomUUID(), "Bài lạ").andExpect(status().isNotFound());
        // Khoá em không học: không gửi được (404 như chưa có khoá).
        mvc.perform(post(s("/items")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(eli.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("courseId", course, "activityId", app, "title", "x")))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isZero();
    }

    @Test
    void submittableListsTheProjectActivitiesOfActiveCoursesWithoutClaimingTheLearningDevice() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        jdbc.update("UPDATE students SET active_device_id = NULL");
        mvc.perform(get(s("/submittable")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[?(@.kind == 'APP')].saved").value(true))
                .andExpect(jsonPath("$[?(@.kind == 'STAGE')].saved").value(true))
                .andExpect(jsonPath("$[?(@.kind == 'JR')].saved").value(false))
                .andExpect(jsonPath("$[?(@.kind == 'APP')].activityId").value(app.toString()))
                .andExpect(jsonPath("$[?(@.kind == 'APP')].title").value("App có nút"))
                .andExpect(jsonPath("$[0].courseTitle").value("Trưng bày"));
        // Không giành chỗ "máy đang học" (khác với /api/student/courses).
        assertThat(jdbc.queryForObject("SELECT active_device_id FROM students WHERE id = ?", UUID.class, anna.studentId())).isNull();
        // Em khác chưa lưu gì: đủ ba bài nhưng chưa lưu; em chưa có khoá thì bị từ chối như phần còn lại của phòng; bài của khoá khác không lẫn.
        mvc.perform(get(s("/submittable")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.saved == true)]").isEmpty());
        mvc.perform(get(s("/submittable")).header("X-Forwarded-Host", host("a")).cookie(eli.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        mvc.perform(get(s("/submittable")).header("X-Forwarded-Host", host("b")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        setting("showcase.enabled", "false");
        mvc.perform(get(s("/submittable")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
    }

    @Test
    void textInTheProjectAndInTheTitleCannotCarryContactDetails() throws Exception {
        saveApp(anna, 0, DESIGN.replace("\"Bấm\"", "\"Gọi 0912 345 678\""), CLICK);
        submit(anna, app, "App ổn").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_TEXT_NOT_ALLOWED"));
        saveApp(anna, 1, DESIGN, CLICK.replace("đã bấm", "mail me@example.com"));
        submit(anna, app, "App ổn").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("APP_TEXT_NOT_ALLOWED"));
        saveApp(anna, 2, DESIGN, CLICK);
        for (String title : new String[]{"", "   ", "x".repeat(41), "Zalo 0912345678", "xem bit.ly/abc", "an@example.com"}) {
            submit(anna, app, title).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SHOWCASE_TITLE_INVALID"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isZero();
        submit(anna, app, "x".repeat(40)).andExpect(status().isOk());
    }

    @Test
    void resubmittingReplacesTheSnapshotAndAsksTheTeacherAgain() throws Exception {
        byte[] first = Sb3Fixtures.project(List.of("Mèo"), Map.of());
        saveStage(anna, 0, first).andExpect(status().isOk());
        UUID item = submitOk(anna, stage, "Lần một");
        String firstKey = jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, item);
        approve(item, teacherA).andExpect(status().isNoContent());
        react(bea, item, "LOVE").andExpect(status().isNoContent());
        react(dan, item, "WOW").andExpect(status().isNoContent());
        report(bea, item, "OTHER").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT like_count FROM showcase_items WHERE id = ?", Integer.class, item)).isEqualTo(2);

        saveStage(anna, 1, Sb3Fixtures.project(List.of("Mèo", "Chó"), Map.of())).andExpect(status().isOk());
        UUID again = submitOk(anna, stage, "Lần hai");
        assertThat(again).isEqualTo(item);
        Map<String, Object> row = jdbc.queryForMap("SELECT status, hidden_reason, approved_by, approved_at, source_version, like_count, report_count, title, file_key FROM showcase_items WHERE id = ?", item);
        assertThat(row).containsEntry("status", "PENDING").containsEntry("source_version", 2).containsEntry("like_count", 0).containsEntry("report_count", 0).containsEntry("title", "Lần hai");
        assertThat(row.get("approved_by")).isNull();
        assertThat(row.get("approved_at")).isNull();
        assertThat(row.get("file_key")).isNotEqualTo(firstKey);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_reactions", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_reports", Long.class)).isZero();
        // Bạn không thấy mục chờ duyệt; giáo viên duyệt lại thì thấy.
        view(bea, item).andExpect(status().isNotFound());
        approve(item, teacherA).andExpect(status().isNoContent());
        view(bea, item).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Lần hai")).andExpect(jsonPath("$.likeCount").value(0));
        // File cũ vào danh sách dọn (chưa tới hạn), file mới thì không; vẫn chỉ MỘT mục.
        assertThat(jdbc.queryForObject("SELECT delete_after > now() FROM stage_file_trash WHERE storage_key = ?", Boolean.class, firstKey)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ?", Long.class, row.get("file_key"))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isEqualTo(1);
    }

    @Test
    void anEmCannotHoldMoreThanTheCapAndResubmittingDoesNotCountButTheHourlyRateIsLimited() throws Exception {
        setting("showcase.max_items_per_student", "2");
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        saveJr(anna, 0, JrFixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        submit(anna, app, "Một").andExpect(status().isOk());
        submit(anna, stage, "Hai").andExpect(status().isOk());
        long trash = jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class);
        submit(anna, jr, "Ba").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("SHOWCASE_LIMIT"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isEqualTo(trash);
        // Gửi lại bài đã có không tốn thêm chỗ; xoá một mục thì có chỗ cho bài mới.
        submit(anna, app, "Một lần nữa").andExpect(status().isOk());
        UUID stageItem = jdbc.queryForObject("SELECT id FROM showcase_items WHERE activity_id = ?", UUID.class, stage);
        remove(anna, stageItem).andExpect(status().isNoContent());
        submit(anna, jr, "Ba").andExpect(status().isOk());
        // Hạn mức mỗi giờ.
        jdbc.update("DELETE FROM rate_limits");
        setting("showcase.submits_per_hour", "1");
        submit(anna, app, "A").andExpect(status().isOk());
        submit(anna, app, "B").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    // ── Xem ───────────────────────────────────────────────────────────────────

    @Test
    void theListShowsOnlyApprovedItemsOfThisCenterWithNicknamesAndNothingPersonal() throws Exception {
        nickname(anna, centerA, "Anna", false);
        nickname(dan, centerA, "Danny", true); // đã ẩn khỏi bảng xếp hạng: không hiện biệt danh ở đây
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        saveApp(dan, 0, DESIGN, CLICK);
        saveApp(bea, 0, DESIGN, CLICK);
        UUID approved = submitOk(anna, app, "Đã duyệt");
        UUID pending = submitOk(anna, stage, "Chờ duyệt");
        UUID danItem = submitOk(dan, app, "Của Dan");
        UUID beaItem = submitOk(bea, app, "Của Bea");
        approve(approved, teacherA).andExpect(status().isNoContent());
        approve(danItem, teacherA).andExpect(status().isNoContent());
        approve(beaItem, teacherA).andExpect(status().isNoContent());

        String list = mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("a")).cookie(eli.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain("Anna");
        list = mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[?(@.id == '" + approved + "')].author").value("Anna")).andExpect(jsonPath("$.items[?(@.id == '" + danItem + "')].author").value(ShowcaseService.NEUTRAL_AUTHOR))
                .andExpect(jsonPath("$.items[?(@.id == '" + beaItem + "')].author").value(ShowcaseService.NEUTRAL_AUTHOR)).andExpect(jsonPath("$.items[?(@.id == '" + beaItem + "')].mine").value(true))
                .andReturn().getResponse().getContentAsString();
        // Không tên thật, id, liên hệ hay bản chụp trong danh sách; mục chờ duyệt của bạn không có mặt.
        assertThat(list).doesNotContain(pending.toString()).doesNotContain("student1@example.com").doesNotContain("student2@example.com").doesNotContain("Danny")
                .doesNotContain(anna.studentId().toString()).doesNotContain(bea.studentId().toString()).doesNotContain(dan.studentId().toString())
                .doesNotContain("design").doesNotContain("blocks").doesNotContain("fileKey").doesNotContain("file_key").doesNotContain("studentId").doesNotContain("Button1");
        // Lọc theo loại và phân trang (size bị chặn bởi page_size_max).
        mvc.perform(get(s("/items?kind=STAGE")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(s("/items?kind=APP&page=0&size=2")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.total").value(3));
        mvc.perform(get(s("/items?kind=APP&page=1&size=2")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get(s("/items?kind=NOPE")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SHOWCASE_KIND_INVALID"));
        setting("showcase.page_size_max", "1");
        mvc.perform(get(s("/items?size=500")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(jsonPath("$.size").value(1)).andExpect(jsonPath("$.items.length()").value(1));

        // Cách ly A/B: phòng trưng bày của B (nơi bea cũng học) trống, và id của A là 404 ở host B.
        mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("b")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        view(bea, "b", approved).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        // Mục chờ duyệt của bạn: cùng 404 như id lạ; chủ mục thấy mục của mình (kèm trạng thái).
        view(bea, pending).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        view(bea, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        view(anna, pending).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.mine").value(true));
        mvc.perform(get(s("/items/mine")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.id == '" + pending + "')].status").value("PENDING")).andExpect(jsonPath("$[?(@.id == '" + approved + "')].hidden").value(false));
    }

    @Test
    void appRunAndMediaAndFileRoutesServeOnlyTheSnapshotWithSafeHeaders() throws Exception {
        String withImage = DESIGN.replace("]}", ",{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{\"Picture\":\"" + mediaIn + "\"}}]}");
        saveApp(anna, 0, withImage, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID appItem = submitOk(anna, app, "Có ảnh");
        UUID stageItem = submitOk(anna, stage, "Sân khấu");
        assertThat(jdbc.queryForObject("SELECT asset_ids::text FROM showcase_items WHERE id = ?", String.class, appItem)).isEqualTo("{" + mediaIn + "}");
        approve(appItem, teacherA).andExpect(status().isNoContent());
        approve(stageItem, teacherA).andExpect(status().isNoContent());

        String run = run(bea, appItem).andExpect(status().isOk()).andExpect(jsonPath("$.assets.length()").value(1)).andExpect(jsonPath("$.assets[0].kind").value("IMAGE"))
                .andExpect(jsonPath("$.assets[0].url").value("/api/student/showcase/items/" + appItem + "/media/" + mediaIn)).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn().getResponse().getContentAsString();
        assertThat(run).doesNotContain("signature").doesNotContain("show-in").doesNotContain(anna.studentId().toString());
        awaitBody(mvc.perform(get(s("/items/" + appItem + "/media/" + mediaIn)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies()))).andExpect(status().isOk())
                .andExpect(content().bytes("PNG-show-in".getBytes(StandardCharsets.UTF_8))).andExpect(header().string("Content-Type", "image/png")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'")).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("private")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=300")));
        // Media không nằm trong bản chụp, id lạ, host khác: 404.
        mvc.perform(get(s("/items/" + appItem + "/media/" + mediaOut)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isNotFound());
        mvc.perform(get(s("/items/" + appItem + "/media/" + UUID.randomUUID())).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isNotFound());
        mvc.perform(get(s("/items/" + appItem + "/media/" + mediaIn)).header("X-Forwarded-Host", host("b")).cookie(bea.cookies())).andExpect(status().isNotFound());
        run(bea, "b", appItem).andExpect(status().isNotFound());

        // File STAGE: octet-stream, nosniff, sandbox, no-store, tên do server đặt.
        mvc.perform(get(s("/items/" + stageItem + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff")).andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                .andExpect(header().string("Cache-Control", "private, no-store")).andExpect(header().string("Content-Disposition", "attachment; filename=\"project.sb3\""));
        // Sai loại: run cho STAGE, file cho APP đều 404 (cùng 404 như không có).
        run(bea, stageItem).andExpect(status().isNotFound());
        mvc.perform(get(s("/items/" + appItem + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isNotFound());
    }

    // ── Giáo viên ─────────────────────────────────────────────────────────────

    @Test
    void teachersApproveHideAndDeleteWithAuditAndOnlyInTheirOwnCenter() throws Exception {
        nickname(anna, centerA, "Anna", false);
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID appItem = submitOk(anna, app, "App");
        UUID stageItem = submitOk(anna, stage, "Sân khấu");
        String list = mvc.perform(get("/api/admin/showcase").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].nickname").value("Anna")).andExpect(jsonPath("$.items[0].status").value("PENDING")).andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain("student1@example.com").doesNotContain("design").doesNotContain("file_key").doesNotContain(anna.studentId().toString());
        mvc.perform(get("/api/admin/showcase?status=APPROVED").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/showcase?status=ALL").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/admin/showcase?status=NOPE").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isBadRequest());

        // Xem trước để duyệt (mọi trạng thái, kể cả đang chờ), với URL media của đường admin.
        mvc.perform(get("/api/admin/showcase/" + appItem + "/run").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk()).andExpect(jsonPath("$.design.components[0].id").value("Button1"));
        mvc.perform(get("/api/admin/showcase/" + stageItem + "/file").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff"));

        // Duyệt: một lần có nhật ký, lần hai không làm gì.
        approve(appItem, teacherA).andExpect(status().isNoContent());
        approve(appItem, teacherA).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'workshop.showcase_approve' AND center_id = ? AND target_id = ?", Long.class, centerA, appItem.toString())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT approved_by IS NOT NULL AND approved_at IS NOT NULL FROM showcase_items WHERE id = ?", Boolean.class, appItem)).isTrue();
        view(bea, appItem).andExpect(status().isOk());

        // Ẩn: bạn không thấy nữa, em thấy mục của mình bị ẩn (không biết ai báo hay vì sao); duyệt lại thì hiện.
        mvc.perform(post("/api/admin/showcase/" + appItem + "/hide").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isNoContent());
        mvc.perform(post("/api/admin/showcase/" + appItem + "/hide").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForMap("SELECT status, hidden_reason FROM showcase_items WHERE id = ?", appItem)).containsEntry("status", "HIDDEN").containsEntry("hidden_reason", "TEACHER");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'workshop.showcase_hide' AND target_id = ?", Long.class, appItem.toString())).isEqualTo(1);
        view(bea, appItem).andExpect(status().isNotFound());
        run(bea, appItem).andExpect(status().isNotFound());
        mvc.perform(get(s("/items/mine")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(jsonPath("$[?(@.id == '" + appItem + "')].hidden").value(true)).andExpect(jsonPath("$[?(@.id == '" + appItem + "')].status").value("HIDDEN"));
        approve(appItem, teacherA).andExpect(status().isNoContent());
        view(bea, appItem).andExpect(status().isOk());

        // Trung tâm khác: mọi thao tác trên id của A là 404, danh sách của B trống, A không đổi.
        for (String path : new String[]{"/approve", "/hide"}) {
            mvc.perform(post("/api/admin/showcase/" + stageItem + path).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        }
        mvc.perform(delete("/api/admin/showcase/" + stageItem).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/showcase/" + appItem + "/run").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/showcase/" + stageItem + "/file").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/showcase?status=ALL").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(jsonPath("$.total").value(0));
        assertThat(jdbc.queryForObject("SELECT status FROM showcase_items WHERE id = ?", String.class, stageItem)).isEqualTo("PENDING");

        // Xoá: file STAGE vào bảng dọn nhờ trigger, có nhật ký; học sinh không vào được đường admin.
        String key = jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, stageItem);
        mvc.perform(delete("/api/admin/showcase/" + stageItem).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().is4xxClientError());
        mvc.perform(delete("/api/admin/showcase/" + stageItem).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'workshop.showcase_delete' AND center_id = ?", Long.class, centerA)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ? AND delete_after <= now()", Long.class, key)).isEqualTo(1);
        mvc.perform(delete("/api/admin/showcase/" + stageItem).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isNotFound());
    }

    @Test
    void theKillSwitchStopsServingEverythingExceptOwnDeleteAndTeacherModeration() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID appItem = submitOk(anna, app, "App");
        UUID stageItem = submitOk(anna, stage, "Sân khấu");
        approve(appItem, teacherA).andExpect(status().isNoContent());
        approve(stageItem, teacherA).andExpect(status().isNoContent());
        react(bea, appItem, "LIKE").andExpect(status().isNoContent());

        setting("showcase.enabled", "false");
        mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        mvc.perform(get(s("/items/mine")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        view(bea, appItem).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        view(anna, appItem).andExpect(status().isForbidden());
        run(bea, appItem).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        mvc.perform(get(s("/items/" + appItem + "/media/" + mediaIn)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden());
        mvc.perform(get(s("/items/" + stageItem + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        react(bea, appItem, "WOW").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        mvc.perform(delete(s("/items/" + appItem + "/reaction")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())).andExpect(status().isForbidden());
        report(dan, appItem, "OTHER").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        submit(anna, app, "Lại").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        // Giáo viên: xem hàng chờ, ẩn, xoá vẫn được; duyệt và xem trước thì không.
        mvc.perform(get("/api/admin/showcase?status=ALL").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        approve(appItem, teacherA).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        mvc.perform(get("/api/admin/showcase/" + appItem + "/run").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/showcase/" + stageItem + "/file").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/showcase/" + appItem + "/hide").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/admin/showcase/" + stageItem).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isNoContent());
        // Em xoá mục của mình: luôn được.
        remove(anna, appItem).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isZero();
        // Bật lại: không có gì còn sống ngoài những gì đã xoá.
        setting("showcase.enabled", "true");
        mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void anExpiredEnrollmentClosesTheRoomButNotTheEmsOwnDelete() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        UUID item = submitOk(anna, app, "App");
        approve(item, teacherA).andExpect(status().isNoContent());
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour' WHERE student_id = ?", anna.studentId());
        mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        submit(anna, app, "Lại").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        remove(anna, item).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isZero();
        // Xoá mục của bạn: 204 như xoá mục không có, và mục vẫn còn.
        saveApp(bea, 0, DESIGN, CLICK);
        UUID beaItem = submitOk(bea, app, "Của Bea");
        remove(dan, beaItem).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isEqualTo(1);
    }

    // ── Cảm xúc và báo cáo ────────────────────────────────────────────────────

    @Test
    void oneReactionPerStudentCanBeChangedOrRemovedAndTheCountStaysConsistent() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        UUID item = submitOk(anna, app, "App");
        // Chưa duyệt: bạn không thả được (404); chủ mục thì 403.
        react(bea, item, "LIKE").andExpect(status().isNotFound());
        approve(item, teacherA).andExpect(status().isNoContent());
        react(anna, item, "LIKE").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OWN_ITEM"));
        for (String bad : new String[]{"like", "FIRE", "👍", "", "LIKE LOVE"}) {
            react(bea, item, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SHOWCASE_EMOJI_INVALID"));
        }
        react(bea, UUID.randomUUID(), "LIKE").andExpect(status().isNotFound());
        react(bea, item, "LIKE").andExpect(status().isNoContent());
        react(bea, item, "LIKE").andExpect(status().isNoContent());
        assertThat(count(item)).containsExactly(1, 1);
        react(dan, item, "CLAP").andExpect(status().isNoContent());
        // Đổi cảm xúc không đổi số.
        react(bea, item, "STAR").andExpect(status().isNoContent());
        assertThat(count(item)).containsExactly(2, 2);
        assertThat(jdbc.queryForObject("SELECT emoji FROM showcase_reactions WHERE student_id = ?", String.class, bea.studentId())).isEqualTo("STAR");
        view(bea, item).andExpect(jsonPath("$.likeCount").value(2)).andExpect(jsonPath("$.myReaction").value("STAR"));
        view(dan, item).andExpect(jsonPath("$.myReaction").value("CLAP"));
        mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(jsonPath("$.items[0].myReaction").value("STAR")).andExpect(jsonPath("$.items[0].likeCount").value(2));
        // Bỏ cảm xúc (hai lần cũng được).
        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(s("/items/" + item + "/reaction")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())).andExpect(status().isNoContent());
        }
        assertThat(count(item)).containsExactly(1, 1);
        view(bea, item).andExpect(jsonPath("$.myReaction").doesNotExist());
        // Xoá dòng bằng đường nào (kể cả xoá học sinh dây chuyền) cũng giữ số khớp.
        jdbc.update("DELETE FROM showcase_reactions WHERE student_id = ?", dan.studentId());
        assertThat(count(item)).containsExactly(0, 0);
        // Mục bị ẩn: bạn không thả được.
        hide(item).andExpect(status().isNoContent());
        react(bea, item, "LIKE").andExpect(status().isNotFound());
        // Hạn mức mỗi phút.
        approve(item, teacherA).andExpect(status().isNoContent());
        jdbc.update("DELETE FROM rate_limits");
        setting("showcase.reactions_per_minute", "2");
        react(bea, item, "LIKE").andExpect(status().isNoContent());
        react(bea, item, "WOW").andExpect(status().isNoContent());
        react(bea, item, "LOVE").andExpect(status().isTooManyRequests());
    }

    @Test
    void reportsCountOncePerStudentAndTheThresholdHidesTheItemUntilATeacherLooks() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        saveApp(bea, 0, DESIGN, CLICK);
        UUID item = submitOk(anna, app, "App");
        UUID other = submitOk(bea, app, "Của Bea");
        approve(item, teacherA).andExpect(status().isNoContent());
        approve(other, teacherA).andExpect(status().isNoContent());
        report(anna, item, "OTHER").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OWN_ITEM"));
        report(bea, item, "NOPE").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SHOWCASE_REASON_INVALID"));
        report(bea, UUID.randomUUID(), "OTHER").andExpect(status().isNotFound());
        // Một em báo nhiều lần chỉ tính một.
        report(bea, item, "CONTACT").andExpect(status().isNoContent());
        report(bea, item, "COPY").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_reports WHERE item_id = ?", Long.class, item)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT reason FROM showcase_reports WHERE item_id = ?", String.class, item)).isEqualTo("CONTACT");
        assertThat(jdbc.queryForObject("SELECT report_count FROM showcase_items WHERE id = ?", Integer.class, item)).isEqualTo(1);
        report(dan, item, "UNKIND").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM showcase_items WHERE id = ?", String.class, item)).isEqualTo("APPROVED");
        // Em thứ ba (đủ ngưỡng 3): tự ẩn.
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", eli.studentId(), centerA, course);
        report(eli, item, "OTHER").andExpect(status().isNoContent());
        assertThat(jdbc.queryForMap("SELECT status, hidden_reason, report_count FROM showcase_items WHERE id = ?", item)).containsEntry("status", "HIDDEN").containsEntry("hidden_reason", "REPORTED").containsEntry("report_count", 3);
        view(bea, item).andExpect(status().isNotFound());
        view(anna, item).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HIDDEN"));
        // Em không bao giờ thấy ai đã báo cáo (và số báo cáo không nằm trong phản hồi của học sinh).
        String mine = mvc.perform(get(s("/items/mine")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andReturn().getResponse().getContentAsString();
        assertThat(mine).doesNotContain("report").doesNotContain("REPORTED").doesNotContain(bea.studentId().toString());
        // Giáo viên thấy số báo cáo và lý do; duyệt lại thì xoá báo cáo (em báo lại được).
        mvc.perform(get("/api/admin/showcase?status=HIDDEN").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(jsonPath("$.items[0].reportCount").value(3)).andExpect(jsonPath("$.items[0].hiddenReason").value("REPORTED"));
        approve(item, teacherA).andExpect(status().isNoContent());
        assertThat(jdbc.queryForMap("SELECT status, hidden_reason, report_count FROM showcase_items WHERE id = ?", item)).containsEntry("status", "APPROVED").containsEntry("report_count", 0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_reports", Long.class)).isZero();
        // Hạn mức mỗi giờ.
        jdbc.update("DELETE FROM rate_limits");
        setting("showcase.reports_per_hour", "1");
        report(dan, item, "OTHER").andExpect(status().isNoContent());
        report(dan, other, "OTHER").andExpect(status().isTooManyRequests());
    }

    // ── Xoá và janitor ────────────────────────────────────────────────────────

    @Test
    void deletingAnItemByAnyMeansLeavesItsFileToTheJanitor() throws Exception {
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        saveJr(anna, 0, JrFixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID stageItem = submitOk(anna, stage, "Sân khấu");
        UUID jrItem = submitOk(anna, jr, "Bé");
        String stageKey = jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, stageItem);
        String jrKey = jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, jrItem);
        assertThat(storage.openPrivate(stageKey)).isPresent().get().satisfies(this::close);
        // Dấu "có thể mồ côi" 1 ngày được bỏ khi dòng đã commit; key đang có chủ thì janitor không xoá dù dấu tới hạn.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key IN (?, ?)", Long.class, stageKey, jrKey)).isZero();
        jdbc.update("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (?, now() - interval '1 minute')", stageKey);
        assertThat(janitor.runOnce()).isZero();
        assertThat(storage.openPrivate(stageKey)).isPresent().get().satisfies(this::close);
        // Em xoá mục STAGE bằng endpoint: file vào bảng dọn ngay và janitor xoá.
        remove(anna, stageItem).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ? AND delete_after <= now()", Long.class, stageKey)).isEqualTo(1);
        // Mục JR xoá tay (như CASCADE khi xoá học sinh hay trung tâm): trigger đặt dấu như nhau.
        jdbc.update("DELETE FROM showcase_items WHERE student_id = ?", anna.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM showcase_items", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ?", Long.class, jrKey)).isEqualTo(1);
        assertThat(janitor.runOnce()).isEqualTo(2);
        assertThat(storage.openPrivate(stageKey)).isEmpty();
        assertThat(storage.openPrivate(jrKey)).isEmpty();
        // File dự án gốc của em (stage_projects) không bị đụng.
        String source = jdbc.queryForObject("SELECT storage_key FROM stage_projects WHERE student_id = ?", String.class, anna.studentId());
        assertThat(storage.openPrivate(source)).isPresent().get().satisfies(this::close);
    }

    // ── Remix (G3) ────────────────────────────────────────────────────────────

    @Test
    void remixCopiesAnApprovedItemIntoAFreeProjectThatIsNotGradedAndSurvivesTheSource() throws Exception {
        nickname(anna, centerA, "Anna", false);
        String withImage = DESIGN.replace("]}", ",{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{\"Picture\":\"" + mediaIn + "\"}}]}");
        saveApp(anna, 0, withImage, CLICK);
        byte[] stageBytes = Sb3Fixtures.project(List.of("Mèo"), Map.of("event_whenflagclicked", 1));
        saveStage(anna, 0, stageBytes).andExpect(status().isOk());
        UUID appItem = submitOk(anna, app, "App của An");
        UUID stageItem = submitOk(anna, stage, "Mèo đi bộ");
        for (UUID item : new UUID[]{appItem, stageItem}) {
            approve(item, teacherA).andExpect(status().isNoContent());
        }
        List<Long> learning = learningRows();

        // APP: bản sao nằm trong dòng, nhãn tác giả là biệt danh, không có id học sinh hay tên thật.
        String created = remix(bea, appItem).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("APP")).andExpect(jsonPath("$.title").value("App của An"))
                .andExpect(jsonPath("$.sourceAuthor").value("Anna")).andExpect(jsonPath("$.sourceItemId").value(appItem.toString())).andReturn().getResponse().getContentAsString();
        assertThat(created).doesNotContain(anna.studentId().toString()).doesNotContain(bea.studentId().toString()).doesNotContain("student1@example.com").doesNotContain("design").doesNotContain("fileKey");
        UUID appFree = UUID.fromString(json.readTree(created).get("id").asText());
        // Bạn thấy số remix ở mục; trigger giữ khớp với số dòng.
        view(dan, appItem).andExpect(jsonPath("$.remixCount").value(1));
        mvc.perform(get(s("/items")).header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(jsonPath("$.items[?(@.id == '" + appItem + "')].remixCount").value(1));
        // Sao lần nữa thì trả bản đã có (không thêm dòng, không tăng số).
        assertThat(UUID.fromString(body(remix(bea, appItem).andExpect(status().isOk())).get("id").asText())).isEqualTo(appFree);
        assertThat(remixCount(appItem)).isEqualTo(List.of(1, 1));

        UUID stageFree = UUID.fromString(body(remix(bea, stageItem).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("STAGE"))).get("id").asText());
        UUID danFree = UUID.fromString(body(remix(dan, stageItem).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("STAGE"))).get("id").asText());
        // Chỉ ghi vào free_projects: không lượt làm bài, tiến độ, huy hiệu, điểm tuần hay nhiệm vụ nào.
        assertThat(learningRows()).isEqualTo(learning);

        // Chạy thử APP: dạng AppRunView, media trỏ vào đường của dự án tự do, đúng byte; media ngoài bản chụp là 404.
        freeRun(bea, appFree).andExpect(status().isOk()).andExpect(jsonPath("$.visibility").value("FREE")).andExpect(jsonPath("$.name").value("App của An"))
                .andExpect(jsonPath("$.blocks[0].component").value("Button1")).andExpect(jsonPath("$.assets[0].url").value("/api/student/free-projects/" + appFree + "/media/" + mediaIn))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        // Dự án tự chứa: media được sao sang key của em, nên mất file ở khoá nguồn thì dự án vẫn có hình.
        String mediaKey = jdbc.queryForObject("SELECT storage_key FROM free_project_media WHERE free_project_id = ? AND asset_id = ?", String.class, appFree, mediaIn);
        assertThat(mediaKey).isEqualTo("centers/" + centerA + "/free/" + appFree + "/" + mediaIn);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_project_media WHERE free_project_id = ?", Long.class, appFree)).isEqualTo(1);
        storage.deletePrivate("media/" + centerA + "/show-in.png");
        awaitBody(mvc.perform(get(f("/" + appFree + "/media/" + mediaIn)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies()))).andExpect(status().isOk())
                .andExpect(content().bytes("PNG-show-in".getBytes(StandardCharsets.UTF_8))).andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mvc.perform(get(f("/" + appFree + "/media/" + mediaOut)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isNotFound());

        // STAGE: file ở key MỚI của em (không dùng chung với mục hay dự án gốc), đúng byte, header an toàn.
        String stageKey = jdbc.queryForObject("SELECT file_key FROM free_projects WHERE id = ?", String.class, stageFree);
        assertThat(stageKey).matches("centers/" + centerA + "/free/[0-9a-f-]{36}\\.sb3").isNotEqualTo(jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, stageItem));
        mvc.perform(get(f("/" + stageFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(content().bytes(stageBytes))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'")).andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"project.sb3\""));
        mvc.perform(get(f("/" + danFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(status().isOk()).andExpect(content().bytes(stageBytes));
        // Sai loại: run cho STAGE, file cho APP là 404.
        freeRun(bea, stageFree).andExpect(status().isNotFound());
        mvc.perform(get(f("/" + appFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isNotFound());
        // Danh sách của em: chỉ của em.
        mvc.perform(get(f("")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get(f("")).header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].kind").value("STAGE")).andExpect(jsonPath("$[0].unavailable").value(false));

        // Tác giả gửi lại (thay bản chụp, về chờ duyệt) hay xoá mục: bản remix của bạn vẫn còn y nguyên, số remix không bị đặt lại.
        saveStage(anna, 1, Sb3Fixtures.project(List.of("Mèo", "Chó"), Map.of())).andExpect(status().isOk());
        submitOk(anna, stage, "Lần hai");
        mvc.perform(get(f("/" + stageFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(content().bytes(stageBytes));
        assertThat(jdbc.queryForObject("SELECT remix_count FROM showcase_items WHERE id = ?", Integer.class, stageItem)).isEqualTo(2);
        remove(anna, appItem).andExpect(status().isNoContent());
        mvc.perform(get(f("/" + appFree)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.sourceItemId").doesNotExist())
                .andExpect(jsonPath("$.sourceAuthor").value(ShowcaseService.NEUTRAL_AUTHOR));
        freeRun(bea, appFree).andExpect(status().isOk());
        // Mục nguồn đang chờ duyệt lại: dự án vẫn còn nhưng không dẫn về mục chưa hiện, và tác giả vẫn là nhãn tra lại lúc đọc.
        mvc.perform(get(f("/" + stageFree)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(jsonPath("$.sourceItemId").doesNotExist()).andExpect(jsonPath("$.sourceAuthor").value("Anna"));

        // Xoá dự án: file vào bảng dọn ngay; janitor chỉ xoá khi hết chủ giữ, và không đụng file của mục hay dự án gốc.
        jdbc.update("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (?, now() - interval '1 minute')", stageKey);
        assertThat(janitor.runOnce()).isZero();
        assertThat(storage.openPrivate(stageKey)).isPresent().get().satisfies(this::close);
        freeRemove(bea, stageFree).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ? AND delete_after <= now()", Long.class, stageKey)).isEqualTo(1);
        assertThat(janitor.runOnce()).isGreaterThanOrEqualTo(1);
        assertThat(storage.openPrivate(stageKey)).isEmpty();
        String itemKey = jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, stageItem);
        assertThat(storage.openPrivate(itemKey)).isPresent().get().satisfies(this::close);
        assertThat(remixCount(stageItem)).isEqualTo(List.of(1, 1));
    }

    @Test
    void remixStaysInsideTheCenterAndTheOwnersFreeProjectsAreReadableOnlyByThem() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID appItem = submitOk(anna, app, "App của An");
        UUID stageItem = submitOk(anna, stage, "Sân khấu");
        approve(appItem, teacherA).andExpect(status().isNoContent());
        approve(stageItem, teacherA).andExpect(status().isNoContent());

        // Em của trung tâm B (bea cũng học ở B) không remix được mục của A ở host B; em không có khoá nào thì bị chặn ở cổng.
        remix(bea, "b", appItem).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        remix(eli, appItem).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects", Long.class)).isZero();

        UUID appFree = UUID.fromString(body(remix(bea, appItem).andExpect(status().isOk())).get("id").asText());
        UUID stageFree = UUID.fromString(body(remix(bea, stageItem).andExpect(status().isOk())).get("id").asText());
        // Bạn cùng trung tâm không đọc, chạy, tải hay xoá được dự án của bea; id lạ cùng một 404.
        for (UUID id : new UUID[]{appFree, stageFree, UUID.randomUUID()}) {
            for (String path : new String[]{"/" + id, "/" + id + "/run", "/" + id + "/file", "/" + id + "/media/" + mediaIn}) {
                mvc.perform(get(f(path)).header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("FREE_PROJECT_NOT_FOUND"));
            }
        }
        freeRemove(dan, appFree).andExpect(status().isNoContent());
        freeRemove(anna, stageFree).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects", Long.class)).isEqualTo(2);
        mvc.perform(get(f("")).header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(f("")).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(jsonPath("$.length()").value(0));
        // Dự án tự do gắn với trung tâm: chính bea ở host B không thấy dự án của mình ở A.
        mvc.perform(get(f("/" + appFree)).header("X-Forwarded-Host", host("b")).cookie(bea.cookies())).andExpect(status().isNotFound());
        mvc.perform(get(f("")).header("X-Forwarded-Host", host("b")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(f("/" + appFree)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk());
    }

    @Test
    void onlyAnApprovedItemOfSomeoneElseCanBeRemixed() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID pending = submitOk(anna, app, "Chờ duyệt");
        UUID item = submitOk(anna, stage, "Sân khấu");
        long trash = jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class);
        // Chờ duyệt, mục không có: cùng một 404 (kể cả với chủ mục: mục chưa hiện không có gì để remix).
        remix(bea, pending).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        remix(bea, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        remix(bea, item).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SHOWCASE_NOT_FOUND"));
        // Đã duyệt rồi bị giáo viên ẩn, hay bị bạn báo cáo đủ ngưỡng: 404.
        approve(item, teacherA).andExpect(status().isNoContent());
        hide(item).andExpect(status().isNoContent());
        remix(bea, item).andExpect(status().isNotFound());
        approve(item, teacherA).andExpect(status().isNoContent());
        setting("showcase.report_hide_threshold", "1");
        report(dan, item, "UNKIND").andExpect(status().isNoContent());
        remix(bea, item).andExpect(status().isNotFound());
        // Mục của chính em: 403 (như thả cảm xúc), dù đã duyệt.
        approve(item, teacherA).andExpect(status().isNoContent());
        remix(anna, item).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OWN_ITEM"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isEqualTo(trash);
        assertThat(jdbc.queryForObject("SELECT remix_count FROM showcase_items WHERE id = ?", Integer.class, item)).isZero();
        remix(bea, item).andExpect(status().isOk());
        // Sân khấu Bé (J2): remix sao file "moov-jr v1" sang key `.json` mới của em, em tải lại đúng nội dung.
        byte[] jrBytes = JrFixtures.project(List.of("Mèo"), Map.of());
        saveJr(anna, 0, jrBytes).andExpect(status().isOk());
        UUID jrItem = submitOk(anna, jr, "Mèo bé");
        approve(jrItem, teacherA).andExpect(status().isNoContent());
        UUID jrFree = UUID.fromString(body(remix(dan, jrItem).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("JR"))).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT file_key FROM free_projects WHERE id = ?", String.class, jrFree)).isEqualTo("centers/" + centerA + "/free/" + jrFree + ".json");
        mvc.perform(get("/api/student/free-projects/" + jrFree + "/file").header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("project.json"))).andExpect(content().bytes(jrBytes));
        assertThat(jdbc.queryForObject("SELECT remix_count FROM showcase_items WHERE id = ?", Integer.class, jrItem)).isEqualTo(1);
    }

    @Test
    void anEmCannotHoldMoreFreeProjectsThanTheCapAndTheHourlyRateIsLimited() throws Exception {
        setting("showcase.free_projects_max", "2");
        saveApp(anna, 0, DESIGN, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        saveApp(dan, 0, DESIGN, CLICK);
        UUID appItem = submitOk(anna, app, "Một");
        UUID stageItem = submitOk(anna, stage, "Hai");
        UUID danItem = submitOk(dan, app, "Ba");
        for (UUID item : new UUID[]{appItem, stageItem, danItem}) {
            approve(item, teacherA).andExpect(status().isNoContent());
        }
        remix(bea, appItem).andExpect(status().isOk());
        remix(bea, stageItem).andExpect(status().isOk());
        long trash = jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class);
        // Đủ trần: 409 và không để lại file mồ côi.
        remix(bea, danItem).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FREE_PROJECT_LIMIT"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash", Long.class)).isEqualTo(trash);
        // Sao lại mục đã có không tốn chỗ; em khác có trần riêng; xoá một dự án thì có chỗ.
        remix(bea, stageItem).andExpect(status().isOk());
        remix(dan, stageItem).andExpect(status().isOk());
        UUID first = jdbc.queryForObject("SELECT id FROM free_projects WHERE student_id = ? AND kind = 'APP'", UUID.class, bea.studentId());
        freeRemove(bea, first).andExpect(status().isNoContent());
        remix(bea, danItem).andExpect(status().isOk());
        // Hạn mức mỗi giờ.
        jdbc.update("DELETE FROM rate_limits");
        setting("showcase.free_projects_max", "10");
        setting("showcase.remixes_per_hour", "1");
        remix(dan, appItem).andExpect(status().isOk());
        remix(dan, stageItem).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void theKillSwitchAndAnExpiredEnrollmentStopFreeProjectsButNotDeletingThem() throws Exception {
        saveApp(anna, 0, DESIGN, CLICK);
        UUID item = submitOk(anna, app, "App của An");
        approve(item, teacherA).andExpect(status().isNoContent());
        UUID free = UUID.fromString(body(remix(bea, item).andExpect(status().isOk())).get("id").asText());
        UUID second = UUID.fromString(body(remix(dan, item).andExpect(status().isOk())).get("id").asText());

        setting("showcase.enabled", "false");
        remix(bea, item).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        mvc.perform(get(f("")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        mvc.perform(get(f("/" + free)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        freeRun(bea, free).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SHOWCASE_OFF"));
        mvc.perform(get(f("/" + free + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden());
        mvc.perform(get(f("/" + free + "/media/" + mediaIn)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden());
        freeRemove(bea, free).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects WHERE id = ?", Long.class, free)).isZero();

        setting("showcase.enabled", "true");
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE student_id = ?", dan.studentId());
        freeRun(dan, second).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        freeRemove(dan, second).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT remix_count FROM showcase_items WHERE id = ?", Integer.class, item)).isZero();
    }

    @Test
    void moderationFollowsTheCopiesHideBlocksThemApproveReopensThemAndTeacherDeleteRemovesThem() throws Exception {
        String withImage = DESIGN.replace("]}", ",{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{\"Picture\":\"" + mediaIn + "\"}}]}");
        saveApp(anna, 0, withImage, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID appItem = submitOk(anna, app, "App của An");
        UUID stageItem = submitOk(anna, stage, "Mèo đi bộ");
        approve(appItem, teacherA).andExpect(status().isNoContent());
        approve(stageItem, teacherA).andExpect(status().isNoContent());
        UUID appFree = UUID.fromString(body(remix(bea, appItem).andExpect(status().isOk()).andExpect(jsonPath("$.unavailable").value(false))).get("id").asText());
        UUID stageFree = UUID.fromString(body(remix(bea, stageItem).andExpect(status().isOk())).get("id").asText());

        // Giáo viên ẩn: nội dung (chạy, media, file) bị từ chối với cùng một mã, dòng vẫn còn để em xoá; duyệt lại thì mở lại.
        hide(appItem).andExpect(status().isNoContent());
        hide(stageItem).andExpect(status().isNoContent());
        for (UUID id : new UUID[]{appFree, stageFree}) {
            mvc.perform(get(f("/" + id)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.unavailable").value(true));
        }
        freeRun(bea, appFree).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FREE_PROJECT_UNAVAILABLE"));
        mvc.perform(get(f("/" + appFree + "/media/" + mediaIn)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FREE_PROJECT_UNAVAILABLE"));
        mvc.perform(get(f("/" + stageFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FREE_PROJECT_UNAVAILABLE"));
        mvc.perform(get(f("")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(jsonPath("$[?(@.unavailable == true)]").value(org.hamcrest.Matchers.hasSize(2)));
        approve(appItem, teacherA).andExpect(status().isNoContent());
        approve(stageItem, teacherA).andExpect(status().isNoContent());
        freeRun(bea, appFree).andExpect(status().isOk());
        awaitBody(mvc.perform(get(f("/" + appFree + "/media/" + mediaIn)).header("X-Forwarded-Host", host("a")).cookie(bea.cookies()))).andExpect(status().isOk());
        mvc.perform(get(f("/" + stageFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk());

        // Đủ báo cáo (tự ẩn) cũng khoá bản sao; duyệt lại thì mở.
        setting("showcase.report_hide_threshold", "1");
        report(dan, stageItem, "UNKIND").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM showcase_items WHERE id = ?", String.class, stageItem)).isEqualTo("HIDDEN");
        mvc.perform(get(f("/" + stageFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isForbidden());
        freeRun(bea, appFree).andExpect(status().isOk());
        approve(stageItem, teacherA).andExpect(status().isNoContent());
        mvc.perform(get(f("/" + stageFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk());

        // Mục bị ẩn rồi tác giả tự xoá, hay gửi lại bản mới được duyệt: bản sao của bản chụp bị ẩn KHÔNG tự mở lại.
        hide(appItem).andExpect(status().isNoContent());
        saveApp(anna, 1, withImage, CLICK);
        submitOk(anna, app, "App bản hai");
        approve(appItem, teacherA).andExpect(status().isNoContent());
        freeRun(bea, appFree).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FREE_PROJECT_UNAVAILABLE"));
        // Em sao lại để lấy bản mới: bản cũ bị ẩn được thay, vẫn một dự án cho mục này.
        UUID again = UUID.fromString(body(remix(bea, appItem).andExpect(status().isOk()).andExpect(jsonPath("$.unavailable").value(false)).andExpect(jsonPath("$.title").value("App bản hai"))).get("id").asText());
        assertThat(again).isNotEqualTo(appFree);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects WHERE student_id = ? AND source_item_id = ?", Long.class, bea.studentId(), appItem)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT source_version FROM free_projects WHERE id = ?", Integer.class, again)).isEqualTo(2);
        freeRun(bea, again).andExpect(status().isOk());
        assertThat(remixCount(appItem)).isEqualTo(List.of(1, 1));
        // Tác giả tự xoá mục đã bị ẩn: bản sao đã bị ẩn ở lại bị ẩn (không có đường mở lại).
        hide(appItem).andExpect(status().isNoContent());
        remove(anna, appItem).andExpect(status().isNoContent());
        freeRun(bea, again).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FREE_PROJECT_UNAVAILABLE"));
        freeRemove(bea, again).andExpect(status().isNoContent());

        // Tác giả tự xoá mục ĐÃ DUYỆT: bản sao của bạn (sao từ tác phẩm đã được duyệt) còn dùng được.
        remove(anna, stageItem).andExpect(status().isNoContent());
        mvc.perform(get(f("/" + stageFree + "/file")).header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isOk());

        // Giáo viên xoá mục: các bản sao bị xoá theo (file vào bảng dọn).
        saveStage(anna, 1, Sb3Fixtures.project(List.of("Mèo", "Chó"), Map.of())).andExpect(status().isOk());
        UUID second = submitOk(anna, stage, "Lần hai");
        approve(second, teacherA).andExpect(status().isNoContent());
        UUID copy = UUID.fromString(body(remix(dan, second).andExpect(status().isOk())).get("id").asText());
        String copyKey = jdbc.queryForObject("SELECT file_key FROM free_projects WHERE id = ?", String.class, copy);
        mvc.perform(delete("/api/admin/showcase/" + second).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects WHERE id = ?", Long.class, copy)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key = ? AND delete_after <= now()", Long.class, copyKey)).isEqualTo(1);
        mvc.perform(get(f("/" + copy)).header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(status().isNotFound());
    }

    @Test
    void deletingAStudentOrACenterRemovesFreeProjectsTheirFilesAndTheCounter() throws Exception {
        String withImage = DESIGN.replace("]}", ",{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{\"Picture\":\"" + mediaIn + "\"}}]}");
        saveApp(anna, 0, withImage, CLICK);
        saveStage(anna, 0, Sb3Fixtures.project(List.of("Mèo"), Map.of())).andExpect(status().isOk());
        UUID appItem = submitOk(anna, app, "App của An");
        UUID stageItem = submitOk(anna, stage, "Mèo đi bộ");
        approve(appItem, teacherA).andExpect(status().isNoContent());
        approve(stageItem, teacherA).andExpect(status().isNoContent());
        UUID beaApp = UUID.fromString(body(remix(bea, appItem).andExpect(status().isOk())).get("id").asText());
        UUID beaStage = UUID.fromString(body(remix(bea, stageItem).andExpect(status().isOk())).get("id").asText());
        UUID danStage = UUID.fromString(body(remix(dan, stageItem).andExpect(status().isOk())).get("id").asText());
        String beaStageKey = jdbc.queryForObject("SELECT file_key FROM free_projects WHERE id = ?", String.class, beaStage);
        String danStageKey = jdbc.queryForObject("SELECT file_key FROM free_projects WHERE id = ?", String.class, danStage);
        String beaMediaKey = jdbc.queryForObject("SELECT storage_key FROM free_project_media WHERE free_project_id = ?", String.class, beaApp);
        assertThat(remixCount(stageItem)).isEqualTo(List.of(2, 2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key IN (?, ?, ?)", Long.class, beaStageKey, danStageKey, beaMediaKey)).isZero();

        // Xoá học sinh bea (khoá ngoại CASCADE): dự án, bản sao media và bộ đếm đi theo, file vào bảng dọn ngay.
        deleteStudent(bea);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects WHERE student_id = ?", Long.class, bea.studentId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_project_media WHERE free_project_id = ?", Long.class, beaApp)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key IN (?, ?) AND delete_after <= now()", Long.class, beaStageKey, beaMediaKey)).isEqualTo(2);
        assertThat(remixCount(stageItem)).isEqualTo(List.of(1, 1));
        assertThat(remixCount(appItem)).isEqualTo(List.of(0, 0));
        assertThat(janitor.runOnce()).isGreaterThanOrEqualTo(2);
        assertThat(storage.openPrivate(beaStageKey)).isEmpty();
        assertThat(storage.openPrivate(beaMediaKey)).isEmpty();
        // Dự án của em khác và file của mục không bị đụng.
        assertThat(storage.openPrivate(danStageKey)).isPresent().get().satisfies(this::close);
        assertThat(storage.openPrivate(jdbc.queryForObject("SELECT file_key FROM showcase_items WHERE id = ?", String.class, stageItem))).isPresent().get().satisfies(this::close);

        // Xoá một trung tâm (khoá ngoại CASCADE từ centers, không qua học sinh): dự án tự do và bản sao media của nó đi theo, file vào bảng dọn. Trung tâm riêng để không đụng trung tâm A đang dùng.
        UUID centerC = new StaffFixtures(mvc, jdbc, encoder).createCenter("center-c");
        UUID free = UUID.randomUUID();
        String key = "centers/" + centerC + "/free/" + free + ".sb3";
        String mediaKey = "centers/" + centerC + "/free/" + free + "/" + mediaIn;
        storage.putPrivate(key, new ByteArrayInputStream(new byte[]{1, 2, 3}), 3, "application/octet-stream");
        storage.putPrivate(mediaKey, new ByteArrayInputStream(new byte[]{4, 5}), 2, "image/png");
        jdbc.update("INSERT INTO free_projects (id, center_id, student_id, kind, title, source_version, file_key, size_bytes) VALUES (?, ?, ?, 'STAGE', 'Thử', 1, ?, 3)", free, centerC, dan.studentId(), key);
        jdbc.update("INSERT INTO free_project_media (free_project_id, asset_id, storage_key, content_type, size_bytes) VALUES (?, ?, ?, 'image/png', 2)", free, mediaIn, mediaKey);
        jdbc.update("DELETE FROM centers WHERE id = ?", centerC);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects WHERE id = ?", Long.class, free)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_project_media WHERE free_project_id = ?", Long.class, free)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stage_file_trash WHERE storage_key IN (?, ?) AND delete_after <= now()", Long.class, key, mediaKey)).isEqualTo(2);
        assertThat(janitor.runOnce()).isGreaterThanOrEqualTo(2);
        assertThat(storage.openPrivate(key)).isEmpty();
        assertThat(storage.openPrivate(mediaKey)).isEmpty();
        // Dự án của dan ở trung tâm A không bị đụng.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM free_projects WHERE id = ?", Long.class, danStage)).isEqualTo(1);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private void close(InputStream stream) {
        try {
            stream.close();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void setting(String key, String value) {
        jdbc.update("UPDATE platform_settings SET value = ?::jsonb WHERE key = ?", value, key);
    }

    private void nickname(StudentFixtures.Browser by, UUID center, String nickname, boolean hidden) {
        jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname, leaderboard_hidden) VALUES (?, ?, ?, ?) ON CONFLICT (student_id, center_id) DO UPDATE SET nickname = EXCLUDED.nickname, leaderboard_hidden = EXCLUDED.leaderboard_hidden",
                by.studentId(), center, nickname, hidden);
    }

    /** Số cảm xúc thực tế ở showcase_reactions và like_count của mục: hai số phải bằng nhau. */
    private List<Integer> count(UUID item) {
        return List.of(jdbc.queryForObject("SELECT count(*) FROM showcase_reactions WHERE item_id = ?", Integer.class, item), jdbc.queryForObject("SELECT like_count FROM showcase_items WHERE id = ?", Integer.class, item));
    }

    /** Xoá hẳn một học sinh (và mọi thứ khoá ngoại kéo theo): để thử trigger dọn file chạy với CASCADE. */
    private void deleteStudent(StudentFixtures.Browser by) {
        // Bảng khoá ngoại KHÔNG cascade tới students (thiết bị, thống kê...) phải dọn trước; bảng dự án tự do và trưng bày thì để khoá ngoại CASCADE tự xoá (đó là điều đang thử).
        List<Map<String, Object>> blockers = jdbc.queryForList("""
                SELECT c.conrelid::regclass::text AS tbl, a.attname AS col FROM pg_constraint c JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
                 WHERE c.contype = 'f' AND c.confrelid = 'students'::regclass AND c.confdeltype = 'a'""");
        // Gia đình (V117): phiên gia đình trỏ vào gia đình, và hồ sơ trỏ vào gia đình: gỡ cả hai trước khi vòng dưới xoá dòng gia đình của em này.
        jdbc.update("DELETE FROM family_sessions WHERE family_id = (SELECT family_id FROM students WHERE id = ?)", by.studentId());
        jdbc.update("UPDATE students SET family_id = NULL WHERE id = ?", by.studentId());
        for (Map<String, Object> blocker : blockers) {
            jdbc.update("DELETE FROM " + blocker.get("tbl") + " WHERE " + blocker.get("col") + " = ?", by.studentId());
        }
        jdbc.update("DELETE FROM students WHERE id = ?", by.studentId());
    }

    private static String f(String path) {
        return "/api/student/free-projects" + path;
    }

    private ResultActions remix(StudentFixtures.Browser by, UUID item) throws Exception {
        return remix(by, "a", item);
    }

    private ResultActions remix(StudentFixtures.Browser by, String suffix, UUID item) throws Exception {
        return mvc.perform(post(s("/items/" + item + "/remix")).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions freeRun(StudentFixtures.Browser by, UUID free) throws Exception {
        return mvc.perform(get(f("/" + free + "/run")).header("X-Forwarded-Host", host("a")).cookie(by.cookies()));
    }

    private ResultActions freeRemove(StudentFixtures.Browser by, UUID free) throws Exception {
        return mvc.perform(delete(f("/" + free)).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    /** Số dòng remix thực tế của mục (free_projects) và remix_count của mục: hai số phải bằng nhau. */
    private List<Integer> remixCount(UUID item) {
        return List.of(jdbc.queryForObject("SELECT remix_count FROM showcase_items WHERE id = ?", Integer.class, item), jdbc.queryForObject("SELECT count(*) FROM free_projects WHERE source_item_id = ?", Integer.class, item));
    }

    /** Số dòng ở các bảng của việc học: remix không được thêm dòng nào. */
    private List<Long> learningRows() {
        return List.of("activity_attempts", "exam_attempts", "activity_progress", "student_badges", "weekly_xp", "quest_progress").stream().map(t -> jdbc.queryForObject("SELECT count(*) FROM " + t, Long.class)).toList();
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private static String s(String path) {
        return "/api/student/showcase" + path;
    }

    /** Một media của trung tâm A: dòng ở DB và file ở bucket riêng tư (nội dung "PNG-<nhãn>" để đối chiếu byte). */
    private UUID media(UUID staff, String label) {
        UUID id = UUID.randomUUID();
        String key = "media/" + centerA + "/" + label + ".png";
        byte[] bytes = ("PNG-" + label).getBytes(StandardCharsets.UTF_8);
        storage.putPrivate(key, new ByteArrayInputStream(bytes), bytes.length, "image/png");
        jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by) VALUES (?, ?, 'IMAGE', 'image/png', ?, 'a.png', ?, ?)", id, centerA, bytes.length, key, staff);
        return id;
    }

    private UUID activity(UUID module, String type, String title, String content) throws Exception {
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "Bài " + title, "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = null;
        for (JsonNode l : tree.at("/modules/0/lessons")) {
            if (("Bài " + title).equals(l.get("title").asText())) {
                lesson = UUID.fromString(l.get("id").asText());
            }
        }
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", title);
        request.put("content", json.readTree(content));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
    }

    private void saveApp(StudentFixtures.Browser by, int version, String design, String blocks) throws Exception {
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + ",\"design\":" + design + ",\"blocks\":" + blocks + "}")).andExpect(status().isOk());
    }

    private ResultActions saveStage(StudentFixtures.Browser by, int version, byte[] file) throws Exception {
        return mvc.perform(put("/api/student/courses/" + course + "/activities/" + stage + "/stage/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).header("X-Project-Version", version)
                .cookie(by.cookies()).contentType(MediaType.APPLICATION_OCTET_STREAM).content(file));
    }

    private ResultActions saveJr(StudentFixtures.Browser by, int version, byte[] file) throws Exception {
        return mvc.perform(put("/api/student/courses/" + course + "/activities/" + jr + "/jr/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).header("X-Project-Version", version)
                .cookie(by.cookies()).contentType(MediaType.APPLICATION_OCTET_STREAM).content(file));
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activity, String title) throws Exception {
        return mvc.perform(post(s("/items")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("courseId", course, "activityId", activity, "title", title))));
    }

    private UUID submitOk(StudentFixtures.Browser by, UUID activity, String title) throws Exception {
        return UUID.fromString(body(submit(by, activity, title).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.hidden").value(false))).get("id").asText());
    }

    private ResultActions view(StudentFixtures.Browser by, UUID item) throws Exception {
        return view(by, "a", item);
    }

    private ResultActions view(StudentFixtures.Browser by, String suffix, UUID item) throws Exception {
        return mvc.perform(get(s("/items/" + item)).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions run(StudentFixtures.Browser by, UUID item) throws Exception {
        return run(by, "a", item);
    }

    private ResultActions run(StudentFixtures.Browser by, String suffix, UUID item) throws Exception {
        return mvc.perform(get(s("/items/" + item + "/run")).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions remove(StudentFixtures.Browser by, UUID item) throws Exception {
        return mvc.perform(delete(s("/items/" + item)).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions react(StudentFixtures.Browser by, UUID item, String emoji) throws Exception {
        return mvc.perform(put(s("/items/" + item + "/reaction")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("emoji", emoji))));
    }

    private ResultActions report(StudentFixtures.Browser by, UUID item, String reason) throws Exception {
        return mvc.perform(post(s("/items/" + item + "/report")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", reason))));
    }

    private ResultActions approve(UUID item, Cookie teacher) throws Exception {
        return mvc.perform(post("/api/admin/showcase/" + item + "/approve").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacher));
    }

    private ResultActions hide(UUID item) throws Exception {
        return mvc.perform(post("/api/admin/showcase/" + item + "/hide").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA));
    }

    /** Media trả StreamingResponseBody: MockMvc ghi body ở thread khác, phải chờ ghi xong trước khi đọc content. */
    private static ResultActions awaitBody(ResultActions actions) throws Exception {
        MvcResult result = actions.andReturn();
        if (result.getRequest().isAsyncStarted()) {
            result.getAsyncResult(10_000);
        }
        return actions;
    }

    private ResultActions staff(String suffix, Cookie owner, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
