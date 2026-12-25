package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.QueryCounter;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cửa hàng vật phẩm và huy hiệu top 3 tuần (plan GĐ2 B13): mua trừ năng lượng đúng một lần (kể cả song song), món đòi huy hiệu bị khoá,
 * mỗi loại một món đang dùng, đồ tách theo trung tâm, bảng xếp hạng và tiến độ trả món đang dùng, số câu SELECT không tăng theo số dòng.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShopIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String THIS_WEEK = "date_trunc('week', now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    WeekTopAwarder awarder;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    UUID staffId;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        staffId = fixtures.createStaff("owner-a@example.com", "NONE");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
        stats(anna, centerA, 1000);
        stats(bob, centerA, 1000);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Danh mục ──────────────────────────────────────────────────────────────

    @Test
    void theCatalogListsTheSeededItemsInOrderWithBalanceAndLocks() throws Exception {
        mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.energyBalance").value(1000))
                .andExpect(jsonPath("$.items.length()").value(38))
                .andExpect(jsonPath("$.items[0].key").value("outfit-knight")).andExpect(jsonPath("$.items[0].price").value(600))
                .andExpect(jsonPath("$.items[0].category").value("OUTFIT")).andExpect(jsonPath("$.items[0].owned").value(false))
                .andExpect(jsonPath("$.items[0].locked").value(false))
                .andExpect(jsonPath("$.items[4].key").value("frame-fire-dragon")).andExpect(jsonPath("$.items[4].requiredBadge").value("WEEK_TOP3"))
                .andExpect(jsonPath("$.items[4].locked").value(true));
    }

    @Test
    void anItemTurnedOffIsHiddenUnlessTheStudentAlreadyOwnsIt() throws Exception {
        buy(anna, "a", "outfit-dj").andExpect(status().isOk());
        jdbc.update("UPDATE shop_items SET enabled = false WHERE key IN ('outfit-dj', 'outfit-explorer')");
        try {
            mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(37))
                    .andExpect(jsonPath("$.items[?(@.key == 'outfit-dj')].owned").value(true))
                    .andExpect(jsonPath("$.items[?(@.key == 'outfit-explorer')]").isEmpty());
            buy(anna, "a", "outfit-explorer").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"));
        } finally {
            jdbc.update("UPDATE shop_items SET enabled = true");
        }
    }

    // ── Mua ───────────────────────────────────────────────────────────────────

    @Test
    void buyingChargesTheEnergyOnceAndWritesTheLedger() throws Exception {
        buy(anna, "a", "outfit-knight").andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("outfit-knight")).andExpect(jsonPath("$.price").value(600)).andExpect(jsonPath("$.energyBalance").value(400));
        assertThat(jdbc.queryForList("SELECT kind || ':' || delta || ':' || balance_after || ':' || idempotency_key FROM energy_ledger WHERE student_id = ?", String.class, anna.studentId()))
                .containsExactly("SHOP:-600:400:shop:outfit-knight");
        mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(jsonPath("$.energyBalance").value(400))
                .andExpect(jsonPath("$.items[0].owned").value(true)).andExpect(jsonPath("$.items[0].equipped").value(false));
        // Bob không bị ảnh hưởng.
        assertThat(balance(bob, centerA)).isEqualTo(1000);
    }

    @Test
    void buyingTheSameItemAgainIsRefusedAndChargesNothing() throws Exception {
        buy(anna, "a", "frame-neon").andExpect(status().isOk());
        buy(anna, "a", "frame-neon").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_OWNED"));
        assertThat(balance(anna, centerA)).isEqualTo(700);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE student_id = ?", Long.class, anna.studentId())).isEqualTo(1);
    }

    /** Moov admin tăng giá khi màn cửa hàng của em còn mở: không trừ nhiều hơn giá em đang thấy. Giảm giá thì bán theo giá mới. */
    @Test
    void aPriceRaisedWhileTheShopIsOpenIsNotChargedSilently() throws Exception {
        jdbc.update("UPDATE shop_items SET price_energy = 700 WHERE key = 'outfit-knight'");
        try {
            buyAt(anna, "outfit-knight", 600).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_PRICE_CHANGED"));
            assertThat(balance(anna, centerA)).isEqualTo(1000);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM student_items WHERE student_id = ?", Long.class, anna.studentId())).isZero();
            buyAt(anna, "outfit-knight", 800).andExpect(status().isOk()).andExpect(jsonPath("$.price").value(700)).andExpect(jsonPath("$.energyBalance").value(300));
        } finally {
            jdbc.update("UPDATE shop_items SET price_energy = 600 WHERE key = 'outfit-knight'");
        }
    }

    @Test
    void notEnoughEnergyRefusesAndLeavesNothingBehind() throws Exception {
        jdbc.update("UPDATE student_stats SET energy_balance = 100 WHERE student_id = ?", anna.studentId());
        buy(anna, "a", "outfit-dj").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENERGY_INSUFFICIENT"));
        assertThat(balance(anna, centerA)).isEqualTo(100);
        // Dòng chiếm đã rollback: có đủ năng lượng thì mua được.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_items WHERE student_id = ?", Long.class, anna.studentId())).isZero();
        jdbc.update("UPDATE student_stats SET energy_balance = 250 WHERE student_id = ?", anna.studentId());
        buy(anna, "a", "outfit-dj").andExpect(status().isOk()).andExpect(jsonPath("$.energyBalance").value(0));
    }

    @Test
    void buyingTheSameItemInParallelChargesExactlyOnce() throws Exception {
        List<Integer> statuses = inParallel(8, () -> buy(anna, "a", "outfit-knight").andReturn().getResponse().getStatus());
        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(7);
        assertThat(balance(anna, centerA)).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE student_id = ?", Long.class, anna.studentId())).isEqualTo(1);
    }

    @Test
    void parallelPurchasesNeverOverspendTheBalance() throws Exception {
        // 1000 năng lượng, mỗi món 500 hoặc hơn: tối đa hai món, số dư không âm và khớp sổ.
        jdbc.update("UPDATE student_stats SET energy_balance = 1000 WHERE student_id = ?", anna.studentId());
        List<String> keys = List.of("theme-ocean", "theme-space", "outfit-knight", "outfit-explorer");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(keys.size());
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (String key : keys) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return buy(anna, "a", key).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        int owned = jdbc.queryForObject("SELECT count(*) FROM student_items WHERE student_id = ?", Integer.class, anna.studentId());
        int spent = -jdbc.queryForObject("SELECT coalesce(sum(delta), 0) FROM energy_ledger WHERE student_id = ?", Integer.class, anna.studentId());
        assertThat(balance(anna, centerA)).isEqualTo(1000 - spent).isGreaterThanOrEqualTo(0);
        assertThat(owned).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE student_id = ?", Integer.class, anna.studentId()));
    }

    @Test
    void anUnknownItemIs404() throws Exception {
        buy(anna, "a", "nope").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"));
    }

    @Test
    void theBadgeLockedItemNeedsTheBadgeAndUnlocksOnceEarned() throws Exception {
        jdbc.update("UPDATE student_stats SET energy_balance = 2000 WHERE student_id = ?", anna.studentId());
        buy(anna, "a", "frame-fire-dragon").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_LOCKED"));
        assertThat(balance(anna, centerA)).isEqualTo(2000);
        jdbc.update("INSERT INTO student_badges (student_id, center_id, badge, scope) VALUES (?, ?, 'WEEK_TOP3', '2026-11-09')", anna.studentId(), centerA);
        mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(jsonPath("$.items[4].locked").value(false));
        buy(anna, "a", "frame-fire-dragon").andExpect(status().isOk()).andExpect(jsonPath("$.energyBalance").value(1100));
    }

    /** V79: món khoá theo cấp (cấp là hàm của XP): danh mục báo cấp của em và cấp cần, mua thiếu cấp là ITEM_LOCKED, đủ cấp thì mua được; đã mua rồi thì không còn khoá. */
    @Test
    void anItemNeedsTheLevelAndUnlocksWhenTheStudentReachesIt() throws Exception {
        jdbc.update("UPDATE student_stats SET xp_total = 0, energy_balance = 5000 WHERE student_id = ?", anna.studentId());

        mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(jsonPath("$.level").value(1))
                .andExpect(jsonPath("$.items[0].key").value("outfit-knight")).andExpect(jsonPath("$.items[0].requiredLevel").value(8)).andExpect(jsonPath("$.items[0].locked").value(true))
                .andExpect(jsonPath("$.items[2].key").value("outfit-dj")).andExpect(jsonPath("$.items[2].requiredLevel").value(2)).andExpect(jsonPath("$.items[2].locked").value(true));
        buy(anna, "a", "outfit-dj").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_LOCKED")).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("cấp 2")));
        assertThat(balance(anna, centerA)).isEqualTo(5000);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_items WHERE student_id = ?", Integer.class, anna.studentId())).isZero();

        // XP vừa đủ cấp 2 (cùng công thức với /progress): mở món cấp 2 nhưng chưa mở món cấp cao hơn.
        int base = jdbc.queryForObject("SELECT (value #>> '{}')::int FROM platform_settings WHERE key = 'gamification.level_base_xp'", Integer.class);
        int step = jdbc.queryForObject("SELECT (value #>> '{}')::int FROM platform_settings WHERE key = 'gamification.level_step_xp'", Integer.class);
        long xp = 0;
        while (Gamification.levelOf(xp, base, step).level() < 2) {
            xp++;
        }
        jdbc.update("UPDATE student_stats SET xp_total = ? WHERE student_id = ?", xp, anna.studentId());
        mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(jsonPath("$.level").value(2)).andExpect(jsonPath("$.items[2].locked").value(false))
                .andExpect(jsonPath("$.items[0].locked").value(true));
        buy(anna, "a", "outfit-dj").andExpect(status().isOk());
        buy(anna, "a", "outfit-knight").andExpect(jsonPath("$.code").value("ITEM_LOCKED"));

        // Đã mua thì không còn khoá dù sau này XP (hay cấp yêu cầu) đổi.
        jdbc.update("UPDATE student_stats SET xp_total = 0 WHERE student_id = ?", anna.studentId());
        mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(jsonPath("$.items[2].owned").value(true)).andExpect(jsonPath("$.items[2].locked").value(false));
    }

    // ── Mặc ───────────────────────────────────────────────────────────────────

    @Test
    void equippingAnItemSwapsOnlyTheSameCategory() throws Exception {
        stats(anna, centerA, 5000);
        for (String key : List.of("outfit-knight", "outfit-explorer", "frame-neon")) {
            buy(anna, "a", key).andExpect(status().isOk());
        }
        equip(anna, "a", "outfit-knight").andExpect(status().isNoContent());
        equip(anna, "a", "frame-neon").andExpect(status().isNoContent());
        equip(anna, "a", "outfit-explorer").andExpect(status().isNoContent());
        equip(anna, "a", "outfit-explorer").andExpect(status().isNoContent()); // mặc lại: không đổi gì
        assertThat(equipped(anna)).containsExactlyInAnyOrder("outfit-explorer", "frame-neon");
        mvc.perform(getS("/api/student/progress", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.outfit").value("outfit-explorer")).andExpect(jsonPath("$.frame").value("frame-neon"))
                .andExpect(jsonPath("$.theme").doesNotExist());
        unequip(anna, "a", "outfit-explorer").andExpect(status().isNoContent());
        assertThat(equipped(anna)).containsExactly("frame-neon");
    }

    @Test
    void youCannotEquipWhatYouDoNotOwnNorWhatSomeoneElseOwns() throws Exception {
        buy(bob, "a", "outfit-dj").andExpect(status().isOk());
        equip(anna, "a", "outfit-dj").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ITEM_NOT_OWNED"));
        unequip(anna, "a", "outfit-dj").andExpect(status().isNotFound());
        assertThat(equipped(anna)).isEmpty();
    }

    @Test
    void equippingTwoItemsOfTheSameCategoryInParallelLeavesExactlyOne() throws Exception {
        stats(anna, centerA, 5000);
        buy(anna, "a", "outfit-knight").andExpect(status().isOk());
        buy(anna, "a", "outfit-explorer").andExpect(status().isOk());
        List<Integer> statuses = new ArrayList<>();
        for (int round = 0; round < 3; round++) {
            statuses.addAll(inParallel(2, new Callable<>() {
                final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();

                @Override
                public Integer call() throws Exception {
                    String key = next.getAndIncrement() % 2 == 0 ? "outfit-knight" : "outfit-explorer";
                    return equip(anna, "a", key).andReturn().getResponse().getStatus();
                }
            }));
        }
        assertThat(statuses).allMatch(s -> s == 204);
        assertThat(equipped(anna)).hasSize(1);
    }

    // ── Tách theo trung tâm ───────────────────────────────────────────────────

    @Test
    void ownedItemsAndEnergyAreSeparatePerCenter() throws Exception {
        stats(anna, centerB, 50);
        buy(anna, "a", "outfit-knight").andExpect(status().isOk());
        equip(anna, "a", "outfit-knight").andExpect(status().isNoContent());
        mvc.perform(getS("/api/student/shop", anna, "b")).andExpect(status().isOk())
                .andExpect(jsonPath("$.energyBalance").value(50)).andExpect(jsonPath("$.items[0].owned").value(false));
        equip(anna, "b", "outfit-knight").andExpect(status().isNotFound());
        buy(anna, "b", "outfit-knight").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENERGY_INSUFFICIENT"));
        mvc.perform(getS("/api/student/progress", anna, "b")).andExpect(jsonPath("$.outfit").doesNotExist());
    }

    @Test
    void aStudentWithNoStatsAtTheCenterCannotBuy() throws Exception {
        // Chưa có thống kê thì cấp 1 và 0 năng lượng: món cấp 2 báo khoá cấp; món không đòi cấp báo thiếu năng lượng.
        buy(anna, "b", "outfit-dj").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_LOCKED"));
        jdbc.update("UPDATE shop_items SET required_level = 1 WHERE key = 'outfit-dj'");
        try {
            buy(anna, "b", "outfit-dj").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENERGY_INSUFFICIENT"));
        } finally {
            jdbc.update("UPDATE shop_items SET required_level = 2 WHERE key = 'outfit-dj'");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_items WHERE center_id = ?", Long.class, centerB)).isZero();
    }

    @Test
    void theShopNeedsALogin() throws Exception {
        mvc.perform(get("/api/student/shop").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/student/shop/items/outfit-dj/buy").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
    }

    // ── Xếp hạng ──────────────────────────────────────────────────────────────

    @Test
    void theLeaderboardShowsTheEquippedOutfitAndFrameOfEachEntry() throws Exception {
        jdbc.update("UPDATE student_stats SET nickname = 'Anna' WHERE student_id = ?", anna.studentId());
        jdbc.update("UPDATE student_stats SET nickname = 'Bob' WHERE student_id = ?", bob.studentId());
        weeklyXp(anna, centerA, "(" + THIS_WEEK + ")", 90);
        weeklyXp(bob, centerA, "(" + THIS_WEEK + ")", 50);
        enroll(anna, centerA);
        buy(anna, "a", "outfit-knight").andExpect(status().isOk());
        buy(anna, "a", "frame-neon").andExpect(status().isOk());
        equip(anna, "a", "outfit-knight").andExpect(status().isNoContent());
        equip(anna, "a", "frame-neon").andExpect(status().isNoContent());
        mvc.perform(getS("/api/student/leaderboard", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].nickname").value("Anna")).andExpect(jsonPath("$.entries[0].outfit").value("outfit-knight"))
                .andExpect(jsonPath("$.entries[0].frame").value("frame-neon"))
                .andExpect(jsonPath("$.entries[1].nickname").value("Bob")).andExpect(jsonPath("$.entries[1].outfit").doesNotExist());
    }

    // ── Số câu SQL ────────────────────────────────────────────────────────────

    @Test
    void theShopAndProgressRunAFixedNumberOfStatementsWhateverTheOwnedItems() throws Exception {
        int fewShop = QueryCounter.count(() -> mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(status().isOk()));
        int fewProgress = QueryCounter.count(() -> mvc.perform(getS("/api/student/progress", anna, "a")).andExpect(status().isOk()));
        jdbc.update("UPDATE student_stats SET energy_balance = 100000 WHERE student_id = ?", anna.studentId());
        for (String key : List.of("outfit-knight", "outfit-explorer", "outfit-dj", "frame-neon", "theme-ocean", "theme-space")) {
            buy(anna, "a", key).andExpect(status().isOk());
            equip(anna, "a", key).andExpect(status().isNoContent());
        }
        assertThat(QueryCounter.count(() -> mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(status().isOk()))).isEqualTo(fewShop);
        assertThat(QueryCounter.count(() -> mvc.perform(getS("/api/student/progress", anna, "a")).andExpect(status().isOk()))).isEqualTo(fewProgress);
    }

    // ── Huy hiệu top 3 tuần ───────────────────────────────────────────────────

    @Test
    void theWeeklyJobAwardsTheTopThreeOfAFinishedWeekOnceAndOnlyToNamedStudents() throws Exception {
        String lastWeek = "(" + THIS_WEEK + " - 7)";
        List<StudentFixtures.Browser> ranked = new ArrayList<>(List.of(anna, bob));
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        ranked.add(students.login("student3@example.com", null));
        ranked.add(students.login("student4@example.com", null));
        StudentFixtures.Browser unnamed = students.login("student5@example.com", null);
        int[] xp = {100, 90, 80, 70};
        for (int i = 0; i < 4; i++) {
            stats(ranked.get(i), centerA, 0);
            jdbc.update("UPDATE student_stats SET nickname = ? WHERE student_id = ? AND center_id = ?", "Em " + i, ranked.get(i).studentId(), centerA);
            weeklyXp(ranked.get(i), centerA, lastWeek, xp[i]);
        }
        stats(unnamed, centerA, 0);
        weeklyXp(unnamed, centerA, lastWeek, 500); // XP cao nhất nhưng không biệt danh: không vào bảng, không có huy hiệu
        String monday = jdbc.queryForObject("SELECT " + lastWeek + "::text", String.class);

        assertThat(awarder.runOnce()).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT student_id FROM student_badges WHERE badge = 'WEEK_TOP3' AND scope = ? AND center_id = ?", UUID.class, monday, centerA))
                .containsExactlyInAnyOrder(ranked.get(0).studentId(), ranked.get(1).studentId(), ranked.get(2).studentId());
        // Chạy lại không trao thêm.
        assertThat(awarder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE badge = 'WEEK_TOP3'", Long.class)).isEqualTo(3);
        // Huy hiệu hiện ở /progress và mở khung.
        mvc.perform(getS("/api/student/progress", anna, "a")).andExpect(jsonPath("$.badges[?(@.badge == 'WEEK_TOP3')].scope").value(monday));
        mvc.perform(getS("/api/student/shop", anna, "a")).andExpect(jsonPath("$.items[4].locked").value(false));
        mvc.perform(getS("/api/student/shop", ranked.get(3), "a")).andExpect(jsonPath("$.items[4].locked").value(true));
    }

    @Test
    void theWeeklyJobSkipsTheCurrentWeekAndACenterWithTheLeaderboardOff() throws Exception {
        jdbc.update("UPDATE student_stats SET nickname = 'Anna' WHERE student_id = ?", anna.studentId());
        weeklyXp(anna, centerA, "(" + THIS_WEEK + ")", 100);
        assertThat(awarder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM week_top_awards", Long.class)).isZero(); // tuần chưa kết thúc: chưa đánh dấu

        weeklyXp(anna, centerA, "(" + THIS_WEEK + " - 7)", 100);
        jdbc.update("UPDATE centers SET leaderboard_enabled = false WHERE id = ?", centerA);
        assertThat(awarder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM week_top_awards WHERE center_id = ?", Long.class, centerA)).isEqualTo(1); // đã xét
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE badge = 'WEEK_TOP3'", Long.class)).isZero();
    }

    @Test
    void theWeeklyJobIgnoresWeeksOlderThanTheLookback() throws Exception {
        jdbc.update("UPDATE student_stats SET nickname = 'Anna' WHERE student_id = ?", anna.studentId());
        weeklyXp(anna, centerA, "(" + THIS_WEEK + " - 7 * " + (WeekTopAwarder.LOOKBACK_WEEKS + 3) + ")", 100);
        assertThat(awarder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM week_top_awards", Long.class)).isZero();
    }

    @Test
    void theCatchUpNeverReachesWeeksThePurgerMayHaveDeleted() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'leaderboard.keep_weeks'");
        try {
            jdbc.update("UPDATE student_stats SET nickname = 'Anna' WHERE student_id = ?", anna.studentId());
            // keep_weeks = 2: tuần xét xa nhất là THIS_WEEK - 14 (tuần đó purger xoá hay giữ tuỳ thứ trong tuần: thứ Hai nó còn, nên không đặt dữ liệu ở đó). Tuần
            // THIS_WEEK - 21 luôn nằm ngoài tầm với vào mọi ngày.
            weeklyXp(anna, centerA, "(" + THIS_WEEK + " - 21)", 100);
            assertThat(awarder.runOnce()).isZero();
            weeklyXp(anna, centerA, "(" + THIS_WEEK + " - 7)", 100);
            assertThat(awarder.runOnce()).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '26' WHERE key = 'leaderboard.keep_weeks'");
        }
    }

    @Test
    void theTopCountIsASetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'leaderboard.week_top_count'");
        try {
            jdbc.update("UPDATE student_stats SET nickname = 'Anna' WHERE student_id = ?", anna.studentId());
            jdbc.update("UPDATE student_stats SET nickname = 'Bob' WHERE student_id = ?", bob.studentId());
            weeklyXp(anna, centerA, "(" + THIS_WEEK + " - 7)", 100);
            weeklyXp(bob, centerA, "(" + THIS_WEEK + " - 7)", 90);
            assertThat(awarder.runOnce()).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'leaderboard.week_top_count'");
        }
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private void stats(StudentFixtures.Browser student, UUID center, int energy) {
        jdbc.update("""
                INSERT INTO student_stats (student_id, center_id, energy_balance, xp_total) VALUES (?, ?, ?, 1000000)
                ON CONFLICT (student_id, center_id) DO UPDATE SET energy_balance = EXCLUDED.energy_balance, xp_total = EXCLUDED.xp_total""", student.studentId(), center, energy);
        // XP lớn: cấp cao, nên các món khoá theo cấp (V79) mua được. Test khoá theo cấp tự đặt lại XP.
    }

    private void weeklyXp(StudentFixtures.Browser student, UUID center, String weekSql, int xp) {
        jdbc.update("INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (?, " + weekSql + ", ?, ?, ?)", center, student.studentId(), UUID.randomUUID(), xp);
    }

    /** Hồ sơ trung tâm và một khoá còn hạn: bảng xếp hạng chỉ mở cho em có khoá ở trung tâm. */
    private void enroll(StudentFixtures.Browser student, UUID center) {
        UUID course = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Khoá', ?)", course, center, staffId);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, course);
    }

    private int balance(StudentFixtures.Browser student, UUID center) {
        return jdbc.queryForObject("SELECT energy_balance FROM student_stats WHERE student_id = ? AND center_id = ?", Integer.class, student.studentId(), center);
    }

    private ResultActions buyAt(StudentFixtures.Browser by, String key, int seenPrice) throws Exception {
        return mvc.perform(post("/api/student/shop/items/" + key + "/buy").param("price", String.valueOf(seenPrice)).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private List<String> equipped(StudentFixtures.Browser student) {
        return jdbc.queryForList("SELECT item_key FROM student_items WHERE student_id = ? AND equipped", String.class, student.studentId());
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions buy(StudentFixtures.Browser by, String suffix, String key) throws Exception {
        return mvc.perform(post("/api/student/shop/items/" + key + "/buy").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions equip(StudentFixtures.Browser by, String suffix, String key) throws Exception {
        return mvc.perform(put("/api/student/shop/items/" + key + "/equip").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions unequip(StudentFixtures.Browser by, String suffix, String key) throws Exception {
        return mvc.perform(delete("/api/student/shop/items/" + key + "/equip").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @SuppressWarnings("unused")
    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
