package com.moovpark.moovapp.learning.internal;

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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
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

/**
 * Đồ sưu tầm của bản đồ (C7, V80): chỉ món trong danh mục (danh sách cho phép), tìm lặp không đổi gì, album tách theo học sinh và theo trung tâm (A/B), không thưởng năng lượng hay XP, và số câu SQL
 * của album không tăng theo số món đã tìm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CollectiblesIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;

    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.createCenter("center-a");
        fixtures.createCenter("center-b");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void findingAnItemIsCreatedOnceThenRepeatsChangeNothingAndGiveNoReward() throws Exception {
        find(anna, "a", "castle", "castle-crown").andExpect(status().isCreated()).andExpect(jsonPath("$.created").value(true)).andExpect(jsonPath("$.foundCount").value(1))
                .andExpect(jsonPath("$.total").value(8));
        find(anna, "a", "castle", "castle-crown").andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.foundCount").value(1));
        find(anna, "a", "castle", "castle-key").andExpect(status().isCreated()).andExpect(jsonPath("$.foundCount").value(2));
        assertThat(count("student_collectibles")).isEqualTo(2);
        // Không thưởng năng lượng hay XP: chưa có dòng thống kê nào được tạo ra.
        assertThat(count("student_stats")).isZero();
        assertThat(count("energy_ledger")).isZero();
    }

    @Test
    void onlyItemsInTheCatalogAreAcceptedAndNothingIsStoredOtherwise() throws Exception {
        find(anna, "a", "castle", "castle-nope").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COLLECTIBLE_INVALID"));
        find(anna, "a", "atlantis", "castle-crown").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COLLECTIBLE_INVALID"));
        // Món của thế giới này không đặt được vào thế giới khác.
        find(anna, "a", "sky", "castle-crown").andExpect(status().isBadRequest());
        find(anna, "a", "castle", "x'); DROP TABLE student_collectibles; --").andExpect(status().isBadRequest());
        find(anna, "a", "", "castle-crown").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(post("/api/student/collectibles").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(count("student_collectibles")).isZero();
    }

    @Test
    void albumsAreSeparatePerStudentAndPerCenter() throws Exception {
        find(anna, "a", "castle", "castle-crown").andExpect(status().isCreated());
        find(anna, "b", "castle", "castle-bell").andExpect(status().isCreated());

        // Album của Anna ở A: một món Lâu Đài; mọi thế giới đều có trong danh sách với tổng số món.
        mvc.perform(get("/api/student/collectibles").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8)).andExpect(jsonPath("$[0].world").value("sky")).andExpect(jsonPath("$[7].world").value("castle")).andExpect(jsonPath("$[?(@.world=='castle')].found[0].item").value("castle-crown"))
                .andExpect(jsonPath("$[?(@.world=='castle')].total").value(8)).andExpect(jsonPath("$[?(@.world=='sky')].found.length()").value(0));
        // Ở B Anna chỉ thấy món của B; Bob không thấy gì của Anna.
        mvc.perform(get("/api/student/collectibles").header("X-Forwarded-Host", host("b")).cookie(anna.cookies())).andExpect(jsonPath("$[?(@.world=='castle')].found[0].item").value("castle-bell"));
        mvc.perform(get("/api/student/collectibles").header("X-Forwarded-Host", host("a")).cookie(bob.cookies())).andExpect(jsonPath("$[?(@.world=='castle')].found.length()").value(0));
    }

    @Test
    void theAlbumNeedsALoginAndAKnownCenter() throws Exception {
        mvc.perform(get("/api/student/collectibles").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/student/collectibles").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"world\":\"castle\",\"item\":\"castle-crown\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/collectibles").header("X-Forwarded-Host", host("zzz")).cookie(anna.cookies())).andExpect(status().isNotFound());
    }

    @Test
    void findingTheSameItemInParallelStoresOneRowAndExactlyOneRequestCreatesIt() throws Exception {
        List<Integer> statuses = inParallel(6, () -> find(anna, "a", "castle", "castle-throne").andReturn().getResponse().getStatus());
        assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 200).hasSize(5);
        assertThat(count("student_collectibles")).isEqualTo(1);
    }

    @Test
    void theAlbumRunsAFixedNumberOfStatementsWhateverTheNumberOfItemsFound() throws Exception {
        find(anna, "a", "castle", "castle-crown").andExpect(status().isCreated());
        int few = QueryCounter.count(() -> mvc.perform(get("/api/student/collectibles").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk()));
        for (String item : List.of("castle-key", "castle-book", "castle-candy", "castle-rainbow", "castle-bell")) {
            find(anna, "a", "castle", item).andExpect(status().isCreated());
        }
        assertThat(QueryCounter.count(() -> mvc.perform(get("/api/student/collectibles").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk()))).isEqualTo(few);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions find(StudentFixtures.Browser by, String suffix, String world, String item) throws Exception {
        String body = "{\"world\":\"" + world + "\",\"item\":\"" + item.replace("\"", "'") + "\"}";
        return mvc.perform(post("/api/student/collectibles").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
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
}
