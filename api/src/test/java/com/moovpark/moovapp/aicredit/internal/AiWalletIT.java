package com.moovpark.moovapp.aicredit.internal;

import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.shared.error.ApiException;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ví AI Credit (plan GĐ2 B17): số dư và sổ luôn khớp (kể cả khi trừ song song), khoá chống lặp theo sự kiện gốc, không bao giờ âm, ví tách theo (học sinh,
 * trung tâm), gói đọc từ setting, các endpoint đọc của học sinh và phụ huynh.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiWalletIT {

    private static final String HOST_A = "center-a.app.moovpark.com";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    AiWallets wallets;
    @Autowired
    TransactionTemplate tx;

    UUID centerA;
    UUID centerB;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Sổ ────────────────────────────────────────────────────────────────────

    @Test
    void aPurchaseAddsTheCreditsAndWritesOneLedgerLineWithTheMoneyPaid() {
        UUID order = UUID.randomUUID();
        Integer after = tx.execute(s -> wallets.purchase(anna.studentId(), centerA, 300, 219_000, order));
        assertThat(after).isEqualTo(300);
        assertThat(wallets.balance(anna.studentId(), centerA)).isEqualTo(300);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, balance_after, amount_vnd, ref_type, ref_id, idempotency_key FROM ai_credit_ledger"))
                .containsEntry("entry_type", "PURCHASE").containsEntry("delta", 300).containsEntry("balance_after", 300).containsEntry("amount_vnd", 219_000L)
                .containsEntry("ref_type", "topup_order").containsEntry("ref_id", order.toString()).containsEntry("idempotency_key", "ai-topup:" + order);
        assertLedgerMatches(anna.studentId(), centerA);
    }

    @Test
    void theSameOrderCannotBeCreditedTwiceAndTheSecondCallRollsBackEverything() {
        UUID order = UUID.randomUUID();
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, order));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, order))).isInstanceOf(DuplicateKeyException.class);
        assertThat(wallets.balance(anna.studentId(), centerA)).isEqualTo(100);
        assertThat(count("ai_credit_ledger")).isEqualTo(1);
    }

    @Test
    void usingAndRefundingKeepTheBalanceAndTheLedgerInStep() {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        Integer used = tx.execute(s -> wallets.charge(anna.studentId(), centerA, 30, "ai-use:r1", "ai_request", "r1"));
        assertThat(used).isEqualTo(70);
        Integer refunded = tx.execute(s -> wallets.refund(anna.studentId(), centerA, 30, "ai-refund:r1", "ai_request", "r1"));
        assertThat(refunded).isEqualTo(100);
        assertThat(jdbc.queryForList("SELECT entry_type || ':' || delta || ':' || balance_after FROM ai_credit_ledger ORDER BY id", String.class))
                .containsExactly("PURCHASE:100:100", "USE:-30:70", "REFUND:30:100");
        assertLedgerMatches(anna.studentId(), centerA);
    }

    @Test
    void theBalanceNeverGoesNegativeAndAFailedChargeLeavesNoLine() {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 10, 5_000, UUID.randomUUID()));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerA, 11, "ai-use:x", "ai_request", "x")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("AI_CREDIT_INSUFFICIENT"));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(bob.studentId(), centerA, 1, "ai-use:y", "ai_request", "y")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("AI_CREDIT_INSUFFICIENT")); // chưa có ví
        assertThat(wallets.balance(anna.studentId(), centerA)).isEqualTo(10);
        assertThat(count("ai_credit_ledger")).isEqualTo(1);
    }

    @Test
    void parallelChargesNeverOverdrawAndTheLedgerMatchesTheBalance() throws Exception {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(12);
        List<Boolean> results = new ArrayList<>();
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                String key = "ai-use:p" + i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerA, 10, key, "ai_request", key));
                        return true;
                    } catch (ApiException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            for (Future<Boolean> f : futures) {
                results.add(f.get());
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(results.stream().filter(r -> r).count()).isEqualTo(10);
        assertThat(wallets.balance(anna.studentId(), centerA)).isZero();
        assertLedgerMatches(anna.studentId(), centerA);
    }

    @Test
    void aWalletBelongsToOneStudentAtOneCenter() {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        assertThat(wallets.balance(anna.studentId(), centerB)).isZero();
        assertThat(wallets.balance(bob.studentId(), centerA)).isZero();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerB, 1, "ai-use:z", "ai_request", "z"))).isInstanceOf(ApiException.class);
    }

    @Test
    void ledgerMethodsRefuseToRunOutsideATransactionAndNonPositiveAmounts() {
        assertThatThrownBy(() -> wallets.purchase(anna.studentId(), centerA, 1, 1000, UUID.randomUUID())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> wallets.charge(anna.studentId(), centerA, 1, "k", "t", "r")).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 0, 1000, UUID.randomUUID()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerA, -5, "k", "t", "r"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theDatabaseItselfRefusesALedgerLineWithTheWrongSignOrAnUnpaidPurchase() {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 10, 5_000, UUID.randomUUID()));
        assertThatThrownBy(() -> jdbc.update("INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, idempotency_key) VALUES (?, ?, 'USE', 5, 15, 'bad1')", anna.studentId(), centerA))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, idempotency_key) VALUES (?, ?, 'PURCHASE', 5, 15, 'bad2')", anna.studentId(), centerA))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class); // PURCHASE phải có số tiền đã thu
        assertThatThrownBy(() -> jdbc.update("UPDATE student_ai_wallets SET balance = -1 WHERE student_id = ?", anna.studentId())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    // ── Gói ───────────────────────────────────────────────────────────────────

    @Test
    void packsComeFromTheSettingAndAnUnknownPackIsRefused() {
        assertThat(wallets.packs()).containsExactly(new AiWallets.Pack(100, 79_000, 349L), new AiWallets.Pack(300, 219_000, 899L), new AiWallets.Pack(1000, 649_000, 2599L));
        assertThat(wallets.requirePack(300).vnd()).isEqualTo(219_000);
        assertThatThrownBy(() -> wallets.requirePack(250)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INVALID_PACK"));
        jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 50, \"vnd\": 40000}]' WHERE key = 'ai.packs'");
        try {
            assertThat(wallets.packs()).containsExactly(new AiWallets.Pack(50, 40_000, null));
            assertThatThrownBy(() -> wallets.requirePack(300)).isInstanceOf(ApiException.class);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 100, \"vnd\": 79000}, {\"credits\": 300, \"vnd\": 219000}, {\"credits\": 1000, \"vnd\": 649000}]' WHERE key = 'ai.packs'");
        }
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Test
    void theStudentSeesOnlyTheirOwnBalanceAtThisCenterWithThePacks() throws Exception {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(100)).andExpect(jsonPath("$.packs.length()").value(3)).andExpect(jsonPath("$.packs[1].credits").value(300)).andExpect(jsonPath("$.packs[1].vnd").value(219_000));
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", HOST_A).cookie(bob.cookies())).andExpect(jsonPath("$.balance").value(0));
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", "center-b.app.moovpark.com").cookie(anna.cookies())).andExpect(jsonPath("$.balance").value(0));
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", HOST_A)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", "nope.app.moovpark.com").cookie(anna.cookies())).andExpect(status().isNotFound());
    }

    @Test
    void theParentLedgerNeedsTheUnlockedSessionAndPagesNewestFirst() throws Exception {
        for (int i = 0; i < 5; i++) {
            UUID order = UUID.randomUUID();
            tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, order));
        }
        mvc.perform(get("/api/student/parent/ai-credit/ledger").header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        Cookie pm = unlocked(anna);
        mvc.perform(get("/api/student/parent/ai-credit/ledger?size=3").header("X-Forwarded-Host", HOST_A).cookie(anna.access(), anna.device(), pm)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5)).andExpect(jsonPath("$.items.length()").value(3)).andExpect(jsonPath("$.items[0].balanceAfter").value(500))
                .andExpect(jsonPath("$.items[0].type").value("PURCHASE")).andExpect(jsonPath("$.items[0].amountVnd").value(79_000));
        mvc.perform(get("/api/student/parent/ai-credit/ledger?size=3&page=1").header("X-Forwarded-Host", HOST_A).cookie(anna.access(), anna.device(), pm)).andExpect(jsonPath("$.items.length()").value(2));
        // Phiên của em khác không mở được nhật ký của Anna; nhật ký của Bob trống.
        mvc.perform(get("/api/student/parent/ai-credit/ledger").header("X-Forwarded-Host", HOST_A).cookie(bob.access(), bob.device(), pm)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/parent/ai-credit/ledger").header("X-Forwarded-Host", HOST_A).cookie(bob.access(), bob.device(), unlocked(bob))).andExpect(jsonPath("$.total").value(0));
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    /** Số dư bằng tổng delta của sổ, mỗi dòng balance_after là tổng chạy tới dòng đó. */
    private void assertLedgerMatches(UUID student, UUID center) {
        List<Integer> deltas = jdbc.queryForList("SELECT delta FROM ai_credit_ledger WHERE student_id = ? AND center_id = ? ORDER BY id", Integer.class, student, center);
        List<Integer> after = jdbc.queryForList("SELECT balance_after FROM ai_credit_ledger WHERE student_id = ? AND center_id = ? ORDER BY id", Integer.class, student, center);
        int running = 0;
        for (int i = 0; i < deltas.size(); i++) {
            running += deltas.get(i);
            assertThat(after.get(i)).isEqualTo(running);
        }
        assertThat(wallets.balance(student, center)).isEqualTo(running);
    }

    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }
}
