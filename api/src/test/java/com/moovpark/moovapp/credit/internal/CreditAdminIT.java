package com.moovpark.moovapp.credit.internal;

import org.springframework.transaction.support.TransactionTemplate;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import com.moovpark.moovapp.testsupport.QueryCounter;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sổ credit qua stack thật: số dư, idempotency, tranh chấp, nhật ký thao tác. */
@SpringBootTest
@AutoConfigureMockMvc
class CreditAdminIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    @Autowired
    CreditLedger ledger;
    @Autowired
    org.springframework.transaction.PlatformTransactionManager transactions;

    StaffFixtures.Admin admin;
    UUID centerId;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        admin = new StaffFixtures(mvc, jdbc, encoder).newAdmin();
        centerId = newCenter("bee-center");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Cộng trừ ──────────────────────────────────────────────────────────────

    @Test
    void addingCreditsUpdatesBalanceLedgerAndAuditLogTogether() throws Exception {
        UUID requestId = UUID.randomUUID();

        adjust(centerId, 50, "Tặng trung tâm pilot", requestId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.delta").value(50))
                .andExpect(jsonPath("$.balanceAfter").value(50))
                .andExpect(jsonPath("$.type").value("MANUAL_ADJUST"))
                .andExpect(jsonPath("$.actorStaffId").value(admin.id().toString()));

        assertThat(balance(centerId)).isEqualTo(50);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, balance_after, note, actor_staff_id, idempotency_key FROM credit_ledger"))
                .containsEntry("entry_type", "MANUAL_ADJUST").containsEntry("delta", 50).containsEntry("balance_after", 50)
                .containsEntry("note", "Tặng trung tâm pilot").containsEntry("actor_staff_id", admin.id())
                .containsEntry("idempotency_key", "manual:" + requestId);
        assertThat(jdbc.queryForMap("SELECT actor_type, actor_id, center_id, action, payload->>'note' AS note, payload->>'delta' AS delta FROM audit_log"))
                .containsEntry("actor_type", "STAFF").containsEntry("actor_id", admin.id()).containsEntry("center_id", centerId)
                .containsEntry("action", "credit.manual_adjust").containsEntry("note", "Tặng trung tâm pilot").containsEntry("delta", "50");
    }

    @Test
    void subtractingWorksDownToExactlyZeroButNeverBelow() throws Exception {
        adjust(centerId, 30, "nạp", UUID.randomUUID()).andExpect(status().isCreated());
        adjust(centerId, -30, "trừ hết", UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.balanceAfter").value(0));

        adjust(centerId, -1, "trừ quá", UUID.randomUUID())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_CREDIT"));

        assertThat(balance(centerId)).isZero();
        assertThat(count("credit_ledger")).as("lần bị từ chối không để lại dòng sổ").isEqualTo(2);
        assertThat(count("audit_log")).as("cũng không để lại nhật ký").isEqualTo(2);
    }

    @Test
    void aNoteIsRequiredAndDeltaCannotBeZero() throws Exception {
        adjust(centerId, 10, "", UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        adjust(centerId, 10, "  ", UUID.randomUUID()).andExpect(status().isBadRequest());
        adjust(centerId, 10, "ab", UUID.randomUUID()).andExpect(status().isBadRequest());
        adjust(centerId, 0, "không đổi gì", UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DELTA_ZERO"));
        adjust(centerId, 1_000_001, "quá lớn", UUID.randomUUID()).andExpect(status().isBadRequest());
        mvc.perform(post("/api/moov-admin/centers/" + centerId + "/credit-adjustments").cookie(admin.cookie()).header("Origin", StaffFixtures.ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"delta\":5,\"note\":\"thiếu requestId\"}"))
                .andExpect(status().isBadRequest());

        assertThat(balance(centerId)).isZero();
        assertThat(count("credit_ledger")).isZero();
    }

    @Test
    void unknownCentersAndTheMoovCenterAreNotFound() throws Exception {
        adjust(UUID.randomUUID(), 10, "không có", UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        UUID moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);

        adjust(moov, 10, "trung tâm MOOV không dùng credit", UUID.randomUUID()).andExpect(status().isNotFound());

        assertThat(count("credit_ledger")).isZero();
    }

    // ── Idempotency ───────────────────────────────────────────────────────────

    @Test
    void sendingTheSameRequestTwiceCountsOnce() throws Exception {
        UUID requestId = UUID.randomUUID();
        String first = adjust(centerId, 40, "bấm đúp", requestId).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        String second = adjust(centerId, 40, "bấm đúp", requestId).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(second).as("lần lặp trả lại kết quả cũ").isEqualTo(first);
        assertThat(balance(centerId)).isEqualTo(40);
        assertThat(count("credit_ledger")).isEqualTo(1);
        assertThat(count("audit_log")).isEqualTo(1);
    }

    @Test
    void theSameRequestIdWithDifferentContentIsRefused() throws Exception {
        UUID requestId = UUID.randomUUID();
        adjust(centerId, 40, "gốc", requestId).andExpect(status().isCreated());
        UUID other = newCenter("other-center");

        adjust(centerId, 41, "đổi số", requestId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        adjust(other, 40, "đổi trung tâm", requestId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        assertThat(balance(centerId)).isEqualTo(40);
        assertThat(balance(other)).isZero();
    }

    @Test
    void manyParallelCopiesOfOneRequestCountExactlyOnce() throws Exception {
        UUID requestId = UUID.randomUUID();

        List<Integer> statuses = parallel(8, i -> adjust(centerId, 25, "song song", requestId).andReturn().getResponse().getStatus());

        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s != 201)).containsOnly(200);
        assertThat(balance(centerId)).isEqualTo(25);
        assertThat(count("credit_ledger")).isEqualTo(1);
        assertThat(count("audit_log")).isEqualTo(1);
    }

    // ── Tranh chấp ────────────────────────────────────────────────────────────

    @Test
    void parallelSpendingNeverOverdrawsAndTheLedgerStaysConsistent() throws Exception {
        adjust(centerId, 100, "nạp", UUID.randomUUID()).andExpect(status().isCreated());

        List<Integer> statuses = parallel(10, i -> adjust(centerId, -30, "trừ " + i, UUID.randomUUID()).andReturn().getResponse().getStatus());

        assertThat(statuses.stream().filter(s -> s == 201).count()).as("100 credit chỉ đủ trừ 3 lần 30").isEqualTo(3);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(7);
        assertThat(balance(centerId)).isEqualTo(10);
        assertLedgerConsistent();
    }

    @Test
    void mixedOperationsKeepBalanceEqualToTheSumOfTheLedger() throws Exception {
        parallel(12, i -> adjust(centerId, i % 3 == 0 ? -7 : 20, "hỗn hợp " + i, UUID.randomUUID()).andReturn().getResponse().getStatus());

        assertLedgerConsistent();
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerId))
                .isEqualTo(jdbc.queryForObject("SELECT coalesce(sum(delta), 0) FROM credit_ledger WHERE center_id = ?", Integer.class, centerId));
    }

    // ── Báo số dư thấp ────────────────────────────────────────────────────────

    @Test
    void theOwnerIsToldOnceEachTimeTheBalanceCrossesTheLowMarkDownwards() throws Exception {
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.addMember(centerId, fixtures.createStaff("low-owner@example.com", "NONE"), "OWNER", "ACTIVE");
        UUID requestId = UUID.randomUUID();
        adjust(centerId, 30, "nạp", UUID.randomUUID()).andExpect(status().isCreated());
        adjust(centerId, -10, "còn đúng ngưỡng", UUID.randomUUID()).andExpect(status().isCreated());
        assertThat(StaffNoticeRows.of(jdbc, "CREDIT_LOW")).as("20 chưa gọi là thấp").isEmpty();

        adjust(centerId, -1, "xuống 19", requestId).andExpect(status().isCreated());
        adjust(centerId, -1, "xuống 19", requestId).andExpect(status().isOk());
        adjust(centerId, -9, "xuống 10", UUID.randomUUID()).andExpect(status().isCreated());
        assertThat(StaffNoticeRows.of(jdbc, "CREDIT_LOW")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "low-owner@example.com").containsEntry("owner_only", true);
            assertThat(row.get("params").toString()).contains("\"balance\": 19", "\"threshold\": 20");
        });

        adjust(centerId, 30, "nạp lại", UUID.randomUUID()).andExpect(status().isCreated());
        adjust(centerId, -25, "xuống 15", UUID.randomUUID()).andExpect(status().isCreated());
        assertThat(StaffNoticeRows.of(jdbc, "CREDIT_LOW")).hasSize(2);
    }

    @Test
    void everyWayOfSpendingCreditsRingsTheLowBalanceBellAndARollbackLeavesNothing() throws Exception {
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.addMember(centerId, fixtures.createStaff("low-owner@example.com", "NONE"), "OWNER", "ACTIVE");
        adjust(centerId, 20, "đúng ngưỡng", UUID.randomUUID()).andExpect(status().isCreated());
        List<Runnable> spends = List.of(
                () -> ledger.chargeCodeIssue(centerId, UUID.randomUUID(), 1, admin.id()),
                () -> ledger.chargeReadAloud(centerId, UUID.randomUUID(), 1, "Khoá A", admin.id()),
                () -> ledger.chargeListeningAudio(centerId, UUID.randomUUID(), 1, admin.id()),
                () -> ledger.chargeQuotaPack(centerId, UUID.randomUUID(), CreditLedger.QuotaPack.AI_PACK, 1, 1, admin.id()),
                () -> ledger.chargeQuotaPack(centerId, UUID.randomUUID(), CreditLedger.QuotaPack.STORAGE_PACK, 1, 1, admin.id()));
        TransactionTemplate tx = new TransactionTemplate(transactions);

        tx.executeWithoutResult(status -> {
            spends.getFirst().run();
            status.setRollbackOnly();
        });
        assertThat(StaffNoticeRows.of(jdbc, "CREDIT_LOW")).as("rollback thì không còn thông báo").isEmpty();

        int expected = 0;
        for (Runnable spend : spends) {
            tx.executeWithoutResult(status -> spend.run());
            assertThat(StaffNoticeRows.of(jdbc, "CREDIT_LOW")).hasSize(++expected);
            // Nạp lại cho về đúng ngưỡng: cộng credit không báo gì.
            adjust(centerId, 1, "về ngưỡng", UUID.randomUUID()).andExpect(status().isCreated());
            assertThat(StaffNoticeRows.of(jdbc, "CREDIT_LOW")).hasSize(expected);
        }
    }

    @Test
    void aBrokenThresholdNeverBlocksADebit() throws Exception {
        adjust(centerId, 30, "nạp", UUID.randomUUID()).andExpect(status().isCreated());
        jdbc.update("UPDATE platform_settings SET value = '\"hỏng\"' WHERE key = 'notice.credit_low'");
        try {
            adjust(centerId, -25, "vẫn trừ được", UUID.randomUUID()).andExpect(status().isCreated());
            assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerId)).isEqualTo(5);
            assertThat(StaffNoticeRows.of(jdbc, "CREDIT_LOW")).isEmpty();
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'notice.credit_low'");
        }
    }

    // ── Xem sổ ────────────────────────────────────────────────────────────────

    @Test
    void ledgerListsNewestFirstWithBalanceAndPaging() throws Exception {
        for (int i = 1; i <= 5; i++) {
            adjust(centerId, i, "lần " + i, UUID.randomUUID()).andExpect(status().isCreated());
        }

        mvc.perform(get("/api/moov-admin/centers/" + centerId + "/credit-ledger?size=2").cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(15))
                .andExpect(jsonPath("$.entries.total").value(5))
                .andExpect(jsonPath("$.entries.items.length()").value(2))
                .andExpect(jsonPath("$.entries.items[0].delta").value(5))
                .andExpect(jsonPath("$.entries.items[1].delta").value(4));
        mvc.perform(get("/api/moov-admin/centers/" + centerId + "/credit-ledger?size=2&page=2").cookie(admin.cookie()))
                .andExpect(jsonPath("$.entries.items.length()").value(1))
                .andExpect(jsonPath("$.entries.items[0].delta").value(1));
    }

    @Test
    void theMoovAdminSeesWhoDidEachEntryIncludingMoovStaff() throws Exception {
        adjust(centerId, 7, "Tặng pilot", UUID.randomUUID())
                .andExpect(status().isCreated()).andExpect(jsonPath("$.actorName").value("Fixture"));

        mvc.perform(get("/api/moov-admin/centers/" + centerId + "/credit-ledger").cookie(admin.cookie()))
                .andExpect(jsonPath("$.entries.items[0].actorStaffId").value(admin.id().toString()))
                .andExpect(jsonPath("$.entries.items[0].actorName").value("Fixture"))
                .andExpect(jsonPath("$.entries.items[0].note").value("Tặng pilot"));
    }

    @Test
    void theLedgerRunsTheSameNumberOfQueriesHowEverManyActors() throws Exception {
        adjust(centerId, 1, "lần đầu", UUID.randomUUID()).andExpect(status().isCreated());
        String path = "/api/moov-admin/centers/" + centerId + "/credit-ledger";
        int few = QueryCounter.count(() -> mvc.perform(get(path).cookie(admin.cookie())).andExpect(status().isOk()));

        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        for (int i = 0; i < 4; i++) {
            StaffFixtures.Admin other = fixtures.newAdmin();
            mvc.perform(post("/api/moov-admin/centers/" + centerId + "/credit-adjustments").cookie(other.cookie())
                            .header("Origin", StaffFixtures.ORIGIN).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"delta\":1,\"note\":\"người %d\",\"requestId\":\"%s\"}".formatted(i, UUID.randomUUID())))
                    .andExpect(status().isCreated());
        }
        int many = QueryCounter.count(() -> mvc.perform(get(path).cookie(admin.cookie()))
                .andExpect(jsonPath("$.entries.items.length()").value(5)));

        assertThat(few).as("bộ đếm câu SQL có chạy").isPositive();
        assertThat(many).isEqualTo(few);
    }

    @Test
    void theWalletShowsBalanceBlockFlagAndMinimumTopUpState() throws Exception {
        adjust(centerId, 12, "Tặng pilot", UUID.randomUUID()).andExpect(status().isCreated());
        jdbc.update("UPDATE centers SET min_topup_exempt = true WHERE id = ?", centerId);

        mvc.perform(get("/api/moov-admin/centers/" + centerId + "/wallet").cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(12))
                .andExpect(jsonPath("$.codeIssuingBlocked").value(false))
                .andExpect(jsonPath("$.minTopup.exempt").value(true));
        UUID moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);
        mvc.perform(get("/api/moov-admin/centers/" + moov + "/wallet").cookie(admin.cookie()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        mvc.perform(get("/api/moov-admin/centers/" + UUID.randomUUID() + "/wallet").cookie(admin.cookie()))
                .andExpect(status().isNotFound());
    }

    @Test
    void ledgerOfAnUnknownCenterIsNotFound() throws Exception {
        mvc.perform(get("/api/moov-admin/centers/" + UUID.randomUUID() + "/credit-ledger").cookie(admin.cookie()))
                .andExpect(status().isNotFound());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ResultActions adjust(UUID center, int delta, String note, UUID requestId) throws Exception {
        return mvc.perform(post("/api/moov-admin/centers/" + center + "/credit-adjustments").cookie(admin.cookie())
                .header("Origin", StaffFixtures.ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"delta\":%d,\"note\":\"%s\",\"requestId\":\"%s\"}".formatted(delta, note, requestId)));
    }

    private <T> List<T> parallel(int threads, IndexedCall<T> call) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            int index = i;
            Callable<T> task = () -> {
                start.await();
                return call.run(index);
            };
            futures.add(pool.submit(task));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> f : futures) {
            results.add(f.get());
        }
        pool.shutdown();
        return results;
    }

    @FunctionalInterface
    private interface IndexedCall<T> {
        T run(int index) throws Exception;
    }

    /** Mỗi dòng sổ có balance_after bằng tổng delta tính tới dòng đó, và không bao giờ âm. */
    private void assertLedgerConsistent() {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM credit_ledger l
                 WHERE l.balance_after <> (SELECT coalesce(sum(p.delta), 0) FROM credit_ledger p WHERE p.center_id = l.center_id AND p.id <= l.id)
                    OR l.balance_after < 0""", Integer.class)).isZero();
    }

    private UUID newCenter(String slug) {
        return jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES (?, ?) RETURNING id", UUID.class, slug, "Center " + slug);
    }

    private int balance(UUID center) {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, center);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
