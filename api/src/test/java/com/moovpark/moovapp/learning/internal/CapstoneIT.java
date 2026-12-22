package com.moovpark.moovapp.learning.internal;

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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dự án tốt nghiệp (Nhóm 11, K5c): đánh dấu bài học, xuất bản kiểm có bài dự án, em nộp kèm mô tả, giáo viên chấm bốn tiêu chí rồi duyệt hoặc trả về sửa, hạn tính theo ngày làm việc, và
 * trung tâm khác không đụng được.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CapstoneIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]}";
    private static final String CONTENT = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app của em.\"}],\"design\":" + DESIGN + ",\"blocks\":[],"
            + "\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[],\"minBlocks\":0},\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"x\"}";
    private static final Map<String, Integer> GOOD = Map.of("idea", 4, "technique", 3, "creativity", 5, "presentation", 4);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID module;
    UUID lesson;
    UUID app;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        ownerB = owner(fixtures, centerB, "owner-b@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Xưởng App")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 4")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Dự án tốt nghiệp", "kind", "STANDARD")).andExpect(status().isCreated());
        lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
        enroll(anna, centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    private void addApp() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", "APP_BUILDER");
        request.put("title", "App tốt nghiệp");
        request.put("content", json.readTree(CONTENT));
        staff(post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        app = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lesson);
    }

    private ResultActions flag(UUID lessonId, boolean on) throws Exception {
        return mvc.perform(put(base("/lessons/" + lessonId + "/capstone")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"capstone\":" + on + "}"));
    }

    private void publishWithCapstone() throws Exception {
        addApp();
        flag(lesson, true).andExpect(status().isOk()).andExpect(jsonPath("$.capstone").value(true));
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
    }

    private void saveProject() throws Exception {
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"design\":" + DESIGN + ",\"blocks\":[]}")).andExpect(status().isOk());
    }

    private ResultActions submit(String description) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("description", description))));
    }

    private ResultActions state() throws Exception {
        return mvc.perform(get("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()));
    }

    private ResultActions grade(String suffix, Cookie teacher, UUID id, Map<String, Integer> scores, String comment, boolean approve) throws Exception {
        return mvc.perform(put("/api/admin/reports/capstones/" + id).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(teacher).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("scores", scores, "comment", comment == null ? "" : comment, "approve", approve))));
    }

    @Test
    void theProjectOpensAfterMostLessonsAndOnlyAGoodEnoughGradeApprovesIt() throws Exception {
        // Một chặng có 5 bài thường đứng trước bài dự án: 80% là xong 4 bài.
        List<UUID> questions = new java.util.ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Bài " + i, "kind", "STANDARD")).andExpect(status().isCreated());
            UUID regular = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
            Map<String, Object> mcq = new HashMap<>();
            mcq.put("type", "MCQ");
            mcq.put("title", "Câu " + i);
            mcq.put("content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"q\"}],\"options\":[{\"id\":\"a\",\"text\":\"A\",\"correct\":true},{\"id\":\"b\",\"text\":\"B\"}]}"));
            staff(post(base("/lessons/" + regular + "/activities")), mcq).andExpect(status().isCreated());
            questions.add(jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, regular));
        }
        publishWithCapstone();
        readiness().andExpect(status().isOk()).andExpect(jsonPath("$.lessonsNeeded").value(4)).andExpect(jsonPath("$.saved").value(false));
        saveProject();
        readiness().andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.checks[0].ok").value(true));
        submit("Dự án của em là một ứng dụng nhỏ.").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAPSTONE_LOCKED"));
        for (UUID question : questions.subList(0, 4)) {
            answer(question);
        }
        readiness().andExpect(jsonPath("$.lessonsNeeded").value(0));
        UUID id = UUID.fromString(body(submit("Dự án của em là một ứng dụng nhỏ.").andExpect(status().isOk())).get("id").asText());

        // Tổng 13/20 chưa duyệt được, chỉ trả về sửa; 14 thì duyệt được.
        Map<String, Integer> thirteen = Map.of("idea", 4, "technique", 3, "creativity", 3, "presentation", 3);
        grade("a", ownerA, id, thirteen, "Cố thêm nhé.", true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_BELOW_PASS"));
        mvc.perform(get("/api/admin/reports/capstones").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.items[0].passTotal").value(14));
        grade("a", ownerA, id, Map.of("idea", 4, "technique", 4, "creativity", 3, "presentation", 3), "Đạt.", true).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

        // Bản giáo viên mở là bản đã nộp; trung tâm khác không mở được.
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"design\":" + DESIGN.replace("Bấm", "Sửa sau") + ",\"blocks\":[]}")).andExpect(status().isOk());
        mvc.perform(get("/api/admin/reports/capstones/" + id + "/project").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot").value(true)).andExpect(jsonPath("$.design.components[0].props.Text").value("Bấm"));
        mvc.perform(get("/api/admin/reports/capstones/" + id + "/project").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
    }

    private ResultActions readiness() throws Exception {
        return mvc.perform(get("/api/student/courses/" + course + "/capstone/readiness").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()));
    }

    private void answer(UUID activity) throws Exception {
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + activity + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"a\"]}}")).andExpect(status().isOk());
    }

    @Test
    void thePublishCheckNeedsAProjectActivityAndOnlyOneLessonPerCourseCanBeTheCapstone() throws Exception {
        // Bài học chỉ có bài trắc nghiệm, chưa có bài dự án: đánh dấu được nhưng xuất bản bị từ chối.
        Map<String, Object> mcq = new HashMap<>();
        mcq.put("type", "MCQ");
        mcq.put("title", "Câu hỏi");
        mcq.put("content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"q\"}],\"options\":[{\"id\":\"a\",\"text\":\"A\",\"correct\":true},{\"id\":\"b\",\"text\":\"B\"}]}"));
        staff(post(base("/lessons/" + lesson + "/activities")), mcq).andExpect(status().isCreated());
        flag(lesson, true).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAPSTONE_INVALID"));
        addApp();
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        // Bài học thứ hai không được đánh dấu cùng; đề thi không phải dự án tốt nghiệp.
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Bài khác", "kind", "STANDARD")).andExpect(status().isCreated());
        UUID other = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
        flag(other, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAPSTONE_EXISTS"));
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Đề", "kind", "EXAM")).andExpect(status().isCreated());
        UUID exam = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
        flag(exam, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAPSTONE_NOT_FOR_EXAM"));
        // Trung tâm khác không đọc, không đổi được.
        mvc.perform(put(base("/lessons/" + lesson + "/capstone")).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB).contentType(MediaType.APPLICATION_JSON)
                .content("{\"capstone\":false}")).andExpect(status().isNotFound());
        // Bỏ đánh dấu rồi đánh dấu lại bài khác.
        flag(lesson, false).andExpect(status().isOk()).andExpect(jsonPath("$.capstone").value(false));
        flag(other, true).andExpect(status().isOk());
    }

    @Test
    void aStudentSubmitsAfterSavingTheProjectAndTheTeacherReturnsItForRevisionThenApproves() throws Exception {
        publishWithCapstone();
        state().andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.activityType").value("APP_BUILDER")).andExpect(jsonPath("$.submission").doesNotExist());
        // Chưa lưu dự án thì chưa nộp được; mô tả quá ngắn bị từ chối.
        submit("Dự án của em là một ứng dụng nhỏ.").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_NOT_SAVED"));
        saveProject();
        submit("ngắn").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CAPSTONE_DESCRIPTION_INVALID"));
        JsonNode first = body(submit("Dự án của em là một ứng dụng nhỏ có nút bấm.").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED")).andExpect(jsonPath("$.revision").value(1)));
        UUID id = UUID.fromString(first.get("id").asText());
        // Hạn là 3 ngày làm việc kể từ lúc nộp: sau ít nhất 3 ngày lịch, nhiều nhất 5 (cuối tuần).
        long days = java.time.Duration.between(java.time.Instant.parse(first.get("submittedAt").asText()), java.time.Instant.parse(first.get("dueAt").asText())).toDays();
        assertThat(days).isBetween(3L, 5L);

        // Nộp lại khi đang chờ chấm: đổi mô tả, giữ nguyên hạn và revision.
        JsonNode again = body(submit("Mô tả đã sửa cho rõ hơn một chút.").andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1)));
        assertThat(again.get("dueAt").asText()).isEqualTo(first.get("dueAt").asText());
        assertThat(again.get("description").asText()).isEqualTo("Mô tả đã sửa cho rõ hơn một chút.");

        // Hàng chờ của giáo viên: có bài này, kèm biệt danh em; trung tâm B không thấy.
        mvc.perform(get("/api/admin/reports/capstones").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id.toString())).andExpect(jsonPath("$.items[0].activityType").value("APP_BUILDER")).andExpect(jsonPath("$.items[0].courseTitle").value("Xưởng App"));
        mvc.perform(get("/api/admin/reports/capstones").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(jsonPath("$.total").value(0));

        // Chấm: điểm tiêu chí sai, thiếu tiêu chí, trả về mà không nhận xét, trung tâm khác: đều bị từ chối.
        grade("a", ownerA, id, Map.of("idea", 6, "technique", 3, "creativity", 5, "presentation", 4), "ok", true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_INVALID"));
        grade("a", ownerA, id, Map.of("idea", 4, "technique", 3), "ok", true).andExpect(status().isBadRequest());
        grade("a", ownerA, id, GOOD, "", false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_INVALID"));
        grade("b", ownerB, id, GOOD, "ok", true).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CAPSTONE_NOT_FOUND"));
        assertThat(count("capstone_submissions WHERE status = 'SUBMITTED'")).isEqualTo(1);

        // Trả về sửa: em thấy nhận xét, nộp lại thành revision 2 với hạn mới và điểm cũ bị xoá.
        grade("a", ownerA, id, GOOD, "Thêm một màn hình nữa nhé.", false).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVISION")).andExpect(jsonPath("$.total").value(16));
        state().andExpect(jsonPath("$.submission.status").value("REVISION")).andExpect(jsonPath("$.submission.comment").value("Thêm một màn hình nữa nhé.")).andExpect(jsonPath("$.submission.scores.idea").value(4));
        submit("Mô tả sau khi sửa, đã thêm màn hình thứ hai.").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED")).andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.scores").doesNotExist()).andExpect(jsonPath("$.comment").doesNotExist());
        assertThat(approved()).isFalse();

        // Duyệt: chứng chỉ (K6) có thể cấp; sau khi duyệt không nộp thêm được.
        grade("a", ownerA, id, Map.of("idea", 5, "technique", 4, "creativity", 5, "presentation", 5), "Rất tốt!", true).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.total").value(19));
        assertThat(approved()).isTrue();
        submit("Cố nộp thêm lần nữa sau khi đã duyệt.").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAPSTONE_APPROVED"));
        mvc.perform(get("/api/admin/reports/capstones?status=GRADED").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/admin/reports/capstones").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.total").value(0));
        assertThat(count("audit_log WHERE action IN ('capstone.approve', 'capstone.revision')")).isEqualTo(2);
    }

    @Test
    void anExpiredCourseCannotSubmitButStillShowsTheResult() throws Exception {
        publishWithCapstone();
        saveProject();
        submit("Dự án của em là một ứng dụng nhỏ có nút bấm.").andExpect(status().isOk());
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE student_id = ?", anna.studentId());
        submit("Nộp sau khi khoá đã hết hạn rồi nhé.").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        state().andExpect(status().isOk()).andExpect(jsonPath("$.submission.status").value("SUBMITTED"));
        // Học sinh không có khoá này: 404.
        StudentFixtures.Browser bea = students.login("student2@example.com", null);
        mvc.perform(get("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host("a")).cookie(bea.cookies())).andExpect(status().isNotFound());
    }

    @Test
    void identicalProjectsFromDifferentStudentsAreFlaggedForTheTeacherButNeverBlocked() throws Exception {
        publishWithCapstone();
        saveProject();
        submit("Dự án của em là một ứng dụng nhỏ có nút bấm.").andExpect(status().isOk());
        StudentFixtures.Browser bea = students.login("student2@example.com", null);
        enroll(bea, centerA);
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"design\":" + DESIGN + ",\"blocks\":[]}")).andExpect(status().isOk());
        mvc.perform(post("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Em cũng làm một ứng dụng nhỏ có nút bấm.\"}")).andExpect(status().isOk());
        // Cả hai dòng đều báo 1 bài trùng; không có gì bị chặn.
        mvc.perform(get("/api/admin/reports/capstones?status=PENDING").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.items[0].similarCount").value(1)).andExpect(jsonPath("$.items[1].similarCount").value(1));
        // Bea sửa dự án rồi nộp lại: dấu vân tay mới, hết trùng.
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"design\":{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Khác\"}}]},\"blocks\":[]}")).andExpect(status().isOk());
        mvc.perform(post("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Em đã đổi nút bấm sang chữ khác rồi ạ.\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/admin/reports/capstones?status=PENDING").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.items[0].similarCount").value(0)).andExpect(jsonPath("$.items[1].similarCount").value(0));
    }

    @Test
    void workingDaysSkipWeekends() {
        java.time.ZoneId zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        // Thứ năm 10/12/2026 + 3 ngày làm việc = thứ ba 15/12 (qua thứ sáu, bỏ thứ bảy và chủ nhật, thứ hai, thứ ba).
        java.time.Instant thursday = java.time.ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, zone).toInstant();
        assertThat(WorkingDays.add(thursday, 3, zone).atZone(zone).toLocalDate()).isEqualTo(java.time.LocalDate.of(2026, 12, 15));
        // Thứ bảy + 1 ngày làm việc = thứ hai.
        java.time.Instant saturday = java.time.ZonedDateTime.of(2026, 12, 12, 9, 0, 0, 0, zone).toInstant();
        assertThat(WorkingDays.add(saturday, 1, zone).atZone(zone).toLocalDate()).isEqualTo(java.time.LocalDate.of(2026, 12, 14));
    }

    private boolean approved() {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM capstone_submissions WHERE status = 'APPROVED')", Boolean.class));
    }

    private long count(String fromWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Long.class);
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
