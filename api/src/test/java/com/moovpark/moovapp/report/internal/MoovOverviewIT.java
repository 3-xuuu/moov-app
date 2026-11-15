package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.testsupport.RecordingOtpSender;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import com.moovpark.moovapp.testsupport.QueryCounter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tổng quan Moov admin (B10, A5, plan mục 4.10, Figma V6-08): trung tâm, mã, học sinh, tiền nạp, mức nạp tối thiểu. */
@SpringBootTest
@AutoConfigureMockMvc
class MoovOverviewIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    RecordingOtpSender otpSender;

    StaffFixtures staff;
    StudentFixtures students;

    String originalMinTopup;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, otpSender);
        originalMinTopup = jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'min_topup'", String.class);
        jdbc.update("UPDATE platform_settings SET value = '{\"period\": \"MONTH\", \"credits\": 50, \"grace_days\": 30}' WHERE key = 'min_topup'");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'min_topup'", originalMinTopup);
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
    }

    @Test
    void overviewCountsCentersCodesStudentsTopUpsAndCentersBehindOnTheMinimumTopUp() throws Exception {
        UUID centerA = staff.createCenter("overview-a");
        UUID centerB = staff.createCenter("overview-b");
        UUID late = staff.createCenter("overview-late");
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerB);
        jdbc.update("UPDATE centers SET min_topup_exempt = true WHERE id = ?", centerA);
        // Tạo 70 ngày trước, chưa nạp: kỳ đầu hết hạn (1 tháng + 30 ngày) rồi.
        jdbc.update("UPDATE centers SET created_at = now() - interval '70 days' WHERE id = ?", late);
        UUID owner = staff.createStaff("owner-overview@example.com", "NONE");
        staff.addMember(centerA, owner, "OWNER", "ACTIVE");
        students.loginWithPhone("+84912345678", null);
        students.loginWithPhone("+84987654321", null);

        UUID course = jdbc.queryForObject("""
                        INSERT INTO courses (center_id, title, created_by) VALUES (?, 'Khoá', ?) RETURNING id""",
                UUID.class, centerA, owner);
        UUID batch = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO code_batches (id, center_id, course_id, request_id, quantity, duration_months, validity_from,
                                                  course_source, credit_per_code, created_by)
                        VALUES (?, ?, ?, ?, 2, 12, 'ACTIVATION', 'OWN', 1, ?)""",
                batch, centerA, course, UUID.randomUUID(), owner);
        jdbc.update("""
                        INSERT INTO activation_codes (id, center_id, batch_id, seq, code, status, activated_at)
                        VALUES (gen_random_uuid(), ?, ?, 1, '23456789ABCDEFGH', 'ACTIVATED', now()),
                               (gen_random_uuid(), ?, ?, 2, '23456789ABCDEFGJ', 'AVAILABLE', NULL)""",
                centerA, batch, centerA, batch);
        UUID student = jdbc.queryForObject("SELECT id FROM students ORDER BY created_at LIMIT 1", UUID.class);
        jdbc.update("""
                        INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end)
                        VALUES (?, ?, ?, now(), now() + interval '30 days')""", student, centerA, course);
        order(centerA, owner, 100, "PAID");
        order(centerA, owner, 300, "PAID");
        order(centerA, owner, 200, "PENDING");

        StaffFixtures.Admin admin = staff.newAdmin();
        mvc.perform(get("/api/moov-admin/overview").header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").isNotEmpty())
                .andExpect(jsonPath("$.centers.total").value(3))
                .andExpect(jsonPath("$.centers.active").value(2))
                .andExpect(jsonPath("$.centers.suspended").value(1))
                .andExpect(jsonPath("$.centers.closed").value(0))
                .andExpect(jsonPath("$.centers.exempt").value(1))
                .andExpect(jsonPath("$.codes.batches").value(1))
                .andExpect(jsonPath("$.codes.created").value(2))
                .andExpect(jsonPath("$.codes.createdThisMonth").value(2))
                .andExpect(jsonPath("$.codes.activated").value(1))
                .andExpect(jsonPath("$.students.total").value(2))
                .andExpect(jsonPath("$.students.newLast7Days").value(2))
                .andExpect(jsonPath("$.students.learning").value(1))
                .andExpect(jsonPath("$.topups.months.length()").value(6))
                .andExpect(jsonPath("$.topups.months[5].credits").value(400))
                .andExpect(jsonPath("$.topups.months[5].amountVnd").value(400_000))
                .andExpect(jsonPath("$.topups.months[5].orders").value(2))
                .andExpect(jsonPath("$.topups.months[0].credits").value(0))
                .andExpect(jsonPath("$.topups.pending").value(1))
                // Chỉ trung tâm ACTIVE, không miễn, còn thiếu: overview-late (A được miễn, B tạm khoá).
                .andExpect(jsonPath("$.minTopup.total").value(1))
                .andExpect(jsonPath("$.minTopup.graceDays").value(30))
                .andExpect(jsonPath("$.minTopup.items[0].slug").value("overview-late"))
                .andExpect(jsonPath("$.minTopup.items[0].overdue").value(true))
                .andExpect(jsonPath("$.minTopup.items[0].shortfall").value(50))
                .andExpect(jsonPath("$.minTopup.items[0].daysLeft").value(lessThanOrEqualTo(-8)));
    }

    @Test
    void aCenterDueSoonIsListedButOneDueLaterIsNot() throws Exception {
        UUID soon = staff.createCenter("overview-soon");
        UUID later = staff.createCenter("overview-later");
        // Hạn = ngày tạo + 1 tháng + 30 ngày: tạo 50 ngày trước thì hạn còn khoảng 10 ngày; tạo hôm nay thì còn khoảng 60.
        jdbc.update("UPDATE centers SET created_at = now() - interval '50 days' WHERE id = ?", soon);
        jdbc.update("UPDATE centers SET created_at = now() WHERE id = ?", later);

        StaffFixtures.Admin admin = staff.newAdmin();
        mvc.perform(get("/api/moov-admin/overview").cookie(admin.cookie()))
                .andExpect(jsonPath("$.minTopup.total").value(1))
                .andExpect(jsonPath("$.minTopup.items[0].slug").value("overview-soon"))
                .andExpect(jsonPath("$.minTopup.items[0].overdue").value(false))
                .andExpect(jsonPath("$.minTopup.items[0].deadline").isNotEmpty())
                .andExpect(jsonPath("$.minTopup.items[0].daysLeft").value(allOf(
                        greaterThan(0), lessThanOrEqualTo(12))));

        // Tắt mức nạp tối thiểu: không ai bị liệt kê.
        jdbc.update("UPDATE platform_settings SET value = '{\"period\": \"MONTH\", \"credits\": 0, \"grace_days\": 30}' WHERE key = 'min_topup'");
        mvc.perform(get("/api/moov-admin/overview").cookie(admin.cookie()))
                .andExpect(jsonPath("$.minTopup.total").value(0));
    }

    @Test
    void theOverviewRunsTheSameNumberOfQueriesHowEverManyCenters() throws Exception {
        staff.createCenter("overview-one");
        StaffFixtures.Admin admin = staff.newAdmin();
        int few = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/overview").cookie(admin.cookie())).andExpect(status().isOk()));

        for (int i = 0; i < 4; i++) {
            UUID center = staff.createCenter("overview-more-" + i);
            jdbc.update("UPDATE centers SET created_at = now() - interval '70 days' WHERE id = ?", center);
        }
        int many = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/overview").cookie(admin.cookie()))
                .andExpect(jsonPath("$.minTopup.total").value(4)));

        assertThat(few).as("bộ đếm câu SQL có chạy").isPositive();
        assertThat(many).isEqualTo(few);
    }

    /** Đơn nạp chèn thẳng (1.000 VND/credit); PAID thì trả ngay lúc này. */
    private void order(UUID centerId, UUID createdBy, int credits, String status) {
        jdbc.update("""
                        INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, expires_at, paid_at)
                        VALUES (gen_random_uuid(), ?, gen_random_uuid(), ?, ?, ?, ?, now() + interval '15 minutes',
                                CASE WHEN ? = 'PAID' THEN now() ELSE NULL END)""",
                centerId, credits, credits * 1000L, status, createdBy, status);
    }
}
