package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * XP, streak, huy hiệu, bảng xếp hạng tuần và biệt danh (plan mục 4.9, tuần 6, lát B5): XP chỉ ở lần làm đầu và không bao giờ cộng
 * hai lần, streak theo ngày của múi giờ trung tâm, huy hiệu mở đúng lúc và một lần, bảng xếp hạng chỉ biệt danh và tách theo trung tâm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GamificationIT {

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
    Cookie teacherA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    final List<UUID> activities = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com", "OWNER");
        teacherA = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(fixtures, centerB, "owner-b@example.com", "OWNER");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);

        // Một khoá, một bài học, bốn bài trắc nghiệm (đáp án đúng "a", 10 điểm mỗi bài): đủ để thấy các mốc 25%, 50%, 100%.
        course = UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", "Starters")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base() + "/modules"), ownerA, "a", Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID lesson = UUID.fromString(body(staff(post(base() + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Bài 1", "kind", "STANDARD"))
                .andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        for (int i = 0; i < 4; i++) {
            staff(post(base() + "/lessons/" + lesson + "/activities"), ownerA, "a", Map.of("type", "MCQ", "title", "Câu " + (i + 1), "content", json.readTree(MCQ))).andExpect(status().isCreated());
        }
        activities.addAll(jdbc.queryForList("SELECT id FROM activities WHERE course_id = ? ORDER BY position", UUID.class, course));
        staff(post(base() + "/publish"), ownerA, "a", Map.of()).andExpect(status().isOk());
        enroll(anna);
        enroll(bob);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── XP ────────────────────────────────────────────────────────────────────

    @Test
    void xpComesFromTheFirstAttemptAndOnlyAnImprovementOnARetakeAndReplaysAddNothing() throws Exception {
        UUID attempt = UUID.randomUUID();
        submit(anna, activities.get(0), attempt, "a").andExpect(status().isOk())
                .andExpect(jsonPath("$.xpGained").value(10)).andExpect(jsonPath("$.streak").value(1))
                .andExpect(jsonPath("$.newBadges[0]").value("FIRST_ACTIVITY")).andExpect(jsonPath("$.newBadges[1]").value("COURSE_25"));
        // Làm lại (đúng lần hai) và gửi lại cùng id: không cộng thêm.
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(jsonPath("$.xpGained").value(0)).andExpect(jsonPath("$.newBadges.length()").value(0));
        submit(anna, activities.get(0), attempt, "a").andExpect(jsonPath("$.replay").value(true)).andExpect(jsonPath("$.xpGained").value(0)).andExpect(jsonPath("$.streak").doesNotExist());
        // Làm sai ở lần đầu: không XP, nhưng vẫn là một ngày học; làm đúng sau đó được điểm cao hơn nên cộng XP phần chênh (10), không phải làm lần đầu nên không tính vào số bài đã làm.
        submit(anna, activities.get(1), UUID.randomUUID(), "b").andExpect(jsonPath("$.xpGained").value(0));
        submit(anna, activities.get(1), UUID.randomUUID(), "a").andExpect(jsonPath("$.xpGained").value(10));
        // Lần nữa cùng điểm: không thêm.
        submit(anna, activities.get(1), UUID.randomUUID(), "a").andExpect(jsonPath("$.xpGained").value(0));

        progress(anna).andExpect(status().isOk())
                .andExpect(jsonPath("$.xp").value(20)).andExpect(jsonPath("$.activitiesCompleted").value(2))
                .andExpect(jsonPath("$.weekXp").value(20)).andExpect(jsonPath("$.streak").value(1)).andExpect(jsonPath("$.activeToday").value(true));
        assertThat(jdbc.queryForObject("SELECT xp_total FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(20);
        // Bob không bị ảnh hưởng.
        progress(bob).andExpect(jsonPath("$.xp").value(0)).andExpect(jsonPath("$.streak").value(0)).andExpect(jsonPath("$.badges.length()").value(0));
    }

    @Test
    void parallelFirstAttemptsOfOneActivityAddTheXpExactlyOnce() throws Exception {
        List<Integer> statuses = inParallel(8, () -> submit(anna, activities.get(0), UUID.randomUUID(), "a").andReturn().getResponse().getStatus());
        assertThat(statuses).containsOnly(200);
        assertThat(jdbc.queryForObject("SELECT xp_total FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT sum(xp) FROM weekly_xp WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE student_id = ? AND badge = 'FIRST_ACTIVITY'", Long.class, anna.studentId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT streak_current FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(1);
    }

    // ── Streak ────────────────────────────────────────────────────────────────

    @Test
    void theStreakGrowsDayByDayBreaksOnAGapAndSameDayDoesNotAddUp() throws Exception {
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(1));
        submit(anna, activities.get(1), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(1));

        // Hôm qua có học với chuỗi 2: hôm nay là 3 và mở huy hiệu chuỗi 3 ngày.
        setStreak(anna, 2, 2, 1);
        submit(anna, activities.get(2), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(3)).andExpect(jsonPath("$.newBadges[?(@=='STREAK_3')]").exists());
        // Cùng ngày nộp thêm: không tăng, không mở lại huy hiệu.
        submit(anna, activities.get(3), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(3)).andExpect(jsonPath("$.newBadges[?(@=='STREAK_3')]").doesNotExist());

        // Nghỉ 3 ngày: chuỗi vẫn giữ (chịu được nghỉ tới `gamification.streak_grace_days` = 7 ngày), học lại là +1.
        setStreak(anna, 4, 4, 4);
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(5));
        // Cách 8 ngày (đã nghỉ trọn 7 ngày): chuỗi về 1, kỷ lục giữ nguyên.
        setStreak(anna, 6, 6, 8);
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(1));
        assertThat(jdbc.queryForObject("SELECT streak_best FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(6);

        // Mốc 7 và 30 ngày.
        setStreak(anna, 6, 6, 1);
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(jsonPath("$.newBadges[?(@=='STREAK_7')]").exists());
        setStreak(anna, 29, 29, 1);
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(30)).andExpect(jsonPath("$.newBadges[?(@=='STREAK_30')]").exists());
        progress(anna).andExpect(jsonPath("$.badges[?(@.badge=='STREAK_3')]").exists()).andExpect(jsonPath("$.streakBest").value(30));
    }

    @Test
    void aLastActiveDateInTheFutureKeepsTheStreakInsteadOfResettingIt() throws Exception {
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(status().isOk());
        // Múi giờ của trung tâm đổi lùi: "hôm nay" mới còn nhỏ hơn ngày học gần nhất đã ghi.
        jdbc.update("UPDATE student_stats SET streak_current = 5, streak_best = 5, last_active_date = " + TODAY + " + 1 WHERE student_id = ?", anna.studentId());
        submit(anna, activities.get(1), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(5));
        progress(anna).andExpect(jsonPath("$.streak").value(5)).andExpect(jsonPath("$.activeToday").value(true));
        assertThat(jdbc.queryForObject("SELECT last_active_date = " + TODAY + " + 1 FROM student_stats WHERE student_id = ?", Boolean.class, anna.studentId())).isTrue();
    }

    @Test
    void aBrokenStreakReadsZeroUntilTheNextActivityDay() throws Exception {
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(status().isOk());
        setStreak(anna, 5, 5, 1);
        progress(anna).andExpect(jsonPath("$.streak").value(5)).andExpect(jsonPath("$.activeToday").value(false));
        // Nghỉ tới 7 ngày vẫn còn chuỗi (ngày học gần nhất cách hôm nay 7 ngày: hôm nay là ngày cuối để giữ); sang ngày thứ 8 mới đứt.
        setStreak(anna, 5, 5, 7);
        progress(anna).andExpect(jsonPath("$.streak").value(5));
        setStreak(anna, 5, 5, 8);
        progress(anna).andExpect(jsonPath("$.streak").value(0)).andExpect(jsonPath("$.streakBest").value(5));
    }

    @Test
    void theGraceDaysAreASettingAndOneIsTheOldRuleOfLosingTheStreakAfterOneMissedDay() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'gamification.streak_grace_days'");
        try {
            submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(status().isOk());
            setStreak(anna, 5, 5, 1);
            progress(anna).andExpect(jsonPath("$.streak").value(5));
            setStreak(anna, 5, 5, 2);
            progress(anna).andExpect(jsonPath("$.streak").value(0));
            submit(anna, activities.get(1), UUID.randomUUID(), "a").andExpect(jsonPath("$.streak").value(1));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '7' WHERE key = 'gamification.streak_grace_days'");
        }
    }

    // ── Huy hiệu theo khoá ────────────────────────────────────────────────────

    @Test
    void courseBadgesOpenOnCrossingTheStepAndOnlyOnce() throws Exception {
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(jsonPath("$.newBadges[?(@=='COURSE_25')]").exists()).andExpect(jsonPath("$.newBadges[?(@=='COURSE_50')]").doesNotExist());
        submit(anna, activities.get(1), UUID.randomUUID(), "a").andExpect(jsonPath("$.newBadges.length()").value(1)).andExpect(jsonPath("$.newBadges[0]").value("COURSE_50"));
        submit(anna, activities.get(2), UUID.randomUUID(), "a").andExpect(jsonPath("$.newBadges.length()").value(0));
        submit(anna, activities.get(3), UUID.randomUUID(), "a").andExpect(jsonPath("$.newBadges[0]").value("COURSE_100"));
        // Làm lại không mở lại; huy hiệu theo khoá nên scope là id khoá.
        submit(anna, activities.get(3), UUID.randomUUID(), "a").andExpect(jsonPath("$.newBadges.length()").value(0));
        progress(anna).andExpect(jsonPath("$.badges.length()").value(4))
                .andExpect(jsonPath("$.badges[?(@.badge=='COURSE_100')].scope").value(course.toString()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE student_id = ?", Long.class, anna.studentId())).isEqualTo(4);
    }

    // ── Biệt danh ─────────────────────────────────────────────────────────────

    @Test
    void anAvatarIsFreeToPickAtLevelOneAndOnlyFromTheList() throws Exception {
        progress(anna).andExpect(jsonPath("$.avatar").doesNotExist()).andExpect(jsonPath("$.level").value(1));
        avatar(anna, "kid-girl-hijab").andExpect(status().isNoContent());
        progress(anna).andExpect(jsonPath("$.avatar").value("kid-girl-hijab"));
        avatar(anna, "kid-boy-cap").andExpect(status().isNoContent());
        progress(anna).andExpect(jsonPath("$.avatar").value("kid-boy-cap"));
        avatar(anna, "not-an-avatar").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AVATAR_INVALID"));
        progress(bob).andExpect(jsonPath("$.avatar").doesNotExist());
    }

    @Test
    void nicknamesAreSafeUniquePerCenterAndNeedAnEnrollment() throws Exception {
        // Số điện thoại viết bằng chữ số rộng, số tròn ①, chữ số mũ ² cũng là số (Character.isDigit chỉ biết loại Nd).
        for (String bad : List.of("a", "x".repeat(21), "an@example.com", "Gọi 0912345678", "a<b>", "   ", "123", "Tên!", "Em/Anh",
                "An ０９１２３４５６", "An ①②③④⑤⑥", "An ⁰¹²³⁴⁵")) {
            nickname(anna, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NICKNAME_INVALID"));
        }
        nickname(anna, "  Sóc   Nhanh ").andExpect(status().isNoContent());
        progress(anna).andExpect(jsonPath("$.nickname").value("Sóc Nhanh"));
        // Trùng (không phân biệt hoa thường) trong cùng trung tâm: 409. Đổi tên chính mình thì được.
        nickname(bob, "sóc nhanh").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NICKNAME_TAKEN"));
        nickname(anna, "SÓC NHANH").andExpect(status().isNoContent());
        nickname(anna, "Gấu Bông 2").andExpect(status().isNoContent());
        nickname(bob, "Sóc Nhanh").andExpect(status().isNoContent());
        // Trung tâm khác dùng lại tên được; học sinh chưa có khoá ở đó thì chưa đặt được.
        enrollIn(bob, centerB);
        nicknameAt(bob, "b", "Gấu Bông 2").andExpect(status().isNoContent());
        StudentFixtures.Browser carol = students.login("student3@example.com", null);
        nickname(carol, "Cá Heo").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        // Xoá biệt danh: rút khỏi bảng xếp hạng.
        mvc.perform(delete("/api/student/nickname").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isNoContent());
        progress(anna).andExpect(jsonPath("$.nickname").doesNotExist());
    }

    // ── Bảng xếp hạng ─────────────────────────────────────────────────────────

    @Test
    void theLeaderboardShowsNicknamesOnlyRanksByXpAndStaysInsideTheCenterAndTheWeek() throws Exception {
        nickname(anna, "Anna Xanh").andExpect(status().isNoContent());
        nickname(bob, "Bob Đỏ").andExpect(status().isNoContent());
        // Anna 30 XP, Bob 10 XP. Carol có XP nhưng chưa đặt biệt danh: không hiện.
        for (int i = 0; i < 3; i++) {
            submit(anna, activities.get(i), UUID.randomUUID(), "a").andExpect(status().isOk());
        }
        submit(bob, activities.get(0), UUID.randomUUID(), "a").andExpect(status().isOk());
        UUID carol = fakeStudent("c0");
        jdbc.update("INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (?, " + THIS_WEEK + ", ?, ?, 999)", centerA, carol, course);
        // XP của tuần trước không tính; XP ở trung tâm khác không lẫn vào.
        jdbc.update("UPDATE weekly_xp SET week_start = " + THIS_WEEK + " - 7 WHERE student_id = ?", carol);
        UUID dave = fakeStudent("d0");
        jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname) VALUES (?, ?, 'Dave B')", dave, centerB);
        jdbc.update("INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (?, " + THIS_WEEK + ", ?, ?, 500)", centerB, dave, UUID.randomUUID());

        String body = leaderboard(anna, "a", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].rank").value(1)).andExpect(jsonPath("$.entries[0].nickname").value("Anna Xanh")).andExpect(jsonPath("$.entries[0].xp").value(30))
                .andExpect(jsonPath("$.entries[0].me").value(true))
                .andExpect(jsonPath("$.entries[1].nickname").value("Bob Đỏ")).andExpect(jsonPath("$.entries[1].me").value(false))
                .andExpect(jsonPath("$.me.rank").value(1))
                .andReturn().getResponse().getContentAsString();
        // Không lộ gì ngoài biệt danh, hạng và XP.
        assertThat(body).doesNotContain(anna.studentId().toString()).doesNotContain("example.com").doesNotContain("Dave");
        // Bob thấy mình hạng 2; học sinh chưa có biệt danh không có dòng của mình.
        leaderboard(bob, "a", null).andExpect(jsonPath("$.me.rank").value(2)).andExpect(jsonPath("$.me.xp").value(10));
        nickname(anna, "Anna Xanh").andExpect(status().isNoContent());
        mvc.perform(delete("/api/student/nickname").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bob.cookies())).andExpect(status().isNoContent());
        leaderboard(bob, "a", null).andExpect(jsonPath("$.me").doesNotExist()).andExpect(jsonPath("$.entries.length()").value(1));
    }

    @Test
    void theLeaderboardOfACourseNeedsThatCourseAndTopTwentyKeepsTheOwnRow() throws Exception {
        nickname(anna, "Anna Xanh").andExpect(status().isNoContent());
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(status().isOk());
        // 22 học sinh khác có XP cao hơn: Anna (10 XP) ra ngoài top 20 nhưng vẫn thấy hạng của mình.
        for (int i = 0; i < 22; i++) {
            UUID fake = fakeStudent("f" + i);
            jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname) VALUES (?, ?, ?)", fake, centerA, "Bạn số " + (char) ('a' + i));
            jdbc.update("INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (?, " + THIS_WEEK + ", ?, ?, ?)", centerA, fake, course, 20 + i);
        }
        JsonNode board = body(leaderboard(anna, "a", null).andExpect(status().isOk()));
        assertThat(board.get("entries")).hasSize(20);
        assertThat(board.at("/entries/0/xp").asInt()).isEqualTo(41);
        assertThat(board.at("/entries/19/rank").asInt()).isEqualTo(20);
        assertThat(board.at("/me/rank").asInt()).isEqualTo(23);
        assertThat(board.at("/me/xp").asInt()).isEqualTo(10);
        assertThat(board.at("/me/me").asBoolean()).isTrue();

        // Bảng của khoá: học sinh phải có khoá đó. Carol không có khoá nên 404; khoá lạ cũng 404.
        leaderboard(anna, "a", course).andExpect(status().isOk()).andExpect(jsonPath("$.entries.length()").value(20));
        leaderboard(anna, "a", UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        StudentFixtures.Browser carol = students.login("student3@example.com", null);
        leaderboard(carol, "a", course).andExpect(status().isNotFound());
        // Không có khoá nào ở trung tâm này thì cũng không xem được bảng của cả trung tâm (biệt danh của trẻ em), kể cả có khoá ở nơi khác.
        leaderboard(carol, "a", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        enrollIn(carol, centerB);
        leaderboard(carol, "a", null).andExpect(status().isNotFound());
        leaderboard(carol, "b", null).andExpect(status().isOk());
        // XP của khoá khác không vào bảng của khoá này.
        jdbc.update("UPDATE weekly_xp SET course_id = ? WHERE student_id = ?", UUID.randomUUID(), anna.studentId());
        leaderboard(anna, "a", course).andExpect(jsonPath("$.me").doesNotExist());
        leaderboard(anna, "a", null).andExpect(jsonPath("$.me.rank").value(23));
    }

    @Test
    void theCenterOwnerCanSwitchTheLeaderboardOffAndOnlyForTheOwnCenter() throws Exception {
        nickname(anna, "Anna Xanh").andExpect(status().isNoContent());
        submit(anna, activities.get(0), UUID.randomUUID(), "a").andExpect(status().isOk());
        leaderboard(anna, "a", null).andExpect(jsonPath("$.entries.length()").value(1));
        progress(anna).andExpect(jsonPath("$.leaderboardEnabled").value(true));

        // Giáo viên xem thì không được; trung tâm khác không đụng được; OWNER tắt được.
        staff(get("/api/admin/leaderboard"), teacherA, "a", null).andExpect(status().isForbidden());
        staff(put("/api/admin/leaderboard"), teacherA, "a", Map.of("enabled", false)).andExpect(status().isForbidden());
        staff(put("/api/admin/leaderboard"), ownerB, "b", Map.of("enabled", false)).andExpect(status().isOk());
        leaderboard(anna, "a", null).andExpect(jsonPath("$.enabled").value(true));
        staff(put("/api/admin/leaderboard"), ownerA, "a", Map.of("enabled", false)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        staff(get("/api/admin/leaderboard"), ownerA, "a", null).andExpect(jsonPath("$.enabled").value(false));
        leaderboard(anna, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.entries.length()").value(0));
        progress(anna).andExpect(jsonPath("$.leaderboardEnabled").value(false)).andExpect(jsonPath("$.xp").value(10));
        // Tắt rồi XP vẫn cộng, bật lại thì bảng còn nguyên.
        submit(anna, activities.get(1), UUID.randomUUID(), "a").andExpect(jsonPath("$.xpGained").value(10));
        staff(put("/api/admin/leaderboard"), ownerA, "a", Map.of("enabled", true)).andExpect(status().isOk());
        leaderboard(anna, "a", null).andExpect(jsonPath("$.entries[0].xp").value(20));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'center.leaderboard_update' AND center_id = ?", Long.class, centerA)).isEqualTo(2);
    }

    @Test
    void progressAndLeaderboardNeedALogin() throws Exception {
        mvc.perform(get("/api/student/progress").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/leaderboard").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/student/nickname").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"Abc\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    /** Đặt streak và ngày học gần nhất ({@code daysAgo} ngày trước hôm nay theo giờ trung tâm) của học sinh. */
    private void setStreak(StudentFixtures.Browser student, int current, int best, int daysAgo) {
        jdbc.update("UPDATE student_stats SET streak_current = ?, streak_best = ?, last_active_date = " + TODAY + " - ? WHERE student_id = ?", current, best, daysAgo, student.studentId());
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activityId, UUID attemptId, String option) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + attemptId + "\",\"answer\":{\"optionIds\":[\"" + option + "\"]}}"));
    }

    private ResultActions progress(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(getS("/api/student/progress", by, "a"));
    }

    private ResultActions leaderboard(StudentFixtures.Browser by, String suffix, UUID courseId) throws Exception {
        return mvc.perform(getS("/api/student/leaderboard" + (courseId == null ? "" : "?courseId=" + courseId), by, suffix));
    }

    private ResultActions avatar(StudentFixtures.Browser by, String avatar) throws Exception {
        return mvc.perform(put("/api/student/avatar").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("avatar", avatar))));
    }

    private ResultActions nickname(StudentFixtures.Browser by, String nickname) throws Exception {
        return nicknameAt(by, "a", nickname);
    }

    private ResultActions nicknameAt(StudentFixtures.Browser by, String suffix, String nickname) throws Exception {
        return mvc.perform(put("/api/student/nickname").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("nickname", nickname))));
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private void enroll(StudentFixtures.Browser student) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), centerA, course);
    }

    /** Có một khoá ở trung tâm B (chưa xuất bản, chỉ cần có dòng enrollments): đủ để đặt biệt danh ở đó. */
    private void enrollIn(StudentFixtures.Browser student, UUID center) throws Exception {
        UUID other = UUID.fromString(body(staff(post("/api/admin/courses"), ownerB, "b", Map.of("title", "Khoá B")).andExpect(status().isCreated())).get("id").asText());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, other);
    }

    private UUID fakeStudent(String key) {
        return jdbc.queryForObject("INSERT INTO students (phone_idx, phone_enc) VALUES (?, ?) RETURNING id", UUID.class, "fake-" + key, new byte[]{1});
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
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
