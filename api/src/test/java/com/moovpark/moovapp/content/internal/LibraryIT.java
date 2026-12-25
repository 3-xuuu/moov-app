package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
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
 * Kho giáo trình Moov và "Thêm vào app" (plan mục 4.8, tuần 5, lát B1): chỉ trung tâm MOOV đưa khoá vào kho, trung tâm
 * khác xem trước không thấy đáp án, thêm vào app thì phát mã được (giá nguồn LIBRARY) và học sinh học được; trung tâm chưa
 * thêm không phát mã, học sinh của nó không đọc được; gỡ khỏi app không cắt học sinh đang học.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LibraryIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    // PNG hợp lệ tối thiểu (có khối kích thước 8×8): api đọc kích thước ảnh từ phần đầu file khi upload.
    private static final byte[] PNG_HEAD = com.moovpark.moovapp.testsupport.TestImages.png(8, 8);
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề bài\"}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID moov;
    UUID centerA;
    UUID centerB;
    Cookie moovOwner;
    Cookie moovTeacher;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID course;
    UUID lesson;
    UUID mcq;
    UUID media;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        moovOwner = member(fixtures, moov, "moov-owner@example.com", "OWNER");
        moovTeacher = member(fixtures, moov, "moov-teacher@example.com", "TEACHER");
        ownerA = member(fixtures, centerA, "owner-a@example.com", "OWNER");
        teacherA = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(fixtures, centerB, "owner-b@example.com", "OWNER");

        course = UUID.fromString(body(send(post("/api/admin/courses"), "moov", moovOwner, Map.of("title", "Kho: Starters")).andExpect(status().isCreated())).get("id").asText());
        JsonNode modules = body(send(post("/api/admin/courses/" + course + "/modules"), "moov", moovOwner, Map.of("title", "Unit 1")).andExpect(status().isCreated())).get("modules");
        UUID module = UUID.fromString(modules.get(0).get("id").asText());
        JsonNode tree = body(send(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), "moov", moovOwner,
                Map.of("title", "Animals", "kind", "STANDARD")).andExpect(status().isCreated()));
        lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        media = uploadImage("moov", moovOwner);
        JsonNode withActivity = body(send(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), "moov", moovOwner,
                Map.of("type", "MCQ", "title", "Chọn", "content", json.readTree("{\"prompt\":[" + TEXT + ",{\"type\":\"IMAGE\",\"mediaId\":\"" + media
                        + "\",\"alt\":\"mèo\"}],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}],\"explanation\":\"EXPL-secret\"}")))
                .andExpect(status().isCreated()));
        mcq = UUID.fromString(withActivity.at("/modules/0/lessons/0/activities/0/id").asText());
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    /** Nói tự do (Nhóm 15): trung tâm khác xem trước khoá kho không được thấy mô tả tranh. */
    @Test
    void theLibraryPreviewOfATalkActivityNeverCarriesTheTeachersPictureDescription() throws Exception {
        send(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), "moov", moovOwner,
                Map.of("type", "TALK", "title", "Tả tranh", "content", json.readTree("{\"rubric\":\"TOEIC_SW\",\"taskType\":\"TOEIC_S_DESCRIBE_PICTURE\",\"prompt\":[" + TEXT
                        + ",{\"type\":\"IMAGE\",\"mediaId\":\"" + media + "\"}],\"prepSeconds\":45,\"talkSeconds\":30,\"visualFacts\":\"SECRET-FACTS a man watering plants\"}")))
                .andExpect(status().isCreated());
        publish();
        list();
        String preview = send(get("/api/admin/library/" + course + "/lessons/" + lesson), "a", teacherA).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[1].type").value("TALK"))
                .andExpect(jsonPath("$.activities[1].content.talkSeconds").value(30))
                .andReturn().getResponse().getContentAsString();
        assertThat(preview).doesNotContain("SECRET-FACTS").doesNotContain("visualFacts");
    }

    // ── Trung tâm MOOV đưa khoá vào kho ───────────────────────────────────────

    @Test
    void onlyThePublishedCourseOfTheMoovCenterOwnerCanBeListed() throws Exception {
        // Chưa xuất bản: kho chỉ phát bản đã xuất bản.
        setListed("moov", moovOwner, course, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_NOT_PUBLISHED"));
        publish();
        // Giáo viên của MOOV soạn được nhưng không "phát hành" vào kho.
        setListed("moov", moovTeacher, course, true).andExpect(status().isForbidden());
        setListed("moov", moovOwner, course, true).andExpect(status().isOk()).andExpect(jsonPath("$.library").value(true));
        // Gửi lại không ghi nhật ký lần hai.
        setListed("moov", moovOwner, course, true).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.library_list'", Long.class)).isEqualTo(1);

        // Trung tâm thường không có kho: kể cả khoá của chính nó.
        UUID own = UUID.fromString(body(send(post("/api/admin/courses"), "a", ownerA, Map.of("title", "Riêng")).andExpect(status().isCreated())).get("id").asText());
        setListed("a", ownerA, own, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIBRARY_MOOV_ONLY"));
        // Khoá của MOOV nhìn từ host trung tâm khác là không tồn tại.
        setListed("a", ownerA, course, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIBRARY_MOOV_ONLY"));
    }

    // ── Trung tâm xem kho, xem trước không có đáp án ──────────────────────────

    @Test
    void centersBrowseTheLibraryAndPreviewLessonsWithoutAnswers() throws Exception {
        // Chưa vào kho: không thấy.
        publish();
        send(get("/api/admin/library"), "a", teacherA).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        send(get("/api/admin/library/" + course), "a", teacherA).andExpect(status().isNotFound());

        list();
        send(get("/api/admin/library"), "a", teacherA).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(course.toString()))
                .andExpect(jsonPath("$.items[0].version").value(1))
                .andExpect(jsonPath("$.items[0].added").value(false))
                // Số bài và đề thi lấy từ bản xuất bản (thẻ kho hiện "n bài · m đề thi"); khoá chưa chọn thế giới thì null.
                .andExpect(jsonPath("$.items[0].lessons").value(1))
                .andExpect(jsonPath("$.items[0].exams").value(0))
                .andExpect(jsonPath("$.items[0].world").doesNotExist());
        send(get("/api/admin/library/" + course), "a", teacherA).andExpect(status().isOk())
                .andExpect(jsonPath("$.course.lessons").value(1))
                .andExpect(jsonPath("$.outline.modules[0].lessons[0].activities[0].type").value("MCQ"));

        String preview = send(get("/api/admin/library/" + course + "/lessons/" + lesson), "a", teacherA).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].content.options.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        for (String leaked : List.of("secret", "\"correct\"", "explanation", "mediaId")) {
            assertThat(preview).as("không được lộ %s", leaked).doesNotContain(leaked);
        }
        // Ảnh ký theo trung tâm MOOV (chủ của media) và mở được.
        String url = json.readTree(preview).at("/activities/0/content/prompt/1/url").asText();
        assertThat(url).startsWith("/api/public/media/centers/" + moov + "/media/");
        mvc.perform(get(url)).andExpect(status().isOk());

        send(get("/api/admin/library/" + course + "/lessons/" + UUID.randomUUID()), "a", teacherA).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LESSON_NOT_FOUND"));
        // Bản nháp có đáp án của kho không mở được từ trung tâm khác.
        send(get("/api/admin/courses/" + course), "a", ownerA).andExpect(status().isNotFound());
        send(get("/api/admin/courses/" + course + "/activities/" + mcq), "a", ownerA).andExpect(status().isNotFound());
    }

    // ── Thêm vào app, phát mã, học sinh học ───────────────────────────────────

    @Test
    void addingToTheAppLetsTheCenterIssueCodesAtTheLibraryPriceAndStudentsLearn() throws Exception {
        publish();
        list();
        jdbc.update("UPDATE platform_settings SET value = '{\"OWN\": {\"3\": 1, \"6\": 1, \"12\": 1}, \"LIBRARY\": {\"3\": 2, \"6\": 2, \"12\": 2}}' WHERE key = 'code.credit_cost'");
        try {
            // Chưa thêm: không phát mã.
            fund(centerA, 10);
            createBatch("a", ownerA).andExpect(status().isNotFound());

            // Giáo viên xem được nhưng không thêm.
            send(post("/api/admin/library/" + course + "/add"), "a", teacherA).andExpect(status().isForbidden());
            send(post("/api/admin/library/" + course + "/add"), "a", ownerA).andExpect(status().isOk()).andExpect(jsonPath("$.added").value(true))
                    .andExpect(jsonPath("$.lessons").value(1));
            send(post("/api/admin/library/" + course + "/add"), "a", ownerA).andExpect(status().isOk()).andExpect(jsonPath("$.added").value(true));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.library_add'", Long.class)).isEqualTo(1);

            // Studio chỉ liệt kê khoá của chính trung tâm (khoá kho không mở được cây nháp); form tạo lô xin thêm khoá kho.
            send(get("/api/admin/courses"), "a", teacherA).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
            send(get("/api/admin/courses?includeLibrary=true"), "a", teacherA).andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(course.toString()))
                    .andExpect(jsonPath("$.items[0].source").value("LIBRARY"))
                    // Không xin `details` thì không tốn công đếm; xin thì đếm từ bản xuất bản của khoá kho (màn Khoá học).
                    .andExpect(jsonPath("$.items[0].lessons").doesNotExist());
            send(get("/api/admin/courses?includeLibrary=true&details=true"), "a", teacherA).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].modules").value(1)).andExpect(jsonPath("$.items[0].lessons").value(1))
                    .andExpect(jsonPath("$.items[0].hasUnpublishedChanges").value(false)).andExpect(jsonPath("$.items[0].publishedAt").exists());

            // Phát mã: giá nguồn LIBRARY (2 credit mỗi mã), nguồn chụp vào lô.
            createBatch("a", ownerA).andExpect(status().isCreated());
            assertThat(jdbc.queryForMap("SELECT course_source, credit_per_code FROM code_batches WHERE center_id = ?", centerA))
                    .containsEntry("course_source", "LIBRARY").containsEntry("credit_per_code", 2);
            assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(6);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '{\"OWN\": {\"3\": 1, \"6\": 1, \"12\": 1}, \"LIBRARY\": {\"3\": 1, \"6\": 1, \"12\": 1}}' WHERE key = 'code.credit_cost'");
        }

        // Học sinh đã kích hoạt ở trung tâm A học bản xuất bản của kho; tiến độ ghi theo trung tâm A.
        StudentFixtures.Browser anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        enroll(anna, centerA);
        mvc.perform(getS("/api/student/courses", anna, "a")).andExpect(status().isOk()).andExpect(jsonPath("$[0].courseId").value(course.toString()));
        mvc.perform(getS("/api/student/courses/" + course + "/lessons/" + lesson, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].content.prompt[1].url").value(org.hamcrest.Matchers.startsWith("/api/public/media/centers/" + moov + "/")));
        submit(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));
        assertThat(jdbc.queryForObject("SELECT center_id FROM activity_progress", UUID.class)).isEqualTo(centerA);
    }

    // ── Tách trung tâm ────────────────────────────────────────────────────────

    @Test
    void aCenterThatDidNotAddTheCourseCannotIssueCodesNorServeItToStudents() throws Exception {
        publish();
        list();
        send(post("/api/admin/library/" + course + "/add"), "a", ownerA).andExpect(status().isOk());

        // B chưa thêm: danh sách khoá của B trống, không phát mã, không gỡ được dòng của A.
        send(get("/api/admin/courses?includeLibrary=true"), "b", ownerB).andExpect(jsonPath("$.total").value(0));
        send(get("/api/admin/library"), "b", ownerB).andExpect(jsonPath("$.items[0].added").value(false));
        fund(centerB, 10);
        createBatch("b", ownerB).andExpect(status().isNotFound());
        send(delete("/api/admin/library/" + course), "b", ownerB).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM center_courses WHERE removed_at IS NULL", Long.class)).isEqualTo(1);

        // Học sinh có dòng enrollments ở B (dữ liệu sai, không thể có qua kích hoạt) vẫn không đọc được.
        StudentFixtures.Browser bob = new StudentFixtures(mvc, jdbc, outbox).login("student2@example.com", null);
        enroll(bob, centerB);
        mvc.perform(getS("/api/student/courses/" + course, bob, "b")).andExpect(status().isNotFound());
        mvc.perform(getS("/api/student/courses/" + course + "/lessons/" + lesson, bob, "b")).andExpect(status().isNotFound());
        submit(bob, "b").andExpect(status().isNotFound());
    }

    @Test
    void theMoovCenterAndLockedCentersCannotAddCourses() throws Exception {
        publish();
        list();
        send(post("/api/admin/library/" + course + "/add"), "moov", moovOwner).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LIBRARY_OWN_CENTER"));
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        send(post("/api/admin/library/" + course + "/add"), "a", ownerA).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));
        // Khoá không có trong kho (id lạ, khoá riêng của trung tâm khác) là không tồn tại.
        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        send(post("/api/admin/library/" + UUID.randomUUID() + "/add"), "a", ownerA).andExpect(status().isNotFound());
        UUID ownOfB = UUID.fromString(body(send(post("/api/admin/courses"), "b", ownerB, Map.of("title", "Riêng B")).andExpect(status().isCreated())).get("id").asText());
        send(post("/api/admin/library/" + ownOfB + "/add"), "a", ownerA).andExpect(status().isNotFound());
        send(get("/api/admin/library/" + ownOfB), "a", ownerA).andExpect(status().isNotFound());
    }

    // ── Gỡ khỏi app, Moov rút khỏi kho ────────────────────────────────────────

    @Test
    void removingFromTheAppStopsNewCodesButStudentsKeepLearning() throws Exception {
        publish();
        list();
        send(post("/api/admin/library/" + course + "/add"), "a", ownerA).andExpect(status().isOk());
        StudentFixtures.Browser anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        enroll(anna, centerA);

        send(delete("/api/admin/library/" + course), "a", ownerA).andExpect(status().isNoContent());
        send(delete("/api/admin/library/" + course), "a", ownerA).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.library_remove'", Long.class)).isEqualTo(1);
        send(get("/api/admin/courses?includeLibrary=true"), "a", ownerA).andExpect(jsonPath("$.total").value(0));
        fund(centerA, 10);
        createBatch("a", ownerA).andExpect(status().isNotFound());
        mvc.perform(getS("/api/student/courses/" + course + "/lessons/" + lesson, anna, "a")).andExpect(status().isOk());

        // Thêm lại.
        send(post("/api/admin/library/" + course + "/add"), "a", ownerA).andExpect(status().isOk()).andExpect(jsonPath("$.added").value(true));
        createBatch("a", ownerA).andExpect(status().isCreated());
    }

    @Test
    void unlistingHidesTheCourseFromNewCentersOnly() throws Exception {
        publish();
        list();
        send(post("/api/admin/library/" + course + "/add"), "a", ownerA).andExpect(status().isOk());
        setListed("moov", moovOwner, course, false).andExpect(status().isOk()).andExpect(jsonPath("$.library").value(false));

        // B chưa thêm: không thấy, không thêm được.
        send(get("/api/admin/library"), "b", ownerB).andExpect(jsonPath("$.total").value(0));
        send(get("/api/admin/library/" + course), "b", ownerB).andExpect(status().isNotFound());
        send(post("/api/admin/library/" + course + "/add"), "b", ownerB).andExpect(status().isNotFound());
        // A đã thêm: vẫn xem và phát mã được.
        send(get("/api/admin/library/" + course), "a", ownerA).andExpect(status().isOk()).andExpect(jsonPath("$.course.added").value(true))
                // Không còn trong kho: giao diện không mời thêm lại (gỡ khỏi app rồi thêm lại sẽ 404).
                .andExpect(jsonPath("$.course.listed").value(false));
        fund(centerA, 10);
        createBatch("a", ownerA).andExpect(status().isCreated());
    }

    @Test
    void lessonCountsLeaveExamsOutAndComeFromTheLatestPublishedVersion() throws Exception {
        UUID module = UUID.fromString(body(send(get("/api/admin/courses/" + course), "moov", moovOwner)).at("/modules/0/id").asText());
        JsonNode tree = body(send(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), "moov", moovOwner,
                Map.of("title", "Mock test", "kind", "EXAM", "timeLimitMinutes", 20)).andExpect(status().isCreated()));
        UUID exam = UUID.fromString(tree.at("/modules/0/lessons/1/id").asText());
        send(post("/api/admin/courses/" + course + "/lessons/" + exam + "/activities"), "moov", moovOwner,
                Map.of("type", "MCQ", "title", "Câu 1", "content", json.readTree("{\"prompt\":[" + TEXT
                        + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}")))
                .andExpect(status().isCreated());
        send(patch("/api/admin/courses/" + course), "moov", moovOwner, Map.of("title", "Kho: Starters", "world", "ocean")).andExpect(status().isOk());
        publish();
        list();
        send(get("/api/admin/library"), "a", teacherA).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lessons").value(1))
                .andExpect(jsonPath("$.items[0].exams").value(1))
                .andExpect(jsonPath("$.items[0].world").value("ocean"))
                .andExpect(jsonPath("$.items[0].listed").value(true));
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private void publish() throws Exception {
        send(post("/api/admin/courses/" + course + "/publish"), "moov", moovOwner, Map.of()).andExpect(status().isOk());
    }

    private void list() throws Exception {
        setListed("moov", moovOwner, course, true).andExpect(status().isOk());
    }

    private ResultActions setListed(String suffix, Cookie by, UUID courseId, boolean listed) throws Exception {
        return send(put("/api/admin/courses/" + courseId + "/library"), suffix, by, Map.of("listed", listed));
    }

    private ResultActions createBatch(String suffix, Cookie by) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("courseId", course);
        request.put("quantity", 2);
        request.put("durationMonths", 12);
        request.put("validityFrom", "ACTIVATION");
        request.put("requestId", UUID.randomUUID());
        return send(post("/api/admin/code-batches"), suffix, by, request);
    }

    private void fund(UUID centerId, int credits) {
        int after = jdbc.queryForObject("UPDATE centers SET credit_balance = credit_balance + ? WHERE id = ? RETURNING credit_balance",
                Integer.class, credits, centerId);
        jdbc.update("INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, idempotency_key) VALUES (?, 'TOPUP', ?, ?, ?)",
                centerId, credits, after, "test-topup:" + UUID.randomUUID());
    }

    private void enroll(StudentFixtures.Browser student, UUID centerId) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), centerId, course);
    }

    private ResultActions submit(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + mcq + "/attempts")
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"a\"]}}"));
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private static String host(String suffix) {
        return "moov".equals(suffix) ? "moov.app.moovpark.com" : "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private UUID uploadImage(String suffix, Cookie by) throws Exception {
        byte[] content = new byte[64];
        Arrays.fill(content, (byte) 7);
        System.arraycopy(PNG_HEAD, 0, content, 0, PNG_HEAD.length);
        return UUID.fromString(body(mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "cat.png", "image/png", content))
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)).andExpect(status().isCreated())).get("id").asText());
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
