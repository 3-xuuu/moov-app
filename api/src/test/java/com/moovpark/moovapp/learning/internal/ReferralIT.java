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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mời bạn (B23): mã mời, dùng mã (các cổng: mã sai, tự mời, đã học, vòng, đã dùng mã, trần mỗi tháng, hạn mức), thưởng cho cả hai khi bạn học xong bài học đầu tiên và chỉ MỘT lần,
 * dữ liệu tách theo trung tâm, danh sách chỉ lộ biệt danh và trạng thái.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReferralIT {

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
    UUID centerB;
    UUID ownerId;
    Cookie ownerA;
    UUID course;
    UUID courseB;
    /** Hai bài tập của MỘT bài học: bài học xong khi cả hai đã làm. */
    final List<UUID> activities = new ArrayList<>();
    StudentFixtures students;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    StudentFixtures.Browser cara;
    StudentFixtures.Browser dan;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerId = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, ownerId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
        cara = students.login("student3@example.com", null);
        dan = students.login("student4@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Starters")).andExpect(status().isCreated())).get("id").asText());
        JsonNode tree = body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated()));
        UUID module = UUID.fromString(tree.get("modules").get(0).get("id").asText());
        staff(post(base() + "/modules/" + module + "/lessons"), Map.of("title", "Bài", "kind", "STANDARD")).andExpect(status().isCreated());
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, module);
        for (int i = 0; i < 2; i++) {
            staff(post(base() + "/lessons/" + lesson + "/activities"), Map.of("type", "MCQ", "title", "Câu " + (i + 1), "content", json.readTree(MCQ))).andExpect(status().isCreated());
        }
        activities.addAll(jdbc.queryForList("SELECT id FROM activities WHERE course_id = ? ORDER BY position", UUID.class, course));
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        for (StudentFixtures.Browser student : List.of(anna, bob, cara, dan)) {
            enroll(student, centerA, course);
        }
        // Một khoá ở trung tâm B (không cần xuất bản: chỉ để có quyền học ở đó).
        courseB = jdbc.queryForObject("INSERT INTO courses (center_id, title, created_by) VALUES (?, 'Khoá B', ?) RETURNING id", UUID.class, centerB, ownerId);
    }

    @AfterEach
    void cleanUp() {
        Map.of("referral.energy", "100", "referral.max_per_month", "10", "referral.claims_per_hour", "20")
                .forEach((key, value) -> jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key));
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Mã mời ────────────────────────────────────────────────────────────────

    @Test
    void theInviteCodeIsMadeOnFirstViewAndStaysTheSame() throws Exception {
        JsonNode first = body(view(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.energyPerInvite").value(100)).andExpect(jsonPath("$.maxPerMonth").value(10))
                .andExpect(jsonPath("$.usedThisMonth").value(0)).andExpect(jsonPath("$.invited.length()").value(0)));
        String code = first.get("code").asText();
        assertThat(code).matches("[A-Z2-9]{8}");
        assertThat(body(view(anna, "a")).get("code").asText()).isEqualTo(code);
        assertThat(count("referral_codes")).isEqualTo(1);
        // Mỗi em một mã riêng.
        assertThat(body(view(bob, "a")).get("code").asText()).isNotEqualTo(code);
    }

    @Test
    void aStudentWithoutAnyEnrollmentHereHasNoCodeAndCannotClaim() throws Exception {
        StudentFixtures.Browser outsider = students.login("student9@example.com", null);
        view(outsider, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        String code = codeOf(anna);
        claim(outsider, "a", code).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        assertThat(count("referrals")).isZero();
        // Chưa đăng nhập.
        mvc.perform(get("/api/student/referrals").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    // ── Dùng mã và thưởng ────────────────────────────────────────────────────

    @Test
    void theRewardGoesToBothWhenTheFriendFinishesTheFirstLessonAndOnlyOnce() throws Exception {
        nickname(bob, centerA, "Bob");
        String code = codeOf(anna);
        // Gõ thường, thừa khoảng trắng vẫn được.
        claim(bob, "a", "  " + code.toLowerCase() + " ").andExpect(status().isOk()).andExpect(jsonPath("$.energy").value(100));

        view(anna, "a").andExpect(jsonPath("$.usedThisMonth").value(1)).andExpect(jsonPath("$.invited.length()").value(1)).andExpect(jsonPath("$.invited[0].nickname").value("Bob"))
                .andExpect(jsonPath("$.invited[0].status").value("PENDING"));
        assertThat(energy(anna)).isZero();
        assertThat(energy(bob)).isZero();

        // Xong một bài tập chưa phải xong bài học.
        submit(bob, activities.get(0), "a");
        assertThat(referralStatus(bob)).isEqualTo("PENDING");
        assertThat(energy(anna)).isZero();
        submit(bob, activities.get(1), "a");
        assertThat(referralStatus(bob)).isEqualTo("COMPLETED");
        assertThat(energy(bob)).isEqualTo(100);
        assertThat(energy(anna)).isEqualTo(100);

        UUID referral = jdbc.queryForObject("SELECT id FROM referrals WHERE invitee_id = ?", UUID.class, bob.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'REFERRAL' AND idempotency_key = ?", Integer.class, "referral:" + referral)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT delta FROM energy_ledger WHERE kind = 'REFERRAL' AND student_id = ?", Integer.class, anna.studentId())).isEqualTo(100);
        assertThat(jdbc.queryForObject("SELECT energy FROM referrals WHERE id = ?", Integer.class, referral)).isEqualTo(100);

        // Làm lại bài học, hay bấm nộp lại: không thưởng lần hai.
        submit(bob, activities.get(0), "a");
        submit(bob, activities.get(1), "a");
        assertThat(energy(bob)).isEqualTo(100);
        assertThat(energy(anna)).isEqualTo(100);
        assertThat(count("energy_ledger WHERE kind = 'REFERRAL'")).isEqualTo(2);
        view(anna, "a").andExpect(jsonPath("$.invited[0].status").value("COMPLETED"));
    }

    @Test
    void theInviterWhoNeverHadAStatsRowStillGetsTheRewardAndTheLedgerMatchesTheBalance() throws Exception {
        String code = codeOf(anna);
        assertThat(count("student_stats WHERE student_id = '" + anna.studentId() + "'")).isZero();
        claim(bob, "a", code).andExpect(status().isOk());
        submit(bob, activities.get(0), "a");
        submit(bob, activities.get(1), "a");
        for (StudentFixtures.Browser student : List.of(anna, bob)) {
            assertThat(jdbc.queryForObject("SELECT energy_balance FROM student_stats WHERE student_id = ? AND center_id = ?", Integer.class, student.studentId(), centerA)).isEqualTo(100);
            assertThat(jdbc.queryForObject("SELECT coalesce(sum(delta), 0) FROM energy_ledger WHERE student_id = ? AND center_id = ?", Integer.class, student.studentId(), centerA)).isEqualTo(100);
        }
    }

    @Test
    void anInviteeWhoCompletesWithoutAReferralChangesNothingAndAZeroRewardStillCompletesIt() throws Exception {
        // Em không được mời học xong bài học: không có dòng sổ nào.
        submit(cara, activities.get(0), "a");
        submit(cara, activities.get(1), "a");
        assertThat(count("energy_ledger WHERE kind = 'REFERRAL'")).isZero();

        jdbc.update("UPDATE platform_settings SET value = CAST('0' AS jsonb) WHERE key = 'referral.energy'");
        claim(bob, "a", codeOf(anna)).andExpect(status().isOk()).andExpect(jsonPath("$.energy").value(0));
        submit(bob, activities.get(0), "a");
        submit(bob, activities.get(1), "a");
        assertThat(referralStatus(bob)).isEqualTo("COMPLETED");
        assertThat(count("energy_ledger WHERE kind = 'REFERRAL'")).isZero();
    }

    @Test
    void theRewardUsesTheSettingAtTheMomentTheLessonIsFinished() throws Exception {
        // Đổi setting sau khi bạn đã dùng mã: thưởng theo giá trị lúc hoàn thành (và ghi đúng số đó vào dòng lượt mời).
        claim(bob, "a", codeOf(anna)).andExpect(status().isOk()).andExpect(jsonPath("$.energy").value(100));
        jdbc.update("UPDATE platform_settings SET value = CAST('50' AS jsonb) WHERE key = 'referral.energy'");
        submit(bob, activities.get(0), "a");
        submit(bob, activities.get(1), "a");
        assertThat(energy(anna)).isEqualTo(50);
        assertThat(energy(bob)).isEqualTo(50);
    }

    // ── Các cổng của việc dùng mã ────────────────────────────────────────────

    @Test
    void anUnknownMalformedOrOtherCentersCodeIsTheSameNotFound() throws Exception {
        String code = codeOf(anna);
        enroll(bob, centerB, courseB);
        // Mã của trung tâm A dùng ở trung tâm B: như mã sai.
        claim(bob, "b", code).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REFERRAL_CODE_INVALID"));
        claim(bob, "a", "ZZZZZZZZ").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REFERRAL_CODE_INVALID"));
        claim(bob, "a", "abc").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REFERRAL_CODE_INVALID"));
        claim(bob, "a", "O0I1L1O0").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REFERRAL_CODE_INVALID"));
        send("/api/student/referrals", bob, "a", "{\"code\":\"\"}").andExpect(status().isBadRequest());
        assertThat(count("referrals")).isZero();
    }

    @Test
    void youCannotInviteYourselfNorUseTwoCodesNorReuseOnceYouHaveStarted() throws Exception {
        String annaCode = codeOf(anna);
        claim(anna, "a", annaCode).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REFERRAL_SELF"));

        claim(bob, "a", annaCode).andExpect(status().isOk());
        claim(bob, "a", annaCode).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFERRAL_ALREADY_USED"));
        claim(bob, "a", codeOf(cara)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFERRAL_ALREADY_USED"));
        assertThat(jdbc.queryForObject("SELECT inviter_id FROM referrals WHERE invitee_id = ?", UUID.class, bob.studentId())).isEqualTo(anna.studentId());

        // Dan đã học một bài tập: quá muộn để đổi người mời (không cho tài khoản cũ lấy thưởng).
        submit(dan, activities.get(0), "a");
        claim(dan, "a", annaCode).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFERRAL_TOO_LATE"));
        assertThat(count("referrals")).isEqualTo(1);
    }

    @Test
    void twoStudentsCannotInviteEachOther() throws Exception {
        claim(bob, "a", codeOf(anna)).andExpect(status().isOk());
        // Bob được Anna mời. Anna dùng mã của Bob thì thành vòng hai.
        claim(anna, "a", codeOf(bob)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFERRAL_CYCLE"));
        // Một người thứ ba thì được.
        claim(cara, "a", codeOf(bob)).andExpect(status().isOk());
        assertThat(count("referrals")).isEqualTo(2);
    }

    @Test
    void theMonthlyCapCountsPendingAndCompletedInvitesThisMonthOnly() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = CAST('2' AS jsonb) WHERE key = 'referral.max_per_month'");
        String code = codeOf(anna);
        // Một lượt mời của tháng trước không tính.
        jdbc.update("INSERT INTO referrals (center_id, inviter_id, invitee_id, created_at) VALUES (?, ?, ?, now() - interval '40 days')", centerA, anna.studentId(), students.login("student8@example.com", null).studentId());
        claim(bob, "a", code).andExpect(status().isOk());
        claim(cara, "a", code).andExpect(status().isOk());
        claim(dan, "a", code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFERRAL_LIMIT"));
        view(anna, "a").andExpect(jsonPath("$.usedThisMonth").value(2)).andExpect(jsonPath("$.maxPerMonth").value(2)).andExpect(jsonPath("$.invited.length()").value(3));
        // Người mời khác không bị ảnh hưởng.
        claim(dan, "a", codeOf(bob)).andExpect(status().isOk());
    }

    @Test
    void friendsClaimingTheLastSeatAtTheSameTimeOnlyOneGetsIt() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = CAST('1' AS jsonb) WHERE key = 'referral.max_per_month'");
        String code = codeOf(anna);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (StudentFixtures.Browser friend : List.of(bob, cara, dan)) {
                results.add(pool.submit(() -> {
                    go.await();
                    return claim(friend, "a", code).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("referrals")).isEqualTo(1);
    }

    @Test
    void usingCodesIsRateLimitedPerStudentAndCountsWrongOnes() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = CAST('3' AS jsonb) WHERE key = 'referral.claims_per_hour'");
        for (int i = 0; i < 3; i++) {
            claim(bob, "a", "ZZZZZZZ" + (2 + i)).andExpect(status().isNotFound());
        }
        claim(bob, "a", "ZZZZZZZ9").andExpect(status().isTooManyRequests());
        claim(cara, "a", "ZZZZZZZZ").andExpect(status().isNotFound());
    }

    // ── Riêng tư và tách trung tâm ───────────────────────────────────────────

    @Test
    void theInviteListShowsOnlyNicknameStatusAndDateAndOtherCentersSeeNothing() throws Exception {
        nickname(bob, centerA, "Bob");
        claim(bob, "a", codeOf(anna)).andExpect(status().isOk());
        claim(cara, "a", codeOf(anna)).andExpect(status().isOk());
        JsonNode view = body(view(anna, "a").andExpect(status().isOk()));
        assertThat(view.get("invited").size()).isEqualTo(2);
        for (JsonNode item : view.get("invited")) {
            assertThat(item.fieldNames()).toIterable().containsExactlyInAnyOrder("nickname", "status", "createdAt");
        }
        // Em chưa đặt biệt danh: nickname null (không lộ gì khác).
        assertThat(view.toString()).doesNotContain(bob.studentId().toString()).doesNotContain(cara.studentId().toString());
        assertThat(view.get("invited").findValuesAsText("nickname")).contains("Bob");

        // Cùng em, trung tâm khác: mã riêng, không có lượt mời nào.
        enroll(anna, centerB, courseB);
        JsonNode other = body(view(anna, "b").andExpect(status().isOk()).andExpect(jsonPath("$.invited.length()").value(0)).andExpect(jsonPath("$.usedThisMonth").value(0)));
        assertThat(other.get("code").asText()).isNotEqualTo(view.get("code").asText());
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    private String codeOf(StudentFixtures.Browser student) throws Exception {
        return body(view(student, "a").andExpect(status().isOk())).get("code").asText();
    }

    private String referralStatus(StudentFixtures.Browser invitee) {
        return jdbc.queryForObject("SELECT status FROM referrals WHERE invitee_id = ?", String.class, invitee.studentId());
    }

    private int energy(StudentFixtures.Browser student) {
        return jdbc.query("SELECT energy_balance FROM student_stats WHERE student_id = ? AND center_id = ?", rs -> rs.next() ? rs.getInt(1) : 0, student.studentId(), centerA);
    }

    private long count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndWhere, Long.class);
    }

    private ResultActions view(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(get("/api/student/referrals").header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions claim(StudentFixtures.Browser by, String suffix, String code) throws Exception {
        return send("/api/student/referrals", by, suffix, "{\"code\":\"" + code + "\"}");
    }

    private ResultActions send(String path, StudentFixtures.Browser by, String suffix, String body) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void submit(StudentFixtures.Browser by, UUID activityId, String option) throws Exception {
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"" + option + "\"]}}")).andExpect(status().isOk());
    }

    private void nickname(StudentFixtures.Browser student, UUID center, String nickname) {
        jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname) VALUES (?, ?, ?) ON CONFLICT (student_id, center_id) DO UPDATE SET nickname = EXCLUDED.nickname",
                student.studentId(), center, nickname);
    }

    private void enroll(StudentFixtures.Browser student, UUID center, UUID forCourse) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, forCourse);
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
