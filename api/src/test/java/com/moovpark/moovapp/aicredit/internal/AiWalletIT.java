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
 * Ví Kim cương (plan GĐ2 B17; Nhóm 12 W1 từ V114): số dư và sổ luôn khớp (kể cả khi trừ song song), khoá chống lặp theo sự kiện gốc, không bao giờ âm, MỘT ví
 * cho mỗi học sinh dùng ở mọi trung tâm, gói đọc từ setting, các endpoint đọc của học sinh và phụ huynh.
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
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, balance_after, amount_vnd, ref_type, ref_id, idempotency_key FROM ai_credit_ledger"))
                .containsEntry("entry_type", "PURCHASE").containsEntry("delta", 300).containsEntry("balance_after", 300).containsEntry("amount_vnd", 219_000L)
                .containsEntry("ref_type", "topup_order").containsEntry("ref_id", order.toString()).containsEntry("idempotency_key", "ai-topup:" + order);
        assertLedgerMatches(anna.studentId());
    }

    @Test
    void theSameOrderCannotBeCreditedTwiceAndTheSecondCallRollsBackEverything() {
        UUID order = UUID.randomUUID();
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, order));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, order))).isInstanceOf(DuplicateKeyException.class);
        assertThat(wallets.balance(anna.studentId())).isEqualTo(100);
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
        assertLedgerMatches(anna.studentId());
    }

    @Test
    void theBalanceNeverGoesNegativeAndAFailedChargeLeavesNoLine() {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 10, 5_000, UUID.randomUUID()));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerA, 11, "ai-use:x", "ai_request", "x")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("AI_CREDIT_INSUFFICIENT"));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(bob.studentId(), centerA, 1, "ai-use:y", "ai_request", "y")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("AI_CREDIT_INSUFFICIENT")); // chưa có ví
        assertThat(wallets.balance(anna.studentId())).isEqualTo(10);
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
        assertThat(wallets.balance(anna.studentId())).isZero();
        assertLedgerMatches(anna.studentId());
    }

    @Test
    void oneWalletPerStudentIsSharedByEveryCenterAndNeverByAnotherStudent() {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        assertThat(wallets.balance(anna.studentId())).isEqualTo(100);
        assertThat(wallets.balance(bob.studentId())).isZero();
        // Mua ở A, dùng ở B: cùng một ví; dòng sổ ghi center_id là nơi phát sinh.
        Integer left = tx.execute(s -> wallets.charge(anna.studentId(), centerB, 30, "ai-use:z", "ai_request", "z"));
        assertThat(left).isEqualTo(70);
        assertThat(jdbc.queryForList("SELECT center_id FROM ai_credit_ledger WHERE entry_type = 'USE'", UUID.class)).containsExactly(centerB);
        // Em khác không dùng được ví của Anna, ở bất kỳ trung tâm nào.
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(bob.studentId(), centerA, 1, "ai-use:y", "ai_request", "y"))).isInstanceOf(ApiException.class);
        assertThat(wallets.balance(anna.studentId())).isEqualTo(70);
    }

    @Test
    void theSameIdempotencyKeyCannotBeUsedTwiceEvenAtAnotherCenter() {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerA, 10, "ai-use:same", "ai_request", "same"));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerB, 10, "ai-use:same", "ai_request", "same")))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(wallets.balance(anna.studentId())).isEqualTo(90);
    }

    @Test
    void concurrentChargesFromTwoCentersNeverGoNegative() throws Exception {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 10, 7_900, UUID.randomUUID()));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            UUID center = i % 2 == 0 ? centerA : centerB;
            String key = "ai-use:c" + i;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), center, 1, key, "ai_request", key));
                    return true;
                } catch (ApiException e) {
                    return false;
                }
            }));
        }
        start.countDown();
        long ok = 0;
        for (Future<Boolean> f : futures) {
            if (f.get()) {
                ok++;
            }
        }
        pool.shutdownNow();
        assertThat(ok).isEqualTo(10);
        assertThat(wallets.balance(anna.studentId())).isZero();
        assertLedgerMatches(anna.studentId());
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
        assertThatThrownBy(() -> jdbc.update("UPDATE student_ai_balances SET balance = -1 WHERE student_id = ?", anna.studentId())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    // ── Gói ───────────────────────────────────────────────────────────────────

    @Test
    void packsComeFromTheSettingAndAnUnknownPackIsRefused() {
        assertThat(wallets.packs()).containsExactly(new AiWallets.Pack(2000, 299_000, 1199L), new AiWallets.Pack(5000, 599_000, 2399L), new AiWallets.Pack(10_000, 999_000, 3999L));
        assertThat(wallets.requirePack(5000).vnd()).isEqualTo(599_000);
        assertThatThrownBy(() -> wallets.requirePack(250)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INVALID_PACK"));
        jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 50, \"vnd\": 40000}]' WHERE key = 'ai.packs'");
        try {
            assertThat(wallets.packs()).containsExactly(new AiWallets.Pack(50, 40_000, null));
            assertThatThrownBy(() -> wallets.requirePack(5000)).isInstanceOf(ApiException.class);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 2000, \"vnd\": 299000, \"usd_cents\": 1199}, {\"credits\": 5000, \"vnd\": 599000, \"usd_cents\": 2399}, {\"credits\": 10000, \"vnd\": 999000, \"usd_cents\": 3999}]' WHERE key = 'ai.packs'");
        }
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Test
    void theStudentSeesTheirOwnBalanceAtEveryCenterWithThePacks() throws Exception {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(100)).andExpect(jsonPath("$.packs.length()").value(3)).andExpect(jsonPath("$.packs[1].credits").value(5000)).andExpect(jsonPath("$.packs[1].vnd").value(599_000));
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", HOST_A).cookie(bob.cookies())).andExpect(jsonPath("$.balance").value(0));
        // MỘT ví chung mọi trung tâm (V114): cùng số dư ở trung tâm B.
        mvc.perform(get("/api/student/ai-credit").header("X-Forwarded-Host", "center-b.app.moovpark.com").cookie(anna.cookies())).andExpect(jsonPath("$.balance").value(100));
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

    @Test
    void theParentLedgerCoversEveryCenterAndNamesWhereEachLineHappened() throws Exception {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerB, 5, "ai-use:l1", "ai_request", "l1"));
        Cookie pm = unlocked(anna);
        // Phụ huynh xem ở host của trung tâm A vẫn thấy dòng phát sinh ở B (một ví chung).
        mvc.perform(get("/api/student/parent/ai-credit/ledger").header("X-Forwarded-Host", HOST_A).cookie(anna.access(), anna.device(), pm)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[0].type").value("USE")).andExpect(jsonPath("$.items[0].balanceAfter").value(95))
                .andExpect(jsonPath("$.items[0].centerName").isNotEmpty()).andExpect(jsonPath("$.items[0].legacy").value(false))
                .andExpect(jsonPath("$.items[1].type").value("PURCHASE")).andExpect(jsonPath("$.items[1].centerName").isNotEmpty());
        String names = jdbc.queryForObject("SELECT string_agg(name, ',' ORDER BY name) FROM centers WHERE id IN (?, ?)", String.class, centerA, centerB);
        assertThat(names.split(",")).hasSize(2);
    }

    /**
     * Gộp ví cũ (V114): chạy lại ĐÚNG hai câu INSERT của migration trên dữ liệu kiểu trước V114 (bảng cũ bị trigger đóng băng nên tắt trigger để dựng dữ liệu).
     */
    @Test
    void theV114MergeSumsTheOldPerCenterWalletsAndKeepsTheLedgerBalanceChainContinuous() throws Exception {
        String migration = new String(new org.springframework.core.io.ClassPathResource("db/migration/V114__ai_wallet_per_student.sql").getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher ledgerInsert = java.util.regex.Pattern.compile("INSERT INTO ai_credit_ledger \\(.*?;", java.util.regex.Pattern.DOTALL).matcher(migration);
        java.util.regex.Matcher balanceInsert = java.util.regex.Pattern.compile("INSERT INTO student_ai_balances \\(.*?;", java.util.regex.Pattern.DOTALL).matcher(migration);
        assertThat(ledgerInsert.find()).isTrue();
        assertThat(balanceInsert.find()).isTrue();

        jdbc.execute("ALTER TABLE student_ai_wallets DISABLE TRIGGER trg_student_ai_wallets_frozen");
        try {
            jdbc.update("INSERT INTO student_ai_wallets (student_id, center_id, balance) VALUES (?, ?, 100), (?, ?, 50), (?, ?, 0)", anna.studentId(), centerA, anna.studentId(), centerB, bob.studentId(), centerA);
            jdbc.update("INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, amount_vnd, currency, amount_minor, idempotency_key, scope) VALUES (?, ?, 'PURCHASE', 100, 100, 79000, 'VND', 7900000, 'ai-topup:old-a', 'CENTER')", anna.studentId(), centerA);
            jdbc.update("INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, amount_vnd, currency, amount_minor, idempotency_key, scope) VALUES (?, ?, 'PURCHASE', 50, 50, 40000, 'VND', 4000000, 'ai-topup:old-b', 'CENTER')", anna.studentId(), centerB);
            jdbc.update(ledgerInsert.group());
            jdbc.update(balanceInsert.group());
        } finally {
            jdbc.execute("ALTER TABLE student_ai_wallets ENABLE TRIGGER trg_student_ai_wallets_frozen");
        }

        assertThat(wallets.balance(anna.studentId())).isEqualTo(150);
        assertThat(wallets.balance(bob.studentId())).isZero();
        // Hai dòng MERGE (ví số dư 0 của Bob không có dòng), cộng dồn liền mạch tới đúng số dư mới.
        // Thứ tự cộng dồn là theo center_id theo Postgres (không theo UUID.compareTo của Java, so có dấu).
        Integer first = jdbc.queryForObject("SELECT balance FROM student_ai_wallets WHERE student_id = ? ORDER BY center_id LIMIT 1", Integer.class, anna.studentId());
        assertThat(jdbc.queryForList("SELECT balance_after FROM ai_credit_ledger WHERE scope = 'STUDENT' AND student_id = ? ORDER BY id", Integer.class, anna.studentId())).containsExactly(first, 150);
        assertThat(count("ai_credit_ledger WHERE student_id = '" + bob.studentId() + "'")).isZero();
        // Dòng cũ nguyên vẹn (scope CENTER). Ví mới không còn đụng bảng cũ: bảng cũ bị đóng băng.
        assertThat(count("ai_credit_ledger WHERE scope = 'CENTER'")).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("UPDATE student_ai_wallets SET balance = 1 WHERE student_id = ?", anna.studentId())).hasMessageContaining("đóng băng");
        // Sau gộp, dùng tiếp bình thường ở bất kỳ trung tâm nào.
        tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerB, 150, "ai-use:after", "ai_request", "after"));
        assertThat(wallets.balance(anna.studentId())).isZero();
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    /** Số dư bằng tổng delta của sổ, mỗi dòng balance_after là tổng chạy tới dòng đó. */
    private void assertLedgerMatches(UUID student) {
        List<Integer> deltas = jdbc.queryForList("SELECT delta FROM ai_credit_ledger WHERE student_id = ? ORDER BY id", Integer.class, student);
        List<Integer> after = jdbc.queryForList("SELECT balance_after FROM ai_credit_ledger WHERE student_id = ? ORDER BY id", Integer.class, student);
        int running = 0;
        for (int i = 0; i < deltas.size(); i++) {
            running += deltas.get(i);
            assertThat(after.get(i)).isEqualTo(running);
        }
        assertThat(wallets.balance(student)).isEqualTo(running);
    }

    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }
}
