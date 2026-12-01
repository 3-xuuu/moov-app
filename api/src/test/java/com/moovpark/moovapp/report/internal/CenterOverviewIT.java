package com.moovpark.moovapp.report.internal;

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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tổng quan của một trung tâm (Figma V5-01): mã theo tháng và theo tuần, học sinh, khoá nhiều học sinh nhất kèm tiến độ trung bình,
 * khoá có thay đổi chưa xuất bản; tách theo trung tâm và theo vai trò.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CenterOverviewIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";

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
    UUID ownerAId;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    UUID[] activities = new UUID[2];

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        ownerAId = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, ownerAId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID teacher = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, teacher, "TEACHER", "ACTIVE");
        teacherA = fixtures.login("teacher-a@example.com");
        UUID ownerBId = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, ownerBId, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);

        course = createCourse("Movers");
        UUID module = UUID.fromString(body(staff(post(base(course) + "/modules"), ownerA, Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff(post(base(course) + "/modules/" + module + "/lessons"), ownerA, Map.of("title", "Bài 1", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        for (int i = 0; i < 2; i++) {
            Map<String, Object> request = new HashMap<>();
            request.put("type", "MCQ");
            request.put("title", "Bài tập");
            request.put("content", json.readTree(MCQ));
            staff(post(base(course) + "/lessons/" + lesson + "/activities"), ownerA, request).andExpect(status().isCreated());
        }
        staff(post(base(course) + "/publish"), ownerA, Map.of()).andExpect(status().isOk());
        var ids = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position", UUID.class, lesson);
        activities[0] = ids.get(0);
        activities[1] = ids.get(1);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void anEmptyCenterShowsZerosAndFullEmptyWeeks() throws Exception {
        staff(get("/api/admin/overview"), ownerB, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.codes.issuedThisMonth").value(0)).andExpect(jsonPath("$.codes.issuedLastMonth").value(0))
                .andExpect(jsonPath("$.codes.activatedThisMonth").value(0)).andExpect(jsonPath("$.codes.unsent").value(0))
                .andExpect(jsonPath("$.students.learning").value(0)).andExpect(jsonPath("$.students.newLast7Days").value(0))
                .andExpect(jsonPath("$.weeks.length()").value(10)).andExpect(jsonPath("$.weeks[9].issued").value(0))
                .andExpect(jsonPath("$.topCourses.length()").value(0)).andExpect(jsonPath("$.unpublishedCourses").value(0))
                // Trung tâm mới: chưa làm bước "Bắt đầu" nào.
                .andExpect(jsonPath("$.onboarding.hasCourse").value(false)).andExpect(jsonPath("$.onboarding.published").value(false)).andExpect(jsonPath("$.onboarding.hasLogo").value(false))
                .andExpect(jsonPath("$.onboarding.funded").value(false)).andExpect(jsonPath("$.onboarding.hasBatch").value(false));
    }

    /** C2: thẻ "Bắt đầu" tính từ dữ liệu thật, từng bước một. Trung trâm A đã có khoá đã xuất bản (setUp), các bước còn lại làm dần. */
    @Test
    void onboardingStepsTurnOnOneByOne() throws Exception {
        java.util.function.Supplier<JsonNode> onboarding = () -> {
            try {
                return body(staff(get("/api/admin/overview"), teacherA, null).andExpect(status().isOk())).get("onboarding");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        JsonNode first = onboarding.get();
        assertThat(first.get("hasCourse").asBoolean()).isTrue();
        assertThat(first.get("published").asBoolean()).isTrue();
        assertThat(first.get("hasLogo").asBoolean()).isFalse();
        assertThat(first.get("funded").asBoolean()).isFalse();
        assertThat(first.get("hasBatch").asBoolean()).isFalse();

        jdbc.update("UPDATE centers SET logo_url = 'https://example.test/logo.png' WHERE id = ?", centerA);
        assertThat(onboarding.get().get("hasLogo").asBoolean()).isTrue();
        // Có số dư (kể cả cộng tay) cũng tính là đã nạp.
        jdbc.update("UPDATE centers SET credit_balance = 5 WHERE id = ?", centerA);
        assertThat(onboarding.get().get("funded").asBoolean()).isTrue();
        jdbc.update("UPDATE centers SET credit_balance = 0 WHERE id = ?", centerA);
        assertThat(onboarding.get().get("funded").asBoolean()).isFalse();
        jdbc.update("INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, idempotency_key) VALUES (?, 'TOPUP', 10, 10, 'onboarding-test')", centerA);
        assertThat(onboarding.get().get("funded").asBoolean()).as("đã từng nạp").isTrue();
        batch(1, "now()");
        assertThat(onboarding.get().get("hasBatch").asBoolean()).isTrue();
        // Khoá nháp chưa xuất bản không đổi bước "đã xuất bản" khi đã có khoá xuất bản.
        createCourse("Nháp");
        assertThat(onboarding.get().get("published").asBoolean()).isTrue();
        // Không lẫn sang trung tâm khác.
        JsonNode other = body(staff(get("/api/admin/overview"), ownerB, null).andExpect(status().isOk())).get("onboarding");
        assertThat(other.get("hasCourse").asBoolean()).isFalse();
        assertThat(other.get("hasLogo").asBoolean()).isFalse();
    }

    @Test
    void theOverviewCountsCodesStudentsAndAverageProgress() throws Exception {
        UUID batch = batch(10, "now()");
        batch(4, "date_trunc('month', now()) - interval '10 days'");
        code(batch, 1, "ABCD2345EFGH6789", "ACTIVATED", false);
        code(batch, 2, "ABCD2345EFGH678A", "ACTIVATED", false);
        code(batch, 3, "ABCD2345EFGH678B", "AVAILABLE", true);
        code(batch, 4, "ABCD2345EFGH678C", "AVAILABLE", false);
        code(batch, 5, "ABCD2345EFGH678D", "CANCELLED", false);
        enroll(anna, "now() + interval '30 days'");
        enroll(bob, "now() + interval '30 days'");
        submit(anna, activities[0]);
        submit(anna, activities[1]);
        createCourse("Chưa xuất bản");

        for (Cookie viewer : new Cookie[]{teacherA, ownerA}) {
            staff(get("/api/admin/overview"), viewer, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.codes.issuedThisMonth").value(10)).andExpect(jsonPath("$.codes.issuedLastMonth").value(4))
                    // hai mã đã kích hoạt; một mã AVAILABLE chưa gửi (mã đã gửi, đã huỷ không tính)
                    .andExpect(jsonPath("$.codes.activatedThisMonth").value(2)).andExpect(jsonPath("$.codes.unsent").value(1))
                    .andExpect(jsonPath("$.students.learning").value(2)).andExpect(jsonPath("$.students.newLast7Days").value(2))
                    .andExpect(jsonPath("$.weeks.length()").value(10)).andExpect(jsonPath("$.weeks[9].issued").value(10))
                    .andExpect(jsonPath("$.weeks[9].activated").value(2))
                    .andExpect(jsonPath("$.topCourses.length()").value(1)).andExpect(jsonPath("$.topCourses[0].title").value("Movers"))
                    .andExpect(jsonPath("$.topCourses[0].students").value(2))
                    // Anna làm 2/2 bài, Bob 0/2: trung bình 50%
                    .andExpect(jsonPath("$.topCourses[0].averageProgress").value(0.5))
                    .andExpect(jsonPath("$.unpublishedCourses").value(1));
        }
    }

    @Test
    void expiredEnrollmentsDoNotCountAsLearning() throws Exception {
        enroll(anna, "now() + interval '30 days'");
        enroll(bob, "now() - interval '2 days'");
        staff(get("/api/admin/overview"), ownerA, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.students.learning").value(1)).andExpect(jsonPath("$.topCourses[0].students").value(1));
    }

    @Test
    void aCourseRemovedByMoovAdminLeavesTheTopList() throws Exception {
        enroll(anna, "now() + interval '30 days'");
        jdbc.update("UPDATE courses SET removed_at = now() WHERE id = ?", course);
        staff(get("/api/admin/overview"), ownerA, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.topCourses.length()").value(0)).andExpect(jsonPath("$.today").isString());
    }

    @Test
    void theCourseListCanCarryDraftCountsAndPublishState() throws Exception {
        createCourse("Chưa xuất bản");
        staff(get("/api/admin/courses?details=true"), teacherA, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                // Mới tạo: nháp (chưa xuất bản), 0 chặng.
                .andExpect(jsonPath("$.items[0].title").value("Chưa xuất bản")).andExpect(jsonPath("$.items[0].publishedAt").doesNotExist())
                .andExpect(jsonPath("$.items[0].hasUnpublishedChanges").value(true)).andExpect(jsonPath("$.items[0].modules").value(0))
                // Movers: đã xuất bản, không sửa gì sau đó.
                .andExpect(jsonPath("$.items[1].title").value("Movers")).andExpect(jsonPath("$.items[1].publishedAt").exists())
                .andExpect(jsonPath("$.items[1].hasUnpublishedChanges").value(false)).andExpect(jsonPath("$.items[1].modules").value(1))
                .andExpect(jsonPath("$.items[1].lessons").value(1)).andExpect(jsonPath("$.items[1].activities").value(2));
        staff(get("/api/admin/courses"), teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.items[1].activities").doesNotExist());
    }

    @Test
    void courseSizesCountOnlyActiveStudentsOfThisCenter() throws Exception {
        enroll(anna, "now() + interval '30 days'");
        enroll(bob, "now() - interval '2 days'");
        staff(get("/api/admin/reports/courses"), teacherA, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].courseId").value(course.toString()))
                .andExpect(jsonPath("$[0].students").value(1));
        staff(get("/api/admin/reports/courses"), ownerB, null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void numbersNeverCrossCenters() throws Exception {
        batch(10, "now()");
        enroll(anna, "now() + interval '30 days'");
        staff(get("/api/admin/overview"), ownerB, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.codes.issuedThisMonth").value(0)).andExpect(jsonPath("$.students.learning").value(0))
                .andExpect(jsonPath("$.topCourses.length()").value(0)).andExpect(jsonPath("$.unpublishedCourses").value(0));
        // Chủ trung tâm B không vào được host của trung tâm A.
        mvc.perform(get("/api/admin/overview").header("X-Forwarded-Host", host("a")).cookie(ownerB)).andExpect(status().isForbidden());
    }

    @Test
    void studentsAndAnonymousCannotRead() throws Exception {
        mvc.perform(get("/api/admin/overview").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/overview").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private static String base(UUID courseId) {
        return "/api/admin/courses/" + courseId;
    }

    private UUID createCourse(String title) throws Exception {
        return UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
    }

    private UUID batch(int quantity, String createdAtExpression) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO code_batches (id, center_id, course_id, request_id, quantity, duration_months, validity_from, course_source, credit_per_code, created_by, created_at)"
                + " VALUES (?, ?, ?, ?, ?, 6, 'ACTIVATION', 'OWN', 1, ?, " + createdAtExpression + ")", id, centerA, course, UUID.randomUUID(), quantity, ownerAId);
        return id;
    }

    private void code(UUID batch, int seq, String code, String status, boolean sent) {
        boolean activated = status.equals("ACTIVATED");
        boolean cancelled = status.equals("CANCELLED");
        jdbc.update("INSERT INTO activation_codes (id, center_id, batch_id, seq, code, status, activated_at, cancelled_at, sent_at, sent_count)"
                        + " VALUES (?, ?, ?, ?, ?, ?, " + (activated ? "now()" : "NULL") + ", " + (cancelled ? "now()" : "NULL") + ", "
                        + (sent ? "now()" : "NULL") + ", " + (sent ? "1" : "0") + ")",
                UUID.randomUUID(), centerA, batch, seq, code, status);
    }

    private void enroll(StudentFixtures.Browser student, String endExpression) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '5 days', " + endExpression + ")",
                student.studentId(), centerA, course);
    }

    private void submit(StudentFixtures.Browser student, UUID activityId) throws Exception {
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(student.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"a\"]}}")).andExpect(status().isOk());
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, Object body) throws Exception {
        // Mỗi người gọi host của chính trung tâm mình.
        String suffix = by == ownerB ? "b" : "a";
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
