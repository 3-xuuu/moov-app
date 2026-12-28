package com.moovpark.moovapp.inbox.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.testsupport.QueryCounter;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StaffNoticeRows;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Hộp thư nhân sự (Nhóm 17, N1): gộp và chống trùng, ai nhận, ai đọc được, và việc ghi thông báo không làm hỏng việc chính. */
@SpringBootTest
@AutoConfigureMockMvc
class StaffInboxIT {

    private static final String CENTER = "/api/admin/notifications";
    private static final String MOOV = "/api/moov-admin/notifications";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    StaffNotices notices;
    @Autowired
    TransactionTemplate tx;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    UUID ownerAId;
    UUID teacherAId;
    UUID ownerBId;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerAId = staff.createStaff("owner-a@example.com", "NONE");
        teacherAId = staff.createStaff("teacher-a@example.com", "NONE");
        ownerBId = staff.createStaff("owner-b@example.com", "NONE");
        staff.addMember(centerA, ownerAId, "OWNER", "ACTIVE");
        staff.addMember(centerA, teacherAId, "TEACHER", "ACTIVE");
        staff.addMember(centerB, ownerBId, "OWNER", "ACTIVE");
        ownerA = staff.login("owner-a@example.com");
        teacherA = staff.login("teacher-a@example.com");
        ownerB = staff.login("owner-b@example.com");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Gộp và chống trùng ────────────────────────────────────────────────────

    @Test
    void groupedEventsAddUpUntilReadThenStartAgain() throws Exception {
        inTx(() -> notices.toOwnerGrouped(centerA, StaffInbox.Kind.INQUIRY_NEW, 1));
        inTx(() -> notices.toOwnerGrouped(centerA, StaffInbox.Kind.INQUIRY_NEW, 4));
        inTx(() -> notices.toOwnerGrouped(centerA, StaffInbox.Kind.INQUIRY_NEW, 0));
        assertThat(rows("INQUIRY_NEW")).singleElement().satisfies(row -> assertThat(row).containsEntry("count", 5).containsEntry("owner_only", true));

        read("a", ownerA, null).andExpect(jsonPath("$.marked").value(1)).andExpect(jsonPath("$.unread").value(0));
        inTx(() -> notices.toOwnerGrouped(centerA, StaffInbox.Kind.INQUIRY_NEW, 1));

        feed("a", ownerA, "").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.items[0].count").value(1)).andExpect(jsonPath("$.items[0].read").value(false));
    }

    @Test
    void theSameEventIsOnlyRecordedOnce() {
        inTx(() -> notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of("ref", "A"), "order:1"));
        inTx(() -> notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of("ref", "B"), "order:1"));
        inTx(() -> notices.toMoovAdmins(StaffInbox.Kind.CENTER_REGISTERED, Map.of(), "center:1"));
        assertThat(rows("ORDER_PAID")).singleElement().satisfies(row -> assertThat(row.get("params").toString()).contains("\"A\""));
    }

    @Test
    void parallelTransactionsKeepTheRightCount() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> running = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                running.add(pool.submit(() -> {
                    start.await();
                    inTx(() -> notices.toTeamGrouped(centerA, StaffInbox.Kind.CAPSTONE_WAITING, 1));
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : running) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(rows("CAPSTONE_WAITING")).hasSize(2).allSatisfy(row -> assertThat(row).containsEntry("count", threads));
    }

    // ── Không làm hỏng việc chính ─────────────────────────────────────────────

    @Test
    void aRolledBackTransactionLeavesNoNotice() {
        tx.executeWithoutResult(status -> {
            notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of(), "order:1");
            status.setRollbackOnly();
        });
        assertThat(rows("ORDER_PAID")).isEmpty();
    }

    @Test
    void aNoticeThatFailsDoesNotBreakTheMainTransaction() {
        tx.executeWithoutResult(status -> {
            jdbc.update("UPDATE centers SET name = 'Đổi tên' WHERE id = ?", centerA);
            // Khoá dài quá cột: câu INSERT lỗi trong Postgres. Việc chính trước và sau đó vẫn commit.
            notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of(), "k".repeat(200));
            jdbc.update("UPDATE centers SET name = name || ' rồi' WHERE id = ?", centerA);
        });
        assertThat(jdbc.queryForObject("SELECT name FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("Đổi tên rồi");
        assertThat(rows("ORDER_PAID")).isEmpty();
    }

    @Test
    void writingOutsideATransactionIsAProgrammingError() {
        assertThatThrownBy(() -> notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of(), "order:1"))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    @Test
    void nobodyToTellIsNotAnError() {
        UUID empty = staff.createCenter("center-empty");
        inTx(() -> notices.toOwner(empty, StaffInbox.Kind.ORDER_PAID, Map.of(), "order:1"));
        inTx(() -> notices.toTeamGrouped(empty, StaffInbox.Kind.CAPSTONE_WAITING, 3));
        assertThat(rows("ORDER_PAID")).isEmpty();
        assertThat(rows("CAPSTONE_WAITING")).isEmpty();
    }

    // ── Ai nhận ───────────────────────────────────────────────────────────────

    @Test
    void onlyActiveMembersWithAnOpenAccountAreTold() {
        UUID removed = staff.createStaff("removed@example.com", "NONE");
        UUID invited = staff.createStaff("invited@example.com", "NONE");
        UUID disabled = staff.createStaff("disabled@example.com", "NONE");
        staff.addMember(centerA, removed, "TEACHER", "DISABLED");
        staff.addMember(centerA, invited, "TEACHER", "INVITED");
        staff.addMember(centerA, disabled, "TEACHER", "ACTIVE");
        jdbc.update("UPDATE staff_users SET disabled_at = now() WHERE id = ?", disabled);

        inTx(() -> notices.toTeamGrouped(centerA, StaffInbox.Kind.CAPSTONE_WAITING, 1));
        for (UUID person : List.of(removed, invited, disabled, ownerBId)) {
            inTx(() -> notices.toPerson(centerA, person, StaffInbox.Kind.AI_JOB_DONE, Map.of(), "ai-job:" + person));
        }
        inTx(() -> notices.toPerson(centerA, teacherAId, StaffInbox.Kind.AI_JOB_DONE, Map.of(), "ai-job:x"));

        assertThat(StaffNoticeRows.recipients(jdbc, "CAPSTONE_WAITING")).containsExactly("owner-a@example.com", "teacher-a@example.com");
        assertThat(StaffNoticeRows.recipients(jdbc, "AI_JOB_DONE")).containsExactly("teacher-a@example.com");
    }

    // ── Đọc hộp thư ───────────────────────────────────────────────────────────

    @Test
    void aTeacherAndADemotedOwnerNeverSeeOwnerOnlyRows() throws Exception {
        inTx(() -> notices.toOwner(centerA, StaffInbox.Kind.TOPUP_PAID, Map.of("credits", 100), "topup:1"));
        inTx(() -> notices.toTeamGrouped(centerA, StaffInbox.Kind.CAPSTONE_WAITING, 2));
        // Giả sử giáo viên từng là chủ: dòng owner_only còn trong hộp thư nhưng không đọc được nữa.
        jdbc.update("UPDATE staff_notifications SET staff_user_id = ? WHERE kind = 'TOPUP_PAID'", teacherAId);

        feed("a", teacherA, "").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.items[0].kind").value("CAPSTONE_WAITING")).andExpect(jsonPath("$.items[0].count").value(2));
        unreadCount("a", teacherA).andExpect(jsonPath("$.unread").value(1));
        read("a", teacherA, null).andExpect(jsonPath("$.marked").value(1));
        assertThat(jdbc.queryForObject("SELECT read_at IS NULL FROM staff_notifications WHERE kind = 'TOPUP_PAID'", Boolean.class)).isTrue();
    }

    @Test
    void eachPersonAndCenterHasItsOwnInbox() throws Exception {
        // Chủ trung tâm A cũng dạy ở B: hai hộp thư riêng.
        staff.addMember(centerB, ownerAId, "TEACHER", "ACTIVE");
        inTx(() -> notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of("ref", "A"), "order:a"));
        inTx(() -> notices.toTeamGrouped(centerB, StaffInbox.Kind.CAPSTONE_WAITING, 1));
        long ofA = jdbc.queryForObject("SELECT id FROM staff_notifications WHERE center_id = ? AND staff_user_id = ?", Long.class, centerA, ownerAId);

        feed("a", ownerA, "").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].kind").value("ORDER_PAID"))
                .andExpect(jsonPath("$.items[0].params.ref").value("A"));
        feed("b", ownerA, "").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].kind").value("CAPSTONE_WAITING"));
        // Người của B không đọc được, không đánh dấu được dòng của A; người ngoài A không vào được hộp thư ở A.
        feed("b", ownerB, "").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].kind").value("CAPSTONE_WAITING"));
        read("b", ownerB, "{\"ids\":[" + ofA + "]}").andExpect(jsonPath("$.marked").value(0));
        read("b", ownerA, "{\"ids\":[" + ofA + "]}").andExpect(jsonPath("$.marked").value(0));
        read("a", teacherA, "{\"ids\":[" + ofA + "]}").andExpect(jsonPath("$.marked").value(0));
        feed("a", ownerB, "").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        unreadCount("a", ownerB).andExpect(status().isForbidden());
        read("a", ownerB, null).andExpect(status().isForbidden());
        unreadCount("a", ownerA).andExpect(jsonPath("$.unread").value(1));
        mvc.perform(get(CENTER).header("X-Forwarded-Host", "center-a.app.moovpark.com")).andExpect(status().isUnauthorized());
    }

    @Test
    void readingMarksOnlyWhatWasAskedAndTheListFiltersAndPages() throws Exception {
        for (int i = 1; i <= 3; i++) {
            String ref = "R" + i;
            inTx(() -> notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of("ref", ref), "order:" + ref));
        }
        JsonNode first = body(feed("a", ownerA, "?size=2"));
        assertThat(first.get("total").asLong()).isEqualTo(3);
        assertThat(first.get("unread").asLong()).isEqualTo(3);
        assertThat(first.get("items")).hasSize(2);
        assertThat(first.at("/items/0/params/ref").asText()).isEqualTo("R3");
        assertThat(first.at("/items/0/createdAt").asText()).isNotBlank();
        assertThat(first.at("/items/0/updatedAt").asText()).isNotBlank();
        feed("a", ownerA, "?size=2&page=5").andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.total").value(3));

        read("a", ownerA, "{\"ids\":[]}").andExpect(jsonPath("$.marked").value(0)).andExpect(jsonPath("$.unread").value(3));
        long id = first.at("/items/0/id").asLong();
        read("a", ownerA, "{\"ids\":[" + id + "]}").andExpect(jsonPath("$.marked").value(1)).andExpect(jsonPath("$.unread").value(2));
        feed("a", ownerA, "?unread=true").andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items.length()").value(2));
        read("a", ownerA, "{}").andExpect(jsonPath("$.marked").value(2)).andExpect(jsonPath("$.unread").value(0));
        feed("a", ownerA, "").andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.items[0].read").value(true));
    }

    @Test
    void theUnreadCountCostsOneQueryMoreThanThePermissionCheck() throws Exception {
        int empty = QueryCounter.count(() -> unreadCount("a", ownerA).andExpect(status().isOk()));
        for (int i = 0; i < 5; i++) {
            String key = "order:" + i;
            inTx(() -> notices.toOwner(centerA, StaffInbox.Kind.ORDER_PAID, Map.of(), key));
        }
        assertThat(QueryCounter.count(() -> unreadCount("a", ownerA).andExpect(jsonPath("$.unread").value(5)))).isEqualTo(empty);
    }

    // ── Khu Moov admin ────────────────────────────────────────────────────────

    @Test
    void aMoovAdminWhoAlsoRunsACenterHasTwoSeparateInboxes() throws Exception {
        StaffFixtures.Admin admin = staff.newAdmin();
        staff.addMember(centerA, admin.id(), "TEACHER", "ACTIVE");
        inTx(() -> notices.toMoovAdmins(StaffInbox.Kind.CENTER_REGISTERED, Map.of("centerId", centerB, "slug", "center-b"), "center:" + centerB));
        inTx(() -> notices.toPerson(centerA, admin.id(), StaffInbox.Kind.AI_JOB_DONE, Map.of(), "ai-job:1"));

        mvc.perform(get(MOOV).cookie(admin.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].kind").value("CENTER_REGISTERED")).andExpect(jsonPath("$.items[0].centerName").value("Center center-b"))
                .andExpect(jsonPath("$.items[0].params.slug").value("center-b"));
        mvc.perform(get(MOOV + "/unread-count").cookie(admin.cookie())).andExpect(jsonPath("$.unread").value(1));
        feed("a", admin.cookie(), "").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].kind").value("AI_JOB_DONE"));
        long ofCenter = jdbc.queryForObject("SELECT id FROM staff_notifications WHERE area = 'CENTER'", Long.class);
        mvc.perform(post(MOOV + "/read").header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + ofCenter + "]}")).andExpect(jsonPath("$.marked").value(0));
        mvc.perform(post(MOOV + "/read").header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie()))
                .andExpect(jsonPath("$.marked").value(1)).andExpect(jsonPath("$.unread").value(0));
        unreadCount("a", admin.cookie()).andExpect(jsonPath("$.unread").value(1));
        // Chủ trung tâm thường không vào được hộp thư của Moov.
        mvc.perform(get(MOOV).cookie(ownerA)).andExpect(status().isForbidden());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private void inTx(Runnable work) {
        tx.executeWithoutResult(status -> work.run());
    }

    private List<Map<String, Object>> rows(String kind) {
        return StaffNoticeRows.of(jdbc, kind);
    }

    private ResultActions feed(String suffix, Cookie by, String query) throws Exception {
        return mvc.perform(get(CENTER + query).header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").cookie(by));
    }

    private ResultActions unreadCount(String suffix, Cookie by) throws Exception {
        return mvc.perform(get(CENTER + "/unread-count").header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").cookie(by));
    }

    private ResultActions read(String suffix, Cookie by, String body) throws Exception {
        var request = post(CENTER + "/read").header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
}
