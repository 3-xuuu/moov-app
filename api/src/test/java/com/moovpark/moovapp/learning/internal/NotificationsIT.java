package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.InAppNotifications;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hộp thư trong app (plan GĐ2 B15): đẩy có khoá chống trùng (kể cả song song), đọc trang, đếm chưa đọc, đánh dấu đã đọc, dữ liệu tách theo
 * học sinh và trung tâm, rương tuần sẵn sàng tính lúc đọc, số câu SELECT cố định.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationsIT {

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
    InAppNotifications notifications;
    @Autowired
    TransactionTemplate tx;
    final ObjectMapper json = new ObjectMapper();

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

    // ── Đẩy ───────────────────────────────────────────────────────────────────

    @Test
    void pushingTheSameKeyTwiceCreatesOneNotificationButTheKeyIsPerStudentAndCenter() {
        assertThat(push(anna, centerA, "k1")).isTrue();
        assertThat(push(anna, centerA, "k1")).isFalse();
        assertThat(push(bob, centerA, "k1")).isTrue();
        assertThat(push(anna, centerB, "k1")).isTrue();
        assertThat(push(anna, centerA, "k2")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(4);
    }

    @Test
    void pushingToManyPeopleInOneCallSkipsTheOnesWhoAlreadyHaveIt() {
        push(anna, centerA, "bulk");
        int inserted = tx.execute(s -> notifications.pushAll(List.of(new InAppNotifications.Target(anna.studentId(), centerA),
                new InAppNotifications.Target(bob.studentId(), centerA)), InAppNotifications.Kind.RANK_UP, Map.of("from", 5, "to", 1), "bulk"));
        assertThat(inserted).isEqualTo(1);
    }

    @Test
    void pushingInParallelWithTheSameKeyCreatesExactlyOne() throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<Boolean>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return push(anna, centerA, "race");
                }));
            }
            start.countDown();
            long created = 0;
            for (java.util.concurrent.Future<Boolean> f : futures) {
                created += f.get() ? 1 : 0;
            }
            assertThat(created).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications WHERE dedupe_key = 'race'", Long.class)).isEqualTo(1);
    }

    @Test
    void pushingOutsideATransactionIsRefused() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> notifications.push(anna.studentId(), centerA, InAppNotifications.Kind.RANK_UP, Map.of(), "x"))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Test
    void theFeedListsNewestFirstWithParamsUnreadCountAndPaging() throws Exception {
        for (int i = 1; i <= 5; i++) {
            tx.executeWithoutResult(s -> notifications.push(anna.studentId(), centerA, InAppNotifications.Kind.RANK_UP, Map.of("from", 9, "to", 2), "k" + System.nanoTime()));
        }
        tx.executeWithoutResult(s -> notifications.push(anna.studentId(), centerA, InAppNotifications.Kind.CONTENT_NEW, Map.of("courseTitle", "Starters", "newLessons", 2), "last"));
        feed(anna, "a", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6)).andExpect(jsonPath("$.unread").value(6)).andExpect(jsonPath("$.items.length()").value(6))
                .andExpect(jsonPath("$.items[0].kind").value("CONTENT_NEW")).andExpect(jsonPath("$.items[0].params.courseTitle").value("Starters"))
                .andExpect(jsonPath("$.items[0].params.newLessons").value(2)).andExpect(jsonPath("$.items[0].read").value(false))
                .andExpect(jsonPath("$.items[1].kind").value("RANK_UP")).andExpect(jsonPath("$.items[1].params.to").value(2))
                .andExpect(jsonPath("$.weekChest").doesNotExist());
        feed(anna, "a", "?size=4&page=1").andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.total").value(6)).andExpect(jsonPath("$.unread").value(6));
        feed(anna, "a", "?size=4&page=9").andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.total").value(6));
        feed(anna, "a", "?size=100000").andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void theBellCountsOnlyUnreadOfThisStudentAndCenterWithoutTheFeedWork() throws Exception {
        push(anna, centerA, "mine");
        push(anna, centerA, "mine2");
        push(bob, centerA, "his");
        push(anna, centerB, "other-center");
        mvc.perform(get("/api/student/notifications/unread-count").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(2));
        read(anna, "a", "{}").andExpect(status().isOk());
        mvc.perform(get("/api/student/notifications/unread-count").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(jsonPath("$.unread").value(0));
        mvc.perform(get("/api/student/notifications/unread-count").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void markingReadWorksByIdOrForTheWholeBoxAndKeepsTheFirstReadTime() throws Exception {
        push(anna, centerA, "n1");
        push(anna, centerA, "n2");
        push(anna, centerA, "n3");
        List<Long> ids = jdbc.queryForList("SELECT id FROM student_notifications WHERE student_id = ? ORDER BY id", Long.class, anna.studentId());
        read(anna, "a", "{\"ids\":[" + ids.get(0) + "]}").andExpect(status().isOk()).andExpect(jsonPath("$.marked").value(1)).andExpect(jsonPath("$.unread").value(2));
        String firstRead = jdbc.queryForObject("SELECT read_at::text FROM student_notifications WHERE id = ?", String.class, ids.get(0));
        read(anna, "a", "{\"ids\":[" + ids.get(0) + "," + ids.get(1) + "]}").andExpect(jsonPath("$.marked").value(1)).andExpect(jsonPath("$.unread").value(1));
        assertThat(jdbc.queryForObject("SELECT read_at::text FROM student_notifications WHERE id = ?", String.class, ids.get(0))).isEqualTo(firstRead);
        read(anna, "a", "{\"ids\":[]}").andExpect(jsonPath("$.marked").value(0)).andExpect(jsonPath("$.unread").value(1)); // danh sách rỗng: không đọc gì
        read(anna, "a", "{}").andExpect(jsonPath("$.marked").value(1)).andExpect(jsonPath("$.unread").value(0));
        feed(anna, "a", "").andExpect(jsonPath("$.unread").value(0)).andExpect(jsonPath("$.items[0].read").value(true));
        push(anna, centerA, "n4");
        read(anna, "a", null).andExpect(jsonPath("$.marked").value(1)); // không body: đọc hết
        read(anna, "a", "{\"ids\":[" + "1,".repeat(100) + "1]}").andExpect(status().isBadRequest()); // tối đa 100 id
    }

    @Test
    void anotherStudentOrCenterNeitherSeesNorMarksYourNotifications() throws Exception {
        push(anna, centerA, "mine");
        push(bob, centerA, "his");
        push(anna, centerB, "other-center");
        feed(bob, "a", "").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.unread").value(1));
        feed(anna, "b", "").andExpect(jsonPath("$.total").value(1));
        Long annaId = jdbc.queryForObject("SELECT id FROM student_notifications WHERE student_id = ? AND center_id = ?", Long.class, anna.studentId(), centerA);
        read(bob, "a", "{\"ids\":[" + annaId + "]}").andExpect(jsonPath("$.marked").value(0)).andExpect(jsonPath("$.unread").value(1));
        read(anna, "b", "{\"ids\":[" + annaId + "]}").andExpect(jsonPath("$.marked").value(0));
        assertThat(jdbc.queryForObject("SELECT read_at IS NULL FROM student_notifications WHERE id = ?", Boolean.class, annaId)).isTrue();
        // Đọc hết ở trung tâm A không đụng trung tâm B.
        read(anna, "a", "{}").andExpect(jsonPath("$.marked").value(1));
        feed(anna, "b", "").andExpect(jsonPath("$.unread").value(1));
    }

    @Test
    void theFeedNeedsALoginAndAKnownCenter() throws Exception {
        mvc.perform(get("/api/student/notifications").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/student/notifications/read").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/notifications").header("X-Forwarded-Host", host("zzz")).cookie(anna.cookies())).andExpect(status().isNotFound());
    }

    @Test
    void aReadyWeekChestShowsInTheFeedWithoutBeingStored() throws Exception {
        jdbc.update("INSERT INTO student_stats (student_id, center_id) VALUES (?, ?)", anna.studentId(), centerA);
        feed(anna, "a", "").andExpect(jsonPath("$.weekChest").doesNotExist());
        for (int i = 0; i < 7; i++) {
            jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id) VALUES (?, ?, " + THIS_WEEK + " - 7 + ?, ?, ?)",
                    anna.studentId(), centerA, i, UUID.randomUUID(), UUID.randomUUID());
        }
        feed(anna, "a", "").andExpect(jsonPath("$.weekChest.claimable").value(true)).andExpect(jsonPath("$.weekChest.days").value(7))
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.unread").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isZero();
    }

    @Test
    void theFeedRunsAFixedNumberOfStatementsWhateverTheNumberOfNotifications() throws Exception {
        push(anna, centerA, "first");
        feed(anna, "a", "").andExpect(status().isOk()); // làm nóng
        int few = QueryCounter.count(() -> feed(anna, "a", "").andExpect(status().isOk()));
        for (int i = 0; i < 60; i++) {
            push(anna, centerA, "bulk" + i);
        }
        assertThat(QueryCounter.count(() -> feed(anna, "a", "?size=50").andExpect(status().isOk()))).isEqualTo(few);
        assertThat(QueryCounter.count(() -> read(anna, "a", "{}").andExpect(status().isOk()))).isLessThanOrEqualTo(3);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private boolean push(StudentFixtures.Browser student, UUID center, String key) {
        return Boolean.TRUE.equals(tx.execute(s -> notifications.push(student.studentId(), center, InAppNotifications.Kind.RANK_UP, Map.of("from", 4, "to", 1), key)));
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions feed(StudentFixtures.Browser by, String suffix, String query) throws Exception {
        return mvc.perform(get("/api/student/notifications" + query).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions read(StudentFixtures.Browser by, String suffix, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/student/notifications/read").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies());
        return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @SuppressWarnings("unused")
    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
