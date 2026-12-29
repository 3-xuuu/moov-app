package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.QueryCounter;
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
 * Năng lượng, nhiệm vụ hằng ngày, rương tuần và rương chặng (plan GĐ2 B12): tiến độ đúng luật, nhận thưởng hai lần (kể cả song song)
 * chỉ cộng một lần, sổ năng lượng khớp số dư, dữ liệu tách theo trung tâm, số câu SELECT của màn nhiệm vụ không tăng theo số dòng.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EnergyQuestsIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    // Hôm nay và đầu tuần theo giờ của trung tâm (múi giờ mặc định Asia/Ho_Chi_Minh), tính bằng SQL để test không phụ thuộc giờ máy.
    private static final String TODAY = "(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";
    private static final String THIS_WEEK = "date_trunc('week', now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";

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
    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    UUID module1;
    UUID module2;
    /** Hai bài tập của chặng 1 (bài học 1), rồi hai bài tập của chặng 2 (bài học 2). */
    final List<UUID> activities = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID ownerId = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, ownerId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Starters")).andExpect(status().isCreated())).get("id").asText());
        module1 = addModule("Unit 1");
        module2 = addModule("Unit 2");
        for (UUID module : List.of(module1, module2)) {
            staff(post(base() + "/modules/" + module + "/lessons"), Map.of("title", "Bài", "kind", "STANDARD")).andExpect(status().isCreated());
            UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, module);
            for (int i = 0; i < 2; i++) {
                staff(post(base() + "/lessons/" + lesson + "/activities"), Map.of("type", "MCQ", "title", "Câu " + (i + 1), "content", json.readTree(MCQ))).andExpect(status().isCreated());
            }
        }
        activities.addAll(jdbc.queryForList("""
                SELECT a.id FROM activities a JOIN lessons l ON l.id = a.lesson_id JOIN course_modules m ON m.id = l.module_id
                 WHERE a.course_id = ? ORDER BY m.position, a.position""", UUID.class, course));
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        enroll(anna);
        enroll(bob);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Nhiệm vụ ──────────────────────────────────────────────────────────────

    @Test
    void theBoardListsOnlyEnabledQuestsWithTheNextResetAndNoProgressYet() throws Exception {
        // Sổ tay trống (khoá không có thẻ từ): nhiệm vụ "ôn từ hay sai" không hiện vì không làm được.
        board(anna, "a").andExpect(status().isOk())
                .andExpect(jsonPath("$.quests.length()").value(2))
                .andExpect(jsonPath("$.quests[0].key").value("lessons-2")).andExpect(jsonPath("$.quests[0].progress").value(0))
                .andExpect(jsonPath("$.quests[0].target").value(2)).andExpect(jsonPath("$.quests[0].rewardEnergy").value(20))
                .andExpect(jsonPath("$.quests[1].key").value("correct-5"))
                .andExpect(jsonPath("$.energyBalance").value(0)).andExpect(jsonPath("$.weekChest.claimable").value(false))
                .andExpect(jsonPath("$.moduleChests.length()").value(0)).andExpect(jsonPath("$.resetsAt").exists());
        // Có từ trong Sổ tay thì nhiệm vụ hiện.
        jdbc.update("INSERT INTO vocab_entries (student_id, center_id, course_id, term_key, term, meaning) VALUES (?, ?, ?, 'w0', 'w0', 'n')", anna.studentId(), centerA, course);
        try {
            board(anna, "a").andExpect(jsonPath("$.quests.length()").value(3)).andExpect(jsonPath("$.quests[2].key").value("review-5"));
        } finally {
            jdbc.update("DELETE FROM vocab_entries WHERE student_id = ?", anna.studentId());
        }
    }

    @Test
    void theCorrectStreakCountsFirstScoredAttemptsOnlyAndBreaksOnAWrongAnswer() throws Exception {
        submit(anna, activities.get(0), "a");
        submit(anna, activities.get(1), "b");
        // Làm lại câu 1 và câu 2 cho đúng: không phải lần đầu nên không nối chuỗi.
        submit(anna, activities.get(0), "a");
        submit(anna, activities.get(1), "a");
        submit(anna, activities.get(2), "a");
        submit(anna, activities.get(3), "a");
        // Đúng, sai (chuỗi về 0), đúng, đúng: chuỗi dài nhất trong ngày là 2.
        board(anna, "a").andExpect(jsonPath("$.quests[1].progress").value(2)).andExpect(jsonPath("$.quests[1].completed").value(false));
        assertThat(jdbc.queryForObject("SELECT run FROM quest_progress WHERE student_id = ? AND quest_key = 'correct-5'", Integer.class, anna.studentId())).isEqualTo(2);
        // Bob không bị ảnh hưởng.
        board(bob, "a").andExpect(jsonPath("$.quests[1].progress").value(0));
    }

    @Test
    void finishingLessonsFillsTheQuestAndTheRewardCanBeClaimedOnce() throws Exception {
        claimQuest(anna, "a", "lessons-2").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUEST_NOT_COMPLETE"));
        submit(anna, activities.get(0), "a");
        board(anna, "a").andExpect(jsonPath("$.quests[0].progress").value(0));
        submit(anna, activities.get(1), "a");
        board(anna, "a").andExpect(jsonPath("$.quests[0].progress").value(1));
        claimQuest(anna, "a", "lessons-2").andExpect(status().isConflict());
        submit(anna, activities.get(2), "a");
        submit(anna, activities.get(3), "a");
        board(anna, "a").andExpect(jsonPath("$.quests[0].progress").value(2)).andExpect(jsonPath("$.quests[0].completed").value(true))
                .andExpect(jsonPath("$.quests[0].claimed").value(false));

        claimQuest(anna, "a", "lessons-2").andExpect(status().isOk())
                .andExpect(jsonPath("$.energyGained").value(20)).andExpect(jsonPath("$.energyBalance").value(20)).andExpect(jsonPath("$.alreadyClaimed").value(false));
        // Bấm lại: 200, không cộng.
        claimQuest(anna, "a", "lessons-2").andExpect(status().isOk())
                .andExpect(jsonPath("$.energyGained").value(0)).andExpect(jsonPath("$.energyBalance").value(20)).andExpect(jsonPath("$.alreadyClaimed").value(true));
        board(anna, "a").andExpect(jsonPath("$.energyBalance").value(20)).andExpect(jsonPath("$.quests[0].claimed").value(true));
        assertLedgerMatches(anna, 20, 1);
        // Làm lại bài học đã xong không đếm thêm; nhiệm vụ không tồn tại hay đang tắt là 404.
        submit(anna, activities.get(0), "a");
        board(anna, "a").andExpect(jsonPath("$.quests[0].progress").value(2));
        claimQuest(anna, "a", "no-such-quest").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("QUEST_NOT_FOUND"));
        claimQuest(anna, "a", "speaking-3").andExpect(status().isNotFound());
    }

    @Test
    void claimingTheSameQuestInParallelAddsTheRewardExactlyOnce() throws Exception {
        completeAllLessons(anna);
        List<JsonNode> results = inParallel(8, () -> body(claimQuest(anna, "a", "lessons-2").andExpect(status().isOk())));
        assertThat(results).filteredOn(r -> !r.get("alreadyClaimed").asBoolean()).hasSize(1);
        assertThat(results).allMatch(r -> r.get("energyBalance").asInt() == 20 || r.get("alreadyClaimed").asBoolean());
        assertLedgerMatches(anna, 20, 1);
    }

    @Test
    void aNewDayStartsFromZeroAndYesterdaysQuestCannotBeClaimed() throws Exception {
        completeAllLessons(anna);
        jdbc.update("UPDATE quest_progress SET day = day - 1 WHERE student_id = ?", anna.studentId());
        board(anna, "a").andExpect(jsonPath("$.quests[0].progress").value(0)).andExpect(jsonPath("$.quests[0].claimed").value(false));
        claimQuest(anna, "a", "lessons-2").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUEST_NOT_COMPLETE"));
        assertThat(jdbc.queryForObject("SELECT energy_balance FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isZero();
    }

    @Test
    void changingTheCatalogMidDayDoesNotChangeAQuestAlreadyInProgress() throws Exception {
        submit(anna, activities.get(0), "a");
        submit(anna, activities.get(1), "a");
        jdbc.update("UPDATE daily_quests SET target = 5, reward_energy = 99 WHERE key = 'lessons-2'");
        try {
            board(anna, "a").andExpect(jsonPath("$.quests[0].target").value(2)).andExpect(jsonPath("$.quests[0].rewardEnergy").value(20));
            // Bob chưa có dòng nào hôm nay nên thấy mục tiêu mới.
            board(bob, "a").andExpect(jsonPath("$.quests[0].target").value(5)).andExpect(jsonPath("$.quests[0].rewardEnergy").value(99));
        } finally {
            jdbc.update("UPDATE daily_quests SET target = 2, reward_energy = 20 WHERE key = 'lessons-2'");
        }
    }

    @Test
    void aQuestTurnedOffAfterTheTargetWasReachedIsNoLongerClaimable() throws Exception {
        completeAllLessons(anna);
        jdbc.update("UPDATE daily_quests SET enabled = false WHERE key = 'lessons-2'");
        try {
            board(anna, "a").andExpect(jsonPath("$.quests.length()").value(1));
            claimQuest(anna, "a", "lessons-2").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("QUEST_NOT_FOUND"));
            assertThat(jdbc.queryForObject("SELECT energy_balance FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isZero();
        } finally {
            jdbc.update("UPDATE daily_quests SET enabled = true WHERE key = 'lessons-2'");
        }
    }

    @Test
    void aStudentWithNoCourseAtTheCenterGetsProfileNotFound() throws Exception {
        board(anna, "b").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
    }

    // ── Rương chặng ───────────────────────────────────────────────────────────

    @Test
    void finishingAModuleEarnsOneChestReportedInTheAttemptAndClaimedOnce() throws Exception {
        submit(anna, activities.get(0), "a").andExpect(jsonPath("$.chest").doesNotExist());
        submit(anna, activities.get(1), "b").andExpect(jsonPath("$.chest.moduleId").value(module1.toString())).andExpect(jsonPath("$.chest.energy").value(50));
        // Làm lại hay gửi lại: không có rương thứ hai.
        submit(anna, activities.get(1), "a").andExpect(jsonPath("$.chest").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM module_chests WHERE student_id = ?", Long.class, anna.studentId())).isEqualTo(1);

        board(anna, "a").andExpect(jsonPath("$.moduleChests.length()").value(1)).andExpect(jsonPath("$.moduleChests[0].moduleId").value(module1.toString()))
                .andExpect(jsonPath("$.moduleChests[0].courseId").value(course.toString()));
        claimModuleChest(anna, "a", module1).andExpect(status().isOk()).andExpect(jsonPath("$.energyGained").value(50)).andExpect(jsonPath("$.energyBalance").value(50));
        claimModuleChest(anna, "a", module1).andExpect(status().isOk()).andExpect(jsonPath("$.energyGained").value(0)).andExpect(jsonPath("$.alreadyClaimed").value(true));
        board(anna, "a").andExpect(jsonPath("$.moduleChests.length()").value(0)).andExpect(jsonPath("$.energyBalance").value(50));
        assertLedgerMatches(anna, 50, 1);
        // Chặng chưa làm xong, hoặc chặng không có thật: 404.
        claimModuleChest(anna, "a", module2).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHEST_NOT_FOUND"));
        claimModuleChest(anna, "a", UUID.randomUUID()).andExpect(status().isNotFound());
        // Rương của Anna không nhận được bằng tài khoản Bob.
        claimModuleChest(bob, "a", module1).andExpect(status().isNotFound());
    }

    @Test
    void claimingTheSameModuleChestInParallelAddsTheEnergyExactlyOnce() throws Exception {
        submit(anna, activities.get(2), "a");
        submit(anna, activities.get(3), "a");
        List<JsonNode> results = inParallel(8, () -> body(claimModuleChest(anna, "a", module2).andExpect(status().isOk())));
        assertThat(results).filteredOn(r -> !r.get("alreadyClaimed").asBoolean()).hasSize(1);
        assertLedgerMatches(anna, 50, 1);
    }

    // ── Rương tuần ────────────────────────────────────────────────────────────

    @Test
    void aWeekWithSevenStudyDaysGivesAChestThatIsClaimedOnceAndLastWeeksChestStaysClaimable() throws Exception {
        submit(anna, activities.get(0), "a");
        // Mới học một ngày: chưa có rương.
        board(anna, "a").andExpect(jsonPath("$.weekChest.days").value(1)).andExpect(jsonPath("$.weekChest.claimable").value(false));
        claimWeekChest(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHEST_NOT_READY"));

        // Tuần TRƯỚC học đủ 7 ngày: vẫn nhận được trong tuần này.
        studyDays(anna, "(" + THIS_WEEK + " - 7)", 7);
        board(anna, "a").andExpect(jsonPath("$.weekChest.claimable").value(true)).andExpect(jsonPath("$.weekChest.days").value(7))
                .andExpect(jsonPath("$.weekChest.energy").value(100));
        String lastWeek = "(" + THIS_WEEK + " - 7)";
        claimWeekChest(anna, "a", lastWeek).andExpect(status().isOk()).andExpect(jsonPath("$.energyGained").value(100)).andExpect(jsonPath("$.energyBalance").value(100));
        // Nhận lại đúng tuần đó: 200, không cộng. Hỏi tuần này khi mới học 1 ngày, hoặc một tuần xa: chưa đủ, 409 (không phải "đã nhận").
        claimWeekChest(anna, "a", lastWeek).andExpect(status().isOk()).andExpect(jsonPath("$.alreadyClaimed").value(true)).andExpect(jsonPath("$.energyGained").value(0));
        claimWeekChest(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHEST_NOT_READY"));
        claimWeekChest(anna, "a", THIS_WEEK).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHEST_NOT_READY"));
        claimWeekChest(anna, "a", "(" + THIS_WEEK + " - 14)").andExpect(status().isConflict());
        board(anna, "a").andExpect(jsonPath("$.weekChest.claimable").value(false)).andExpect(jsonPath("$.energyBalance").value(100));
        assertLedgerMatches(anna, 100, 1);

        // Tuần này cũng đủ 7 ngày: nhận thêm một rương nữa (tuần khác, khoá sổ khác).
        studyDays(anna, THIS_WEEK, 7);
        claimWeekChest(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.energyGained").value(100)).andExpect(jsonPath("$.energyBalance").value(200));
        claimWeekChest(anna, "a", THIS_WEEK).andExpect(jsonPath("$.alreadyClaimed").value(true));
        assertLedgerMatches(anna, 200, 2);
    }

    @Test
    void sixStudyDaysAreNotEnoughForTheWeekChest() throws Exception {
        studyDays(anna, THIS_WEEK, 6);
        claimWeekChest(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHEST_NOT_READY"));
        board(anna, "a").andExpect(jsonPath("$.weekChest.days").value(6)).andExpect(jsonPath("$.weekChest.claimable").value(false));
    }

    @Test
    void claimingTheWeekChestInParallelAddsTheEnergyExactlyOnce() throws Exception {
        submit(anna, activities.get(0), "a");
        studyDays(anna, "(" + THIS_WEEK + " - 7)", 7);
        // App luôn gửi tuần cần nhận (weekChest.weekStart): các lần nhận song song đều nhắm đúng một tuần.
        List<JsonNode> results = inParallel(8, () -> body(claimWeekChest(anna, "a", "(" + THIS_WEEK + " - 7)").andExpect(status().isOk())));
        assertThat(results).filteredOn(r -> !r.get("alreadyClaimed").asBoolean()).hasSize(1);
        assertLedgerMatches(anna, 100, 1);
    }

    // ── Tách theo trung tâm, số câu SQL, ví ──────────────────────────────────

    @Test
    void progressAtOneCenterIsInvisibleAndUnclaimableAtAnother() throws Exception {
        completeAllLessons(anna);
        claimQuest(anna, "a", "lessons-2").andExpect(status().isOk());
        // Anna cũng có một khoá ở trung tâm B (chưa học gì ở đó): bảng của B không thấy gì của A.
        UUID courseB = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Khoá B', (SELECT id FROM staff_users LIMIT 1))", courseB, centerB);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerB, courseB);
        board(anna, "b").andExpect(status().isOk()).andExpect(jsonPath("$.energyBalance").value(0))
                .andExpect(jsonPath("$.quests[0].progress").value(0)).andExpect(jsonPath("$.moduleChests.length()").value(0));
        claimQuest(anna, "b", "lessons-2").andExpect(status().isConflict());
        claimModuleChest(anna, "b", module1).andExpect(status().isNotFound());
        claimWeekChest(anna, "b").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE center_id = ?", Long.class, centerB)).isZero();
    }

    @Test
    void theBoardRunsAFixedNumberOfStatementsWhateverTheProgress() throws Exception {
        // Nạp snapshot khoá học vào cache trước khi so số truy vấn ở hai mức tiến độ.
        board(anna, "a").andExpect(status().isOk());
        int few = QueryCounter.count(() -> board(anna, "a").andExpect(status().isOk()));
        completeAllLessons(anna);
        studyDays(anna, THIS_WEEK, 3);
        // Thêm rương chặng chưa nhận ở nhiều chặng.
        for (int i = 0; i < 4; i++) {
            jdbc.update("INSERT INTO module_chests (student_id, center_id, module_id, course_id, energy) VALUES (?, ?, ?, ?, 50)", anna.studentId(), centerA, UUID.randomUUID(), course);
        }
        int many = QueryCounter.count(() -> board(anna, "a").andExpect(status().isOk()));
        assertThat(many).isEqualTo(few);
    }

    @Test
    void theNicknameUpsertKeepsTheEnergyBalance() throws Exception {
        completeAllLessons(anna);
        claimQuest(anna, "a", "lessons-2").andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/student/nickname").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"Anna Bee\"}")).andExpect(status().isNoContent());
        board(anna, "a").andExpect(jsonPath("$.energyBalance").value(20));
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    /** Số dư bằng tổng delta của sổ, mỗi dòng có balance_after đúng, đúng {@code rows} dòng. */
    private void assertLedgerMatches(StudentFixtures.Browser student, int balance, int rows) {
        assertThat(jdbc.queryForObject("SELECT energy_balance FROM student_stats WHERE student_id = ? AND center_id = ?", Integer.class, student.studentId(), centerA)).isEqualTo(balance);
        assertThat(jdbc.queryForObject("SELECT coalesce(sum(delta), 0) FROM energy_ledger WHERE student_id = ? AND center_id = ?", Integer.class, student.studentId(), centerA)).isEqualTo(balance);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE student_id = ? AND center_id = ?", Long.class, student.studentId(), centerA)).isEqualTo(rows);
        List<Integer> running = jdbc.queryForList("SELECT balance_after FROM energy_ledger WHERE student_id = ? AND center_id = ? ORDER BY id", Integer.class, student.studentId(), centerA);
        assertThat(running.get(running.size() - 1)).isEqualTo(balance);
    }

    private void completeAllLessons(StudentFixtures.Browser student) throws Exception {
        for (UUID activity : activities) {
            submit(student, activity, "a");
        }
    }

    /** Thêm {@code count} ngày học liên tiếp bắt đầu từ {@code firstDaySql} (biểu thức SQL kiểu date). */
    private void studyDays(StudentFixtures.Browser student, String firstDaySql, int count) {
        for (int i = 0; i < count; i++) {
            jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id) VALUES (?, ?, " + firstDaySql + " + ?, ?, ?) ON CONFLICT DO NOTHING",
                    student.studentId(), centerA, i, UUID.randomUUID(), course);
        }
    }

    private UUID addModule(String title) throws Exception {
        JsonNode tree = body(staff(post(base() + "/modules"), Map.of("title", title)).andExpect(status().isCreated()));
        JsonNode modules = tree.get("modules");
        return UUID.fromString(modules.get(modules.size() - 1).get("id").asText());
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activityId, String option) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"" + option + "\"]}}")).andExpect(status().isOk());
    }

    private ResultActions board(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(getS("/api/student/quests", by, suffix));
    }

    private ResultActions claimQuest(StudentFixtures.Browser by, String suffix, String key) throws Exception {
        return mvc.perform(postS("/api/student/quests/" + key + "/claim", by, suffix));
    }

    private ResultActions claimWeekChest(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(postS("/api/student/chests/week/claim", by, suffix));
    }

    /** Nhận đúng tuần có thứ Hai là {@code mondaySql} (biểu thức SQL kiểu date). */
    private ResultActions claimWeekChest(StudentFixtures.Browser by, String suffix, String mondaySql) throws Exception {
        String monday = jdbc.queryForObject("SELECT " + mondaySql + "::text", String.class);
        return mvc.perform(postS("/api/student/chests/week/claim?week=" + monday, by, suffix));
    }

    private ResultActions claimModuleChest(StudentFixtures.Browser by, String suffix, UUID moduleId) throws Exception {
        return mvc.perform(postS("/api/student/chests/module/" + moduleId + "/claim", by, suffix));
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private MockHttpServletRequestBuilder postS(String path, StudentFixtures.Browser by, String suffix) {
        return post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies());
    }

    private void enroll(StudentFixtures.Browser student) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), centerA, course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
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
