package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.RecordingOtpSender;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trang chủ và menu chuyển trung tâm của học sinh (plan mục 4.9, 4.10, tuần 5, lát B2): "học tiếp" đúng bài, khoá hết hạn
 * xuống cuối và không được gợi ý, không giành chỗ "máy đang học", chỉ thấy dữ liệu của chính mình.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HomeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    RecordingOtpSender otpSender;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID courseA1;
    UUID courseA2;
    UUID courseB;
    UUID lesson1;
    UUID lesson2;
    UUID activity1;
    UUID activity2;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        jdbc.update("UPDATE centers SET app_name = 'Lớp Vui', primary_color = '#074694' WHERE id = ?", centerA);
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
        students = new StudentFixtures(mvc, jdbc, otpSender);
        anna = students.loginWithPhone("+84912345678", null);

        // Khoá 1 có hai bài (mỗi bài một MCQ), khoá 2 một bài; B có một khoá.
        courseA1 = course("a", ownerA, "Starters", 2);
        lesson1 = lessonId(courseA1, 0);
        lesson2 = lessonId(courseA1, 1);
        activity1 = activityId(courseA1, 0);
        activity2 = activityId(courseA1, 1);
        courseA2 = course("a", ownerA, "Movers", 1);
        courseB = course("b", ownerB, "Flyers", 1);
        enroll(anna, centerA, courseA1, "now() + interval '30 days'");
        enroll(anna, centerA, courseA2, "now() + interval '60 days'");
        enroll(anna, centerB, courseB, "now() + interval '10 days'");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
    }

    @Test
    void resumePointsAtTheFirstLessonWithUndoneActivitiesAndMovesOnAsTheStudentWorks() throws Exception {
        // Chưa làm bài nào: khoá hạn xa nhất lên đầu (Movers), học bài đầu của nó.
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses.length()").value(2))
                .andExpect(jsonPath("$.courses[0].course.title").value("Movers"))
                .andExpect(jsonPath("$.courses[0].lastActivityAt").doesNotExist())
                .andExpect(jsonPath("$.resume.courseTitle").value("Movers"));

        // Làm bài 1 của Starters: em học gần nhất lên đầu, học tiếp bài 2.
        submit(anna, "a", courseA1, activity1).andExpect(status().isOk());
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses[0].course.title").value("Starters"))
                .andExpect(jsonPath("$.courses[0].lastActivityAt").exists())
                .andExpect(jsonPath("$.courses[0].course.activitiesDone").value(1))
                .andExpect(jsonPath("$.resume.courseId").value(courseA1.toString()))
                .andExpect(jsonPath("$.resume.lessonId").value(lesson2.toString()))
                .andExpect(jsonPath("$.resume.lessonActivitiesTotal").value(1))
                .andExpect(jsonPath("$.resume.lessonActivitiesDone").value(0))
                .andExpect(jsonPath("$.resume.courseLessonsTotal").value(2))
                .andExpect(jsonPath("$.resume.courseLessonsDone").value(1));

        // Xong hết Starters: học tiếp chuyển sang khoá còn bài (Movers).
        submit(anna, "a", courseA1, activity2).andExpect(status().isOk());
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(jsonPath("$.resume.courseTitle").value("Movers"));
        assertThat(lessonOfMovers()).isNotNull();

        // Xong cả Movers: không còn gì để học tiếp.
        submit(anna, "a", courseA2, activityId(courseA2, 0)).andExpect(status().isOk());
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses.length()").value(2))
                .andExpect(jsonPath("$.resume").doesNotExist());
    }

    @Test
    void expiredCoursesSinkToTheEndAndAreNeverSuggested() throws Exception {
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE course_id = ?", courseA2);
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses[0].course.title").value("Starters"))
                .andExpect(jsonPath("$.courses[1].course.title").value("Movers"))
                .andExpect(jsonPath("$.courses[1].course.expired").value(true))
                .andExpect(jsonPath("$.resume.courseTitle").value("Starters"));

        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE course_id = ?", courseA1);
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses.length()").value(2))
                .andExpect(jsonPath("$.resume").doesNotExist());
    }

    @Test
    void theCourseWorldComesFromThePublishedVersionAndTheResumeNamesTheModule() throws Exception {
        // Chưa chọn thế giới: null (web tự chọn theo id khoá). Học tiếp kèm tên chặng.
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses[0].course.world").doesNotExist())
                .andExpect(jsonPath("$.resume.world").doesNotExist())
                .andExpect(jsonPath("$.resume.moduleTitle").value("Unit 1"));

        // Studio chọn thế giới: cây nháp có ngay, học sinh chỉ thấy sau khi xuất bản lại (như tên khoá).
        send(patch("/api/admin/courses/" + courseA2), "a", ownerA, Map.of("title", "Movers", "world", "ocean")).andExpect(status().isOk())
                .andExpect(jsonPath("$.world").value("ocean")).andExpect(jsonPath("$.hasUnpublishedChanges").value(true));
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(jsonPath("$.courses[0].course.world").doesNotExist());
        send(post("/api/admin/courses/" + courseA2 + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());
        mvc.perform(getS("/api/student/home", anna, "a"))
                .andExpect(jsonPath("$.courses[0].course.world").value("ocean"))
                .andExpect(jsonPath("$.resume.world").value("ocean"));

        // Đổi tên không gửi world: giữ nguyên. Thế giới lạ: 400, không đổi gì.
        send(patch("/api/admin/courses/" + courseA2), "a", ownerA, Map.of("title", "Movers 2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.world").value("ocean"));
        send(patch("/api/admin/courses/" + courseA2), "a", ownerA, Map.of("title", "Movers", "world", "mars")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT world FROM courses WHERE id = ?", String.class, courseA2)).isEqualTo("ocean");
    }

    @Test
    void openingTheHomeNeverClaimsTheLearningDevice() throws Exception {
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk());
        mvc.perform(getS("/api/student/centers", anna, "a")).andExpect(status().isOk());
        // Cổng "máy đang học" (StudentDevices.requireActive) chưa bị chạm: chưa có máy đang học, chưa máy nào "đã học".
        assertThat(jdbc.queryForObject("SELECT active_device_id FROM students WHERE id = ?", UUID.class, anna.studentId())).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM devices WHERE first_learned_at IS NOT NULL", Long.class)).isZero();
    }

    @Test
    void theCenterMenuListsOnlyTheStudentsOwnCentersAndMarksTheCurrentOne() throws Exception {
        mvc.perform(getS("/api/student/centers", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                // hạn xa nhất trước: A (60 ngày) rồi B (10 ngày)
                .andExpect(jsonPath("$[0].slug").value("center-a"))
                .andExpect(jsonPath("$[0].appName").value("Lớp Vui"))
                .andExpect(jsonPath("$[0].primaryColor").value("#074694"))
                .andExpect(jsonPath("$[0].current").value(true))
                .andExpect(jsonPath("$[0].activeCourses").value(2))
                .andExpect(jsonPath("$[1].slug").value("center-b"))
                .andExpect(jsonPath("$[1].appName").value("Center center-b"))
                .andExpect(jsonPath("$[1].current").value(false))
                .andExpect(jsonPath("$[1].activeCourses").value(1));
        // Từ trang của B thì B là trung tâm hiện tại.
        mvc.perform(getS("/api/student/centers", anna, "b")).andExpect(jsonPath("$[0].current").value(false)).andExpect(jsonPath("$[1].current").value(true));
        // Không lộ gì ngoài hiển thị: không số dư, trạng thái credit, thành viên.
        String body = mvc.perform(getS("/api/student/centers", anna, "a")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("credit").doesNotContain("email").doesNotContain("member");

        // Khoá hết hạn hết: vẫn liệt kê để nhắc nhập mã, activeCourses = 0.
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE center_id = ?", centerB);
        mvc.perform(getS("/api/student/centers", anna, "a")).andExpect(jsonPath("$[1].activeCourses").value(0));
    }

    @Test
    void studentsOnlySeeTheirOwnDataAndMustBeLoggedIn() throws Exception {
        StudentFixtures.Browser bob = students.loginWithPhone("+84987654321", null);
        submit(anna, "a", courseA1, activity1).andExpect(status().isOk());
        // Bob không có khoá nào: trống, không thấy trung tâm hay tiến độ của Anna.
        mvc.perform(getS("/api/student/home", bob, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses.length()").value(0)).andExpect(jsonPath("$.resume").doesNotExist());
        mvc.perform(getS("/api/student/centers", bob, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(get("/api/student/home").header("X-Forwarded-Host", "center-a.app.moovpark.com")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/centers").header("X-Forwarded-Host", "center-a.app.moovpark.com")).andExpect(status().isUnauthorized());
        // Host không phải trung tâm: trang chủ 404, không đoán được trung tâm.
        mvc.perform(getS("/api/student/home", anna, "zzz")).andExpect(status().isNotFound());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private UUID lessonOfMovers() {
        return lessonId(courseA2, 0);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private ResultActions submit(StudentFixtures.Browser by, String suffix, UUID course, UUID activityId) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"a\"]}}"));
    }

    private void enroll(StudentFixtures.Browser student, UUID center, UUID course, String endExpression) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', " + endExpression + ")",
                student.studentId(), center, course);
    }

    /** Tạo khoá có {@code lessons} bài học (mỗi bài một MCQ, đáp án đúng "a") và xuất bản. */
    private UUID course(String suffix, Cookie by, String title, int lessons) throws Exception {
        UUID course = UUID.fromString(body(send(post("/api/admin/courses"), suffix, by, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(send(post("/api/admin/courses/" + course + "/modules"), suffix, by, Map.of("title", "Unit 1")).andExpect(status().isCreated()))
                .at("/modules/0/id").asText());
        for (int i = 0; i < lessons; i++) {
            JsonNode tree = body(send(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), suffix, by,
                    Map.of("title", "Bài " + (i + 1), "kind", "STANDARD")).andExpect(status().isCreated()));
            UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/" + i + "/id").asText());
            send(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), suffix, by,
                    Map.of("type", "MCQ", "title", "Chọn", "content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Đề\"}],"
                            + "\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}"))).andExpect(status().isCreated());
        }
        send(post("/api/admin/courses/" + course + "/publish"), suffix, by, Map.of()).andExpect(status().isOk());
        return course;
    }

    private UUID lessonId(UUID course, int index) {
        return jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? ORDER BY position OFFSET ? LIMIT 1", UUID.class, course, index);
    }

    private UUID activityId(UUID course, int lessonIndex) {
        return jdbc.queryForObject("SELECT a.id FROM activities a JOIN lessons l ON l.id = a.lesson_id WHERE a.course_id = ? ORDER BY l.position OFFSET ? LIMIT 1",
                UUID.class, course, lessonIndex);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
