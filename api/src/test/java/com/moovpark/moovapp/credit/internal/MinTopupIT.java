package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.testsupport.StaffFixtures;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Job mức nạp tối thiểu (B9): kỳ tính từ ngày tạo trung tâm, credit nạp cộng dồn, nhắc một lần mỗi kỳ, khoá đúng hạn và
 * tự gỡ khi nạp đủ. Kèm endpoint miễn của Moov admin.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MinTopupIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    MinTopupService service;
    @Autowired
    CreditLedger ledger;
    @Autowired
    TransactionTemplate tx;

    StaffFixtures fixtures;
    UUID centerId;
    UUID ownerId;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerId = fixtures.createCenter("min-topup");
        ownerId = fixtures.createStaff("owner-min@example.com", "NONE");
        fixtures.addMember(centerId, ownerId, "OWNER", "ACTIVE");
        setting(50, "MONTH", 30);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void doesNotBlockInTheGraceWindowAndSendsOneReminderPerPeriod() {
        centerCreatedDaysAgo(40);

        MinTopupService.RunResult first = service.runOnce();
        MinTopupService.RunResult second = service.runOnce();

        assertThat(first).isEqualTo(new MinTopupService.RunResult(1, 0, 0, 1));
        assertThat(second).isEqualTo(new MinTopupService.RunResult(1, 0, 0, 0));
        assertThat(blocked()).isFalse();
        assertThat(count("min_topup_reminders")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(StaffNoticeRows.of(jdbc, "MIN_TOPUP_DUE")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-min@example.com").containsEntry("owner_only", true);
            assertThat(row.get("params").toString()).contains("\"periodCredits\"", "\"requiredCredits\": 50", "\"toppedUpCredits\"", "\"deadline\"", "\"blocked\": false");
        });
        assertThat(jdbc.queryForMap("""
                        SELECT to_email, template, locale, payload->>'requiredCredits' AS required,
                               payload->>'blocked' AS blocked
                          FROM email_outbox"""))
                .containsEntry("to_email", "owner-min@example.com")
                .containsEntry("template", MinTopupService.TEMPLATE)
                .containsEntry("locale", "vi")
                .containsEntry("required", "50")
                .containsEntry("blocked", "false");
        assertThat(auditCount("credit.min_topup_block")).isZero();
    }

    @Test
    void blocksAfterTheDeadlineAndUnblocksWhenEnoughCreditsAreToppedUp() {
        centerCreatedDaysAgo(70);

        MinTopupService.RunResult blockedRun = service.runOnce();

        assertThat(blockedRun.blocked()).isEqualTo(1);
        assertThat(blockedRun.reminded()).isEqualTo(1);
        assertThat(blocked()).isTrue();
        assertThat(blockReason()).isEqualTo("MIN_TOPUP");
        assertThat(auditCount("credit.min_topup_block")).isEqualTo(1);
        // Email nói rõ đã khoá, và hạn đã qua.
        assertThat(jdbc.queryForObject("SELECT payload->>'blocked' FROM email_outbox", String.class)).isEqualTo("true");

        topUp(50);

        // Nạp đủ thì mở lại ngay trong transaction cộng credit (Figma V5-16), không chờ job hôm sau.
        assertThat(blocked()).isFalse();
        assertThat(blockReason()).isNull();
        assertThat(auditCount("credit.min_topup_unblock")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT payload->>'trigger' FROM audit_log WHERE action = 'credit.min_topup_unblock'", String.class))
                .isEqualTo("topup");

        MinTopupService.RunResult laterRun = service.runOnce();

        assertThat(laterRun.unblocked()).isZero();
        assertThat(laterRun.blocked()).isZero();
        assertThat(blocked()).isFalse();
        // Kỳ vừa kết thúc vẫn còn thiếu nhưng chưa tới hạn: không khoá lại, không nhắc trùng.
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(count("min_topup_reminders")).isEqualTo(1);
    }

    @Test
    void aTopUpThatIsNotEnoughKeepsTheBlock() {
        centerCreatedDaysAgo(70);
        service.runOnce();

        topUp(20);

        assertThat(blocked()).isTrue();
        assertThat(auditCount("credit.min_topup_unblock")).isZero();
        topUp(30);
        assertThat(blocked()).isFalse();
    }

    @Test
    void aTopUpNeverClearsABlockSetForAnotherReason() {
        jdbc.update("UPDATE centers SET code_issuing_blocked = true, code_issuing_blocked_reason = 'MANUAL' WHERE id = ?", centerId);

        topUp(500);

        assertThat(blocked()).isTrue();
        assertThat(blockReason()).isEqualTo("MANUAL");
    }

    @Test
    void theStatusShowsTheShortfallBeforeAndAfterTheDeadline() {
        centerCreatedDaysAgo(40);
        topUp(10);

        // Kỳ đầu đã kết thúc nhưng còn trong 30 ngày chờ: chưa quá hạn, còn thiếu 40 cho hạn sắp tới.
        assertThat(service.status(service.loadCenter(centerId).orElseThrow())).satisfies(status -> {
            assertThat(status.overdue()).isFalse();
            assertThat(status.shortfall()).isEqualTo(40);
            assertThat(status.toppedUp()).isEqualTo(10);
            assertThat(status.deadline()).isAfter(java.time.LocalDate.now());
        });

        centerCreatedDaysAgo(70);
        assertThat(service.status(service.loadCenter(centerId).orElseThrow())).satisfies(status -> {
            assertThat(status.overdue()).isTrue();
            assertThat(status.shortfall()).isEqualTo(40);
            assertThat(status.deadline()).isBefore(java.time.LocalDate.now());
        });

        topUp(40);
        // Đủ kỳ đã quá hạn: tính tiếp cho kỳ kế tiếp (đã kết thúc ngày 61, hạn ngày 91).
        assertThat(service.status(service.loadCenter(centerId).orElseThrow())).satisfies(status -> {
            assertThat(status.overdue()).isFalse();
            assertThat(status.shortfall()).isEqualTo(50);
        });
    }

    @Test
    void overdueForSeveralPeriodsCountsFromTheFirstUnpaidPeriod() {
        // Tạo 130 ngày trước, mức 50/tháng, chờ 30 ngày: ba kỳ đã quá hạn (hạn khoảng ngày 60, 91, 121). Nạp 50 trả kỳ 1,
        // nên trễ từ hạn của kỳ 2 (tạo + 2 tháng + 30 ngày), không phải hạn của kỳ 3 vừa qua.
        centerCreatedDaysAgo(130);
        topUp(50);

        java.time.LocalDate created = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(130);
        assertThat(service.status(service.loadCenter(centerId).orElseThrow())).satisfies(status -> {
            assertThat(status.overdue()).isTrue();
            assertThat(status.shortfall()).isEqualTo(100);
            assertThat(status.deadline()).isEqualTo(created.plusMonths(2).plusDays(30));
        });
    }

    @Test
    void toppingUpAheadKeepsTheCenterOpenAcrossPeriods() {
        centerCreatedDaysAgo(70);

        topUp(100);

        MinTopupService.RunResult result = service.runOnce();

        assertThat(result.blocked()).isZero();
        assertThat(result.reminded()).isZero();
        assertThat(blocked()).isFalse();
        assertThat(count("email_outbox")).isZero();
    }

    @Test
    void exemptionOrTurningTheRuleOffClearsTheJobBlock() {
        centerCreatedDaysAgo(70);
        service.runOnce();
        assertThat(blocked()).isTrue();

        jdbc.update("UPDATE centers SET min_topup_exempt = true WHERE id = ?", centerId);
        assertThat(service.runOnce().unblocked()).isEqualTo(1);
        assertThat(blocked()).isFalse();

        jdbc.update("UPDATE centers SET min_topup_exempt = false, code_issuing_blocked = true, code_issuing_blocked_reason = 'MIN_TOPUP' WHERE id = ?", centerId);
        setting(0, "MONTH", 30);
        assertThat(service.runOnce().unblocked()).isEqualTo(1);
        assertThat(blocked()).isFalse();
    }

    @Test
    void theJobNeverClearsABlockSetForAnotherReason() {
        centerCreatedDaysAgo(70);
        topUp(100);
        jdbc.update("UPDATE centers SET code_issuing_blocked = true, code_issuing_blocked_reason = NULL WHERE id = ?", centerId);

        service.runOnce();

        assertThat(blocked()).isTrue();
        assertThat(blockReason()).isNull();
    }

    @Test
    void moovAdminCanExemptACenterAndTheBlockIsClearedImmediately() throws Exception {
        centerCreatedDaysAgo(70);
        service.runOnce();
        assertThat(blocked()).isTrue();

        StaffFixtures.Admin admin = fixtures.newAdmin();
        mvc.perform(patch("/api/moov-admin/centers/" + centerId + "/min-topup-exempt")
                        .header("Origin", StaffFixtures.ORIGIN)
                        .cookie(admin.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exempt\":true,\"reason\":\"Trung tâm pilot\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exempt").value(true))
                .andExpect(jsonPath("$.codeIssuingBlocked").value(false));

        assertThat(jdbc.queryForObject("SELECT min_topup_exempt FROM centers WHERE id = ?", Boolean.class, centerId)).isTrue();
        assertThat(blocked()).isFalse();
        assertThat(auditCount("credit.min_topup_exempt")).isEqualTo(1);
    }

    @Test
    void exemptionNeedsAReason() throws Exception {
        StaffFixtures.Admin admin = fixtures.newAdmin();

        mvc.perform(patch("/api/moov-admin/centers/" + centerId + "/min-topup-exempt")
                        .header("Origin", StaffFixtures.ORIGIN)
                        .cookie(admin.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exempt\":true,\"reason\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void setting(int credits, String period, int graceDays) {
        jdbc.update("UPDATE platform_settings SET value = ?::jsonb, updated_at = now() WHERE key = 'min_topup'",
                "{\"period\":\"" + period + "\",\"credits\":" + credits + ",\"grace_days\":" + graceDays + "}");
    }

    private void centerCreatedDaysAgo(int days) {
        jdbc.update("UPDATE centers SET created_at = now() - make_interval(days => ?) WHERE id = ?", days, centerId);
    }

    private void topUp(int credits) {
        tx.executeWithoutResult(status -> ledger.creditTopup(centerId, UUID.randomUUID(), credits));
    }

    private boolean blocked() {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT code_issuing_blocked FROM centers WHERE id = ?", Boolean.class, centerId));
    }

    private String blockReason() {
        return jdbc.queryForObject("SELECT code_issuing_blocked_reason FROM centers WHERE id = ?", String.class, centerId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private long auditCount(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = ?", Long.class, action);
    }
}
