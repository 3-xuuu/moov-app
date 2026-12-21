package com.moovpark.moovapp.arena.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.learning.EnergyGrants;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Lõi Đấu trường (B22) qua HTTP thật và engine thật, với đồng hồ giả (ticker tắt, test gọi {@code engine.tick()}): ghép trận cùng trung tâm và dải hạng, trận 1v1 và nhóm,
 * trả lời trễ và trả lời hai lần, đáp án không lộ trước khi câu đóng, nhiều luồng cùng trả lời, kết quả lưu đúng MỘT lần, thưởng năng lượng có trần, bảng tuần, luồng SSE.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ArenaIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final long SECOND = Duration.ofSeconds(1).toNanos();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    ArenaEngine engine;
    @Autowired
    ArenaStore store;
    @Autowired
    TransactionTemplate tx;
    final ObjectMapper json = new ObjectMapper();

    final AtomicLong now = new AtomicLong(1_000L * SECOND);
    UUID centerA;
    UUID centerB;
    UUID courseA;
    UUID courseB;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    StudentFixtures.Browser cara;
    StudentFixtures.Browser dan;
    StudentFixtures students;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner@example.com", "NONE");
        courseA = course(centerA, owner);
        courseB = course(centerB, owner);
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
        cara = students.login("student3@example.com", null);
        dan = students.login("student4@example.com", null);
        for (StudentFixtures.Browser student : List.of(anna, bob, cara, dan)) {
            enroll(student, centerA, courseA);
        }
        nickname(anna, centerA, "Anna");
        nickname(bob, centerA, "Bob");
        nickname(cara, centerA, "Cara");
        nickname(dan, centerA, "Dan");
        // Luật nhanh cho test: 3 câu, không đếm ngược, xem đáp án 1 giây.
        setting("arena.questions_per_match", "3");
        setting("arena.countdown_seconds", "0");
        setting("arena.reveal_seconds", "1");
        engine.reset();
        engine.useClock(now::get);
    }

    @AfterEach
    void cleanUp() {
        engine.reset();
        engine.useClock(System::nanoTime);
        resetSettings();
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Cổng vào ─────────────────────────────────────────────────────────────

    @Test
    void theLobbyShowsTheSeasonAndTopicsAndQueueingNeedsANicknameAnEnrollmentAndAValidRequest() throws Exception {
        StudentFixtures.Browser noNick = students.login("student5@example.com", null);
        enroll(noNick, centerA, courseA);
        get("/api/student/arena", noNick, "a").andExpect(status().isOk()).andExpect(jsonPath("$.season.name").value("Mùa 1")).andExpect(jsonPath("$.me").doesNotExist())
                .andExpect(jsonPath("$.topics[0].key").value("quick-math")).andExpect(jsonPath("$.queue.state").value("IDLE")).andExpect(jsonPath("$.questionsPerMatch").value(3));
        queue(noNick, "a", "DUEL").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NICKNAME_REQUIRED"));

        // Chưa có khoá ở trung tâm B: như chưa vào trung tâm.
        StudentFixtures.Browser outsider = students.login("student6@example.com", null);
        get("/api/student/arena", outsider, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        queue(outsider, "a", "DUEL").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));

        queue(anna, "a", "SOLO").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ARENA_MODE_INVALID"));
        post("/api/student/arena/queue", anna, "a", "{\"topic\":\"nope\",\"mode\":\"DUEL\"}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ARENA_TOPIC_NOT_FOUND"));
        // Chưa đăng nhập.
        mvc.perform(MockMvcRequestBuilders.get("/api/student/arena").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());

        get("/api/student/arena", anna, "a").andExpect(jsonPath("$.me.nickname").value("Anna")).andExpect(jsonPath("$.me.rating").value(0)).andExpect(jsonPath("$.me.tier.key").value("BRONZE"))
                .andExpect(jsonPath("$.me.tier.division").value(1));
    }

    @Test
    void thereIsNoQueueingBetweenSeasonsAndATopicWithTooFewQuestionsIsNotPlayable() throws Exception {
        jdbc.update("UPDATE arena_seasons SET starts_at = now() - interval '10 days', ends_at = now() - interval '1 day'");
        queue(anna, "a", "DUEL").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_NO_SEASON"));
        get("/api/student/arena", anna, "a").andExpect(jsonPath("$.season").doesNotExist());
        jdbc.update("UPDATE arena_seasons SET starts_at = date_trunc('month', now()), ends_at = date_trunc('month', now()) + interval '3 months'");

        UUID topic = jdbc.queryForObject("INSERT INTO arena_topics (key, name, kind) VALUES ('vocab', 'Từ vựng', 'BANK') RETURNING id", UUID.class);
        jdbc.update("INSERT INTO arena_questions (topic_id, prompt, options, correct_index) VALUES (?, 'Q', CAST('[\"a\",\"b\",\"c\",\"d\"]' AS jsonb), 0)", topic);
        post("/api/student/arena/queue", anna, "a", "{\"topic\":\"vocab\",\"mode\":\"DUEL\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_TOPIC_EMPTY"));
        get("/api/student/arena", anna, "a").andExpect(jsonPath("$.topics.length()").value(1));
    }

    @Test
    void queueingTwiceIsHarmlessAndLeavingTheQueueWorks() throws Exception {
        queue(anna, "a", "DUEL").andExpect(status().isOk()).andExpect(jsonPath("$.state").value("WAITING"));
        queue(anna, "a", "DUEL").andExpect(status().isOk()).andExpect(jsonPath("$.state").value("WAITING"));
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("WAITING"));
        advance(7);
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.waitedSeconds").value(7));
        mvc.perform(MockMvcRequestBuilders.delete("/api/student/arena/queue").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("IDLE"));
        engine.tick();
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("IDLE"));
    }

    @Test
    void aQueuedStudentWhoStopsAskingForTheQueueIsDroppedSoNobodyIsMatchedWithAnAbsentPlayer() throws Exception {
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        // Anna còn hỏi trạng thái mỗi 20 giây: vẫn ở trong hàng (im lặng tối đa 30 giây theo `arena.queue_idle_seconds`).
        for (int i = 0; i < 3; i++) {
            advance(20);
            get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("WAITING"));
        }
        // Anna đóng tab: 31 giây không hỏi nữa thì bị loại, và Bob vào sau không bị ghép với một người vắng mặt.
        advance(31);
        queue(bob, "a", "DUEL").andExpect(status().isOk());
        advance(1);
        Thread.sleep(200);
        assertThat(count("arena_matches")).isZero();
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("IDLE"));
        get("/api/student/arena/queue", bob, "a").andExpect(jsonPath("$.state").value("WAITING"));
    }

    @Test
    void changingTheQueueRequestSendsTheStudentToTheBackOfTheLine() throws Exception {
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        queue(bob, "a", "DUEL").andExpect(status().isOk());
        queue(cara, "a", "DUEL").andExpect(status().isOk());
        // Anna đổi kiểu rồi đổi lại: mốc chờ tính lại, nên em phải đứng SAU Bob và Cara (không giữ chỗ đầu hàng của yêu cầu cũ).
        queue(anna, "a", "GROUP").andExpect(status().isOk());
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        engine.tick();
        UUID match = awaitMatched(bob, "a");
        assertThat(awaitMatched(cara, "a")).isEqualTo(match);
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("WAITING"));
    }

    // ── Ghép trận ────────────────────────────────────────────────────────────

    @Test
    void studentsOfDifferentCentersAreMatchedTogetherAndEachKeepsTheirOwnCenter() throws Exception {
        // Đấu trường mở cho mọi trung tâm: hai em ở hai trung tâm ghép được với nhau, mỗi em vẫn thấy trận ở trung tâm của mình.
        StudentFixtures.Browser outsider = students.login("student7@example.com", null);
        enroll(outsider, centerB, courseB);
        nickname(outsider, centerB, "Zed");
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        queue(outsider, "b", "DUEL").andExpect(status().isOk());
        engine.tick();
        Thread.sleep(200);
        UUID match = awaitMatched(anna, "a");
        assertThat(awaitMatched(outsider, "b")).isEqualTo(match);
        assertThat(count("arena_matches")).isEqualTo(1);
    }

    @Test
    void theRatingBandKeepsUnevenPlayersApartUntilTheWaitWidensIt() throws Exception {
        UUID season = jdbc.queryForObject("SELECT id FROM arena_seasons WHERE name = 'Mùa 1'", UUID.class);
        jdbc.update("INSERT INTO arena_ratings (student_id, center_id, season_id, rating) VALUES (?, ?, ?, 1000)", bob.studentId(), centerA, season);
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        queue(bob, "a", "DUEL").andExpect(status().isOk());
        advance(19);
        Thread.sleep(200);
        assertThat(count("arena_matches")).isZero();
        advance(2);
        UUID match = awaitMatched(anna, "a");
        assertThat(awaitMatched(bob, "a")).isEqualTo(match);
    }

    @Test
    void aGroupMatchStartsWithFourPlayersOrAfterTheWaitWithAtLeastTwo() throws Exception {
        queue(anna, "a", "GROUP").andExpect(status().isOk());
        queue(bob, "a", "GROUP").andExpect(status().isOk());
        advance(1);
        Thread.sleep(200);
        assertThat(count("arena_matches")).isZero();
        advance(20);
        UUID match = awaitMatched(anna, "a");
        assertThat(jdbc.queryForObject("SELECT mode FROM arena_matches WHERE id = ?", String.class, match)).isEqualTo("GROUP");
        get("/api/student/arena/matches/" + match, anna, "a").andExpect(jsonPath("$.players.length()").value(2));

        // Đủ 4 em thì bắt đầu ngay, không chờ.
        for (StudentFixtures.Browser student : List.of(cara, dan)) {
            queue(student, "a", "GROUP").andExpect(status().isOk());
        }
        StudentFixtures.Browser eve = students.login("student8@example.com", null);
        StudentFixtures.Browser fay = students.login("student9@example.com", null);
        for (StudentFixtures.Browser student : List.of(eve, fay)) {
            enroll(student, centerA, courseA);
        }
        nickname(eve, centerA, "Eve");
        nickname(fay, centerA, "Fay");
        queue(eve, "a", "GROUP").andExpect(status().isOk());
        queue(fay, "a", "GROUP").andExpect(status().isOk());
        engine.tick();
        UUID full = awaitMatched(cara, "a");
        assertThat(full).isNotEqualTo(match);
        get("/api/student/arena/matches/" + full, cara, "a").andExpect(jsonPath("$.players.length()").value(4));
    }

    @Test
    void theInstanceStopsAcceptingPlayersAtTheConfiguredCap() throws Exception {
        setting("arena.max_live_players", "2");
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        queue(bob, "a", "DUEL").andExpect(status().isOk());
        queue(cara, "a", "DUEL").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("ARENA_BUSY"));
        // Người đã xếp hàng gọi lại không bị tính thêm.
        queue(anna, "a", "DUEL").andExpect(status().isOk());
    }

    @Test
    void aStudentWhoseEnrollmentExpiredCanLookAtTheLobbyButCannotQueue() throws Exception {
        jdbc.update("UPDATE enrollments SET access_start = now() - interval '60 days', access_end = now() - interval '1 hour' WHERE student_id = ?", anna.studentId());
        get("/api/student/arena", anna, "a").andExpect(status().isOk());
        queue(anna, "a", "DUEL").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("IDLE"));
    }

    @Test
    void aNewQueueRequestReplacesTheOldOneAndTheQueueStateOnlyShowsTheCurrentCenter() throws Exception {
        enroll(anna, centerB, courseB);
        nickname(anna, centerB, "Anna B");
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        advance(5);
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.waitedSeconds").value(5));
        // Cùng yêu cầu: giữ nguyên mốc chờ. Yêu cầu khác (đổi kiểu): thay, tính lại thời gian chờ.
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.waitedSeconds").value(5));
        queue(anna, "a", "GROUP").andExpect(status().isOk());
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("WAITING")).andExpect(jsonPath("$.waitedSeconds").value(0));
        // Sang trung tâm khác: thay hàng chờ ở A, và A không còn thấy em xếp hàng.
        queue(anna, "b", "DUEL").andExpect(status().isOk());
        get("/api/student/arena/queue", anna, "b").andExpect(jsonPath("$.state").value("WAITING"));
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("IDLE"));
        get("/api/student/arena", anna, "a").andExpect(jsonPath("$.queue.state").value("IDLE"));
    }

    @Test
    void aStudentInAMatchAtOneCenterCannotQueueAtAnotherAndDoesNotSeeTheMatchThere() throws Exception {
        enroll(anna, centerB, courseB);
        nickname(anna, centerB, "Anna B");
        UUID match = startDuel();
        queue(anna, "b", "DUEL").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_IN_MATCH"));
        get("/api/student/arena/queue", anna, "b").andExpect(jsonPath("$.state").value("IDLE"));
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("MATCHED")).andExpect(jsonPath("$.matchId").value(match.toString()));
    }

    // ── Một trận 1v1 ─────────────────────────────────────────────────────────

    @Test
    void aFullDuelIsPlayedScoredAndSavedExactlyOnceWithRatingAndEnergy() throws Exception {
        UUID match = startDuel();
        List<Integer> correct = correctOptions(match);
        for (int q = 1; q <= 3; q++) {
            answer(anna, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            answer(bob, match, q, (correct.get(q - 1) + 1) % 4).andExpect(status().isNoContent());
            JsonNode reveal = snapshot(anna, match);
            assertThat(reveal.get("phase").asText()).isEqualTo("REVEAL");
            assertThat(reveal.at("/reveal/correctOptionId").asInt()).isEqualTo(correct.get(q - 1));
            assertThat(reveal.at("/reveal/answers/0/fired").asBoolean()).isTrue();
            assertThat(reveal.at("/reveal/answers/1/correct").asBoolean()).isFalse();
            advance(1);
        }
        awaitSaved(match);

        JsonNode done = snapshot(bob, match);
        assertThat(done.get("phase").asText()).isEqualTo("DONE");
        assertThat(done.at("/result/saved").asBoolean()).isTrue();
        // Anna đúng cả 3 câu trả lời ngay lúc mở (mỗi câu 150) và combo ở câu 3 (+50): 500 điểm; Bob 0.
        assertThat(done.at("/result/rows/0/nickname").asText()).isEqualTo("Anna");
        assertThat(done.at("/result/rows/0/score").asInt()).isEqualTo(500);
        assertThat(done.at("/result/rows/0/result").asText()).isEqualTo("WIN");
        assertThat(done.at("/result/rows/0/ratingDelta").asInt()).isEqualTo(25);
        assertThat(done.at("/result/rows/0/energy").asInt()).isEqualTo(20);
        assertThat(done.at("/result/rows/1/result").asText()).isEqualTo("LOSS");
        // Bob thua ở hạng 0: sàn 0, không âm.
        assertThat(done.at("/result/rows/1/ratingDelta").asInt()).isZero();
        assertThat(done.at("/result/rows/1/energy").asInt()).isEqualTo(5);
        assertThat(done.at("/result/rows/1/me").asBoolean()).isTrue();

        assertThat(jdbc.queryForObject("SELECT status FROM arena_matches WHERE id = ?", String.class, match)).isEqualTo("DONE");
        assertThat(rating(anna)).isEqualTo(25);
        assertThat(rating(bob)).isZero();
        assertThat(jdbc.queryForMap("SELECT wins, losses, draws FROM arena_ratings WHERE student_id = ?", anna.studentId())).containsEntry("wins", 1).containsEntry("losses", 0);
        assertThat(jdbc.queryForMap("SELECT wins, losses, draws FROM arena_ratings WHERE student_id = ?", bob.studentId())).containsEntry("wins", 0).containsEntry("losses", 1);
        assertThat(energyBalance(anna)).isEqualTo(20);
        assertThat(energyBalance(bob)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA'", Integer.class)).isEqualTo(2);

        // Lưu lặp (lỗi mạng, tick lại) không cộng hai lần: trận đã DONE nên câu chiếm trả rỗng.
        UUID anyCenter = centerA;
        UUID season = jdbc.queryForObject("SELECT season_id FROM arena_matches WHERE id = ?", UUID.class, match);
        List<ArenaStore.Outcome> again = List.of(new ArenaStore.Outcome(new LiveMatch.Standing(anna.studentId(), 0, 500, 3, 3, 1, "WIN"), 0, 25, 20));
        assertThat(store.finish(match, anyCenter, season, again, 100, 1000)).isEmpty();
        assertThat(rating(anna)).isEqualTo(25);
        assertThat(energyBalance(anna)).isEqualTo(20);
        engine.tick();
        assertThat(rating(anna)).isEqualTo(25);

        // Hai em được nhả sau khi lưu: vào hàng lại được.
        awaitIdle(anna);
        get("/api/student/arena", anna, "a").andExpect(jsonPath("$.me.rating").value(25)).andExpect(jsonPath("$.me.wins").value(1)).andExpect(jsonPath("$.recent[0].result").value("WIN"))
                .andExpect(jsonPath("$.recent[0].ratingDelta").value(25)).andExpect(jsonPath("$.recent[0].energy").value(20));
        // Bảng tuần: chỉ điểm hạng kiếm được; Anna đứng đầu.
        get("/api/student/arena/board", bob, "a").andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.entries[0].nickname").value("Anna"))
                .andExpect(jsonPath("$.entries[0].points").value(25)).andExpect(jsonPath("$.entries[0].wins").value(1)).andExpect(jsonPath("$.entries[1].me").value(true));
        // Bạn chơi chỉ thấy biệt danh, cấp, bậc: không id học sinh trong ảnh chụp.
        assertThat(json.writeValueAsString(done)).doesNotContain(anna.studentId().toString()).doesNotContain(bob.studentId().toString());
    }

    @Test
    void aMatchWhereNobodyAnswersIsNoContestSoTwoIdleAccountsCannotFarmRatingOrEnergy() throws Exception {
        UUID match = startDuel();
        // Cả ba câu hết giờ mà không ai trả lời: 3 x (10 giây câu + 1 giây xem đáp án).
        for (int second = 0; second < 33; second++) {
            advance(1);
        }
        awaitIdle(anna);
        awaitIdle(bob);
        assertThat(jdbc.queryForObject("SELECT status FROM arena_matches WHERE id = ?", String.class, match)).isEqualTo("ABANDONED");
        assertThat(count("arena_match_players")).isZero();
        assertThat(count("arena_ratings")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA'", Integer.class)).isZero();
        JsonNode done = snapshot(anna, match);
        assertThat(done.get("phase").asText()).isEqualTo("DONE");
        assertThat(done.at("/result/noContest").asBoolean()).isTrue();
        assertThat(done.at("/result/saved").asBoolean()).isFalse();
        get("/api/student/arena", anna, "a").andExpect(jsonPath("$.recent.length()").value(0)).andExpect(jsonPath("$.me.rating").value(0));
    }

    @Test
    void aPlayerWhoNeverAnsweredLosesAndGetsNoEnergyWhileTheActivePlayerIsRewarded() throws Exception {
        UUID match = startDuel();
        List<Integer> correct = correctOptions(match);
        for (int q = 1; q <= 3; q++) {
            answer(anna, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            // Bob không trả lời: câu đóng ở hạn (10 giây), rồi 1 giây xem đáp án.
            advance(10);
            advance(1);
        }
        awaitSaved(match);
        JsonNode done = snapshot(bob, match);
        assertThat(done.at("/result/noContest").asBoolean()).isFalse();
        assertThat(done.at("/result/rows/0/nickname").asText()).isEqualTo("Anna");
        assertThat(done.at("/result/rows/0/energy").asInt()).isEqualTo(20);
        assertThat(done.at("/result/rows/1/result").asText()).isEqualTo("LOSS");
        assertThat(done.at("/result/rows/1/energy").asInt()).isZero();
        assertThat(energyBalance(bob)).isZero();
        assertThat(energyBalance(anna)).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA' AND student_id = ?", Integer.class, bob.studentId())).isZero();
    }

    @Test
    void anAnswerAfterTheDeadlineAnAnswerTwiceAndAStrangersAnswerAreAllRefused() throws Exception {
        UUID match = startDuel();
        int correct = correctOptions(match).get(0);
        answer(anna, match, 1, correct).andExpect(status().isNoContent());
        answer(anna, match, 1, correct).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_ALREADY_ANSWERED"));
        answer(bob, match, 2, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_QUESTION_NOT_OPEN"));
        answer(bob, match, 1, 9).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ARENA_OPTION_INVALID"));
        // Em khác không chơi trận này: 404 (không lộ id trận có hay không).
        answer(cara, match, 1, 0).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ARENA_MATCH_NOT_FOUND"));
        mvc.perform(MockMvcRequestBuilders.get("/api/student/arena/matches/" + match + "/events").header("X-Forwarded-Host", host("a")).cookie(cara.cookies())).andExpect(status().isNotFound());
        get("/api/student/arena/matches/" + match, cara, "a").andExpect(status().isNotFound());
        answer(bob, UUID.randomUUID(), 1, 0).andExpect(status().isNotFound());

        // Quá hạn 10 giây: ticker đóng câu; Bob trả lời trễ.
        advance(10);
        answer(bob, match, 1, correct).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_ANSWER_LATE"));
        // Quá hạn mà ticker CHƯA chạy: vẫn trễ (hạn tính theo đồng hồ của server, không theo trạng thái đã đóng hay chưa).
        advance(1);
        now.addAndGet(20 * SECOND);
        answer(bob, match, 2, correct).andExpect(status().isConflict());
        assertThat(snapshot(anna, match).at("/players/0/score").asInt()).isEqualTo(150);
    }

    @Test
    void theSnapshotNeverCarriesTheAnswerOrWhoWasRightBeforeTheQuestionCloses() throws Exception {
        UUID match = startDuel();
        int correct = correctOptions(match).get(0);
        answer(anna, match, 1, correct).andExpect(status().isNoContent());
        for (StudentFixtures.Browser viewer : List.of(anna, bob)) {
            String raw = get("/api/student/arena/matches/" + match, viewer, "a").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(raw).contains("\"phase\":\"QUESTION\"").doesNotContain("\"correct\"").doesNotContain("\"correctOptionId\"").doesNotContain("\"fired\"").doesNotContain("\"points\"")
                    .doesNotContain("\"reveal\":{");
        }
        // Bob thấy "Anna đã trả lời" nhưng điểm Anna chưa đổi và không thấy Anna chọn gì.
        JsonNode forBob = snapshot(bob, match);
        assertThat(forBob.at("/players/0/answered").asBoolean()).isTrue();
        assertThat(forBob.at("/players/0/score").asInt()).isZero();
        assertThat(forBob.path("question").path("myChoice").isIntegralNumber()).isFalse();
        assertThat(snapshot(anna, match).at("/question/myChoice").asInt()).isEqualTo(correct);
        // Bộ câu có đáp án chỉ nằm ở DB, không có API nào trả nó.
        assertThat(jdbc.queryForObject("SELECT questions::text FROM arena_matches WHERE id = ?", String.class, match)).contains("\"correct\"");
    }

    @Test
    void manyThreadsAnsweringTheSameQuestionRecordEachPlayerExactlyOnce() throws Exception {
        List<StudentFixtures.Browser> four = List.of(anna, bob, cara, dan);
        for (StudentFixtures.Browser student : four) {
            queue(student, "a", "GROUP").andExpect(status().isOk());
        }
        engine.tick();
        UUID match = awaitMatched(anna, "a");
        int correct = correctOptions(match).get(0);

        int threadsPerStudent = 6;
        ExecutorService pool = Executors.newFixedThreadPool(four.size() * threadsPerStudent);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        Map<Future<Integer>, StudentFixtures.Browser> owner = new java.util.HashMap<>();
        try {
            for (StudentFixtures.Browser student : four) {
                for (int i = 0; i < threadsPerStudent; i++) {
                    Future<Integer> future = pool.submit(() -> {
                        start.await();
                        return answer(student, match, 1, correct).andReturn().getResponse().getStatus();
                    });
                    futures.add(future);
                    owner.put(future, student);
                }
            }
            start.countDown();
            int accepted = 0;
            Map<UUID, Integer> acceptedBy = new java.util.HashMap<>();
            for (Future<Integer> future : futures) {
                int statusCode = future.get();
                assertThat(statusCode).isIn(204, 409);
                if (statusCode == 204) {
                    accepted++;
                    acceptedBy.merge(owner.get(future).studentId(), 1, Integer::sum);
                }
            }
            assertThat(accepted).isEqualTo(4);
            assertThat(acceptedBy.values()).containsOnly(1);
        } finally {
            pool.shutdownNow();
        }
        // Bốn em đã trả lời: câu đóng ngay, mỗi em đúng một lần: 150 điểm (đúng + tối đa tốc độ), người nhanh nhất "bắn".
        JsonNode reveal = snapshot(anna, match);
        assertThat(reveal.get("phase").asText()).isEqualTo("REVEAL");
        assertThat(reveal.at("/players").findValuesAsText("score")).containsOnly("150");
        assertThat(reveal.at("/reveal/answers").findValues("fired").stream().filter(JsonNode::asBoolean).count()).isEqualTo(1);
    }

    @Test
    void aMatchLeftOverFromBeforeARestartIsAbandonedWithoutTouchingRatings() throws Exception {
        UUID season = jdbc.queryForObject("SELECT id FROM arena_seasons WHERE name = 'Mùa 1'", UUID.class);
        UUID topic = jdbc.queryForObject("SELECT id FROM arena_topics WHERE key = 'quick-math'", UUID.class);
        UUID live = jdbc.queryForObject("INSERT INTO arena_matches (center_id, season_id, topic_id, mode, question_count, questions) VALUES (?, ?, ?, 'DUEL', 3, '[]') RETURNING id",
                UUID.class, centerA, season, topic);
        engine.start();
        assertThat(jdbc.queryForMap("SELECT status, finished_at IS NOT NULL AS finished FROM arena_matches WHERE id = ?", live)).containsEntry("status", "ABANDONED").containsEntry("finished", true);
        assertThat(count("arena_ratings")).isZero();
        assertThat(count("arena_match_players")).isZero();
    }

    // ── Thưởng năng lượng và bảng tuần ───────────────────────────────────────

    @Test
    void energyIsCappedPerDayAndNeverGrantedTwiceForTheSameMatch() {
        setting("arena.energy_daily_cap", "8");
        UUID first = liveMatchRow();
        UUID second = liveMatchRow();
        UUID season = jdbc.queryForObject("SELECT season_id FROM arena_matches WHERE id = ?", UUID.class, first);
        ArenaStore.Outcome win = outcome(anna, 20);
        Map<UUID, LiveMatch.Saved> saved = store.finish(first, centerA, season, List.of(win), 8, 1000);
        assertThat(saved.get(anna.studentId()).energy()).isEqualTo(8);
        // Trận thứ hai trong ngày: đã chạm trần.
        assertThat(store.finish(second, centerA, season, List.of(outcome(anna, 20)), 8, 1000).get(anna.studentId()).energy()).isZero();
        assertThat(energyBalance(anna)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA' AND student_id = ?", Integer.class, anna.studentId())).isEqualTo(1);

        // Cùng khoá sổ (arena:<trận>:<em>) gọi lại thì không cộng nữa, kể cả khi còn chỗ dưới trần.
        UUID third = liveMatchRow();
        tx.executeWithoutResult(status -> assertThat(grantsBean.grantCapped(bob.studentId(), centerA, EnergyGrants.Source.ARENA, "arena:" + third + ":" + bob.studentId(), 5, 100)).isEqualTo(5));
        tx.executeWithoutResult(status -> assertThat(grantsBean.grantCapped(bob.studentId(), centerA, EnergyGrants.Source.ARENA, "arena:" + third + ":" + bob.studentId(), 5, 100)).isZero());
        assertThat(energyBalance(bob)).isEqualTo(5);
    }

    @Test
    void theWeekBoardHidesStudentsWhoHidThemselvesExceptFromThemselvesAndFollowsTheCenterSwitch() throws Exception {
        UUID match = startDuel();
        List<Integer> correct = correctOptions(match);
        for (int q = 1; q <= 3; q++) {
            answer(anna, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            answer(bob, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            advance(1);
        }
        awaitSaved(match);
        // Hoà: mỗi em +5.
        get("/api/student/arena/board", cara, "a").andExpect(jsonPath("$.entries.length()").value(2)).andExpect(jsonPath("$.entries[0].points").value(5));
        // Bảng tháng cùng luật với bảng tuần (kỳ dài hơn); bảng mùa xếp theo điểm hạng HIỆN CÓ của mùa.
        get("/api/student/arena/board?scope=month", cara, "a").andExpect(jsonPath("$.scope").value("month")).andExpect(jsonPath("$.entries.length()").value(2)).andExpect(jsonPath("$.entries[0].points").value(5));
        int top = jdbc.queryForObject("SELECT max(rating) FROM arena_ratings WHERE center_id = ?", Integer.class, centerA);
        get("/api/student/arena/board?scope=season", cara, "a").andExpect(jsonPath("$.scope").value("season")).andExpect(jsonPath("$.entries.length()").value(2)).andExpect(jsonPath("$.entries[0].points").value(top));
        get("/api/student/arena/board?scope=year", cara, "a").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BOARD_SCOPE_INVALID"));

        jdbc.update("UPDATE student_stats SET leaderboard_hidden = true WHERE student_id = ?", bob.studentId());
        get("/api/student/arena/board", cara, "a").andExpect(jsonPath("$.entries.length()").value(1)).andExpect(jsonPath("$.entries[0].nickname").value("Anna"));
        // Em ẩn vẫn thấy chính mình.
        get("/api/student/arena/board", bob, "a").andExpect(jsonPath("$.entries.length()").value(2));
        jdbc.update("UPDATE student_stats SET nickname = NULL WHERE student_id = ?", anna.studentId());
        get("/api/student/arena/board", cara, "a").andExpect(jsonPath("$.entries.length()").value(0));

        jdbc.update("UPDATE centers SET leaderboard_enabled = false WHERE id = ?", centerA);
        get("/api/student/arena/board", cara, "a").andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.entries.length()").value(0));
        // Trung tâm khác không thấy gì của trung tâm này.
        StudentFixtures.Browser outsider = students.login("student7@example.com", null);
        enroll(outsider, centerB, courseB);
        get("/api/student/arena/board", outsider, "b").andExpect(jsonPath("$.entries.length()").value(0));
    }

    @Test
    void theLobbyAndBoardQueryCountDoesNotGrowWithTheNumberOfRecentMatches() throws Exception {
        UUID season = jdbc.queryForObject("SELECT id FROM arena_seasons WHERE name = 'Mùa 1'", UUID.class);
        addFinishedMatches(season, 2);
        get("/api/student/arena", anna, "a").andExpect(status().isOk());
        int few = QueryCounter.count(() -> get("/api/student/arena", anna, "a").andExpect(status().isOk()));
        int fewBoard = QueryCounter.count(() -> get("/api/student/arena/board", anna, "a").andExpect(status().isOk()));
        addFinishedMatches(season, 6);
        int many = QueryCounter.count(() -> get("/api/student/arena", anna, "a").andExpect(status().isOk()));
        int manyBoard = QueryCounter.count(() -> get("/api/student/arena/board", anna, "a").andExpect(status().isOk()));
        assertThat(many).isEqualTo(few);
        assertThat(manyBoard).isEqualTo(fewBoard);
    }

    @Test
    void theArenaChampionBadgeGoesToAWinnerOfARankedMatchOnlyOnceTheSeasonWinsReachTheSetting() throws Exception {
        setting("arena.badge_wins", "2");
        UUID season = jdbc.queryForObject("SELECT id FROM arena_seasons WHERE name = 'Mùa 1'", UUID.class);
        for (int round = 1; round <= 2; round++) {
            UUID match = startDuel();
            List<Integer> correct = correctOptions(match);
            for (int q = 1; q <= 3; q++) {
                // Anna đúng hết, Bob sai hết: Anna thắng.
                answer(anna, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
                answer(bob, match, q, (correct.get(q - 1) + 1) % 4).andExpect(status().isNoContent());
                advance(1);
            }
            awaitSaved(match);
            // Thắng lần đầu (1 < 2): chưa có huy hiệu. Thắng lần hai: có, scope là id mùa; người thua không có.
            assertThat(badges("ARENA_CHAMPION")).isEqualTo(round == 1 ? 0 : 1);
        }
        assertThat(jdbc.queryForObject("SELECT scope FROM student_badges WHERE badge = 'ARENA_CHAMPION'", String.class)).isEqualTo(season.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE badge = 'ARENA_CHAMPION' AND student_id = ?", Long.class, bob.studentId())).isZero();
    }

    private long badges(String badge) {
        return jdbc.queryForObject("SELECT count(*) FROM student_badges WHERE badge = ?", Long.class, badge);
    }

    // ── SSE ──────────────────────────────────────────────────────────────────

    @Test
    void theEventStreamSendsTheCurrentStateOnConnectThenEveryChangeThenClosesWhenTheMatchIsSaved() throws Exception {
        UUID match = startDuel();
        MvcResult stream = mvc.perform(MockMvcRequestBuilders.get("/api/student/arena/matches/" + match + "/events").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(stream.getResponse().getHeader("Cache-Control")).isEqualTo("no-store, no-transform");
        assertThat(stream.getResponse().getHeader("X-Accel-Buffering")).isEqualTo("no");

        // Kết nối lại hay mở lần đầu đều nhận ngay ảnh chụp mới nhất, không đợi lần đổi kế tiếp.
        String first = awaitContent(stream, "\"phase\":\"QUESTION\"");
        assertThat(first).contains("event:state").doesNotContain("\"correct\"");

        List<Integer> correct = correctOptions(match);
        for (int q = 1; q <= 3; q++) {
            answer(anna, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            answer(bob, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            advance(1);
        }
        awaitSaved(match);
        String all = awaitContent(stream, "\"saved\":true");
        assertThat(all).contains("\"phase\":\"REVEAL\"").contains("\"phase\":\"DONE\"").contains("\"correctOptionId\"");
        // Sự kiện cuối `end` báo máy khách đóng EventSource (đóng từ server không kèm `end` bị trình duyệt coi là đứt mạng và nối lại mãi).
        assertThat(awaitContent(stream, "event:end")).contains("data:done");
        // Mỗi ảnh có số thứ tự tăng dần (máy khách bỏ ảnh cũ đến muộn).
        List<Long> seqs = new ArrayList<>();
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\"seq\":(\\d+)").matcher(all);
        while (matcher.find()) {
            seqs.add(Long.parseLong(matcher.group(1)));
        }
        assertThat(seqs).isSorted().hasSizeGreaterThan(3);
        // Trận đã xong và lưu: kết nối lại nhận ảnh cuối rồi luồng đóng.
        MvcResult late = mvc.perform(MockMvcRequestBuilders.get("/api/student/arena/matches/" + match + "/events").header("X-Forwarded-Host", host("a")).cookie(bob.cookies()).accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(awaitContent(late, "\"phase\":\"DONE\"")).contains("\"saved\":true");
    }

    @Test
    void openingTheStreamInASecondTabTellsTheFirstOneItWasReplacedSoTheTwoDoNotFightByReconnecting() throws Exception {
        UUID match = startDuel();
        MvcResult first = mvc.perform(MockMvcRequestBuilders.get("/api/student/arena/matches/" + match + "/events").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())
                .accept(MediaType.TEXT_EVENT_STREAM)).andExpect(request().asyncStarted()).andReturn();
        awaitContent(first, "event:state");
        MvcResult second = mvc.perform(MockMvcRequestBuilders.get("/api/student/arena/matches/" + match + "/events").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())
                .accept(MediaType.TEXT_EVENT_STREAM)).andExpect(request().asyncStarted()).andReturn();
        assertThat(awaitContent(first, "event:end")).contains("data:replaced");
        // Kết nối mới nhận ảnh chụp và không bị báo thay thế.
        assertThat(awaitContent(second, "event:state")).doesNotContain("event:end");
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    /** Hai em cùng trung tâm vào hàng, ticker ghép; trả id trận khi cả hai thấy MATCHED. */
    private UUID startDuel() throws Exception {
        queue(anna, "a", "DUEL").andExpect(status().isOk());
        queue(bob, "a", "DUEL").andExpect(status().isOk());
        engine.tick();
        UUID match = awaitMatched(anna, "a");
        assertThat(awaitMatched(bob, "a")).isEqualTo(match);
        return match;
    }

    /** Việc dựng trận (ghi DB) chạy trên luồng riêng: chờ tới khi trạng thái hàng chờ báo MATCHED. */
    private UUID awaitMatched(StudentFixtures.Browser by, String suffix) throws Exception {
        for (int i = 0; i < 100; i++) {
            JsonNode state = body(get("/api/student/arena/queue", by, suffix));
            if ("MATCHED".equals(state.get("state").asText())) {
                return UUID.fromString(state.get("matchId").asText());
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Không ghép được trận trong 5 giây");
    }

    /** Lưu kết quả chạy trên luồng riêng: chờ tới khi ảnh chụp cuối có số thật. */
    private void awaitSaved(UUID match) throws Exception {
        for (int i = 0; i < 100; i++) {
            engine.tick();
            JsonNode snapshot = snapshot(anna, match);
            if (snapshot.has("result") && !snapshot.get("result").isNull() && snapshot.at("/result/saved").asBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Kết quả trận không được lưu trong 5 giây");
    }

    private String awaitContent(MvcResult stream, String needle) throws Exception {
        for (int i = 0; i < 100; i++) {
            String content = stream.getResponse().getContentAsString();
            if (content.contains(needle)) {
                return content;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Luồng SSE không có " + needle + ": " + stream.getResponse().getContentAsString());
    }

    /** Các em được nhả ngay sau khi kết quả lưu xong (cùng luồng với việc lưu): chờ tới khi hàng chờ báo IDLE. */
    private void awaitIdle(StudentFixtures.Browser by) throws Exception {
        for (int i = 0; i < 100; i++) {
            if ("IDLE".equals(body(get("/api/student/arena/queue", by, "a")).get("state").asText())) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Em vẫn bị giữ trong trận đã xong");
    }

    private void advance(long seconds) {
        now.addAndGet(seconds * SECOND);
        engine.tick();
    }

    private List<Integer> correctOptions(UUID match) throws Exception {
        JsonNode questions = json.readTree(jdbc.queryForObject("SELECT questions::text FROM arena_matches WHERE id = ?", String.class, match));
        List<Integer> correct = new ArrayList<>();
        questions.forEach(question -> correct.add(question.get("correct").asInt()));
        return correct;
    }

    private JsonNode snapshot(StudentFixtures.Browser by, UUID match) throws Exception {
        return body(get("/api/student/arena/matches/" + match, by, "a").andExpect(status().isOk()));
    }

    private ResultActions queue(StudentFixtures.Browser by, String suffix, String mode) throws Exception {
        return post("/api/student/arena/queue", by, suffix, "{\"topic\":\"quick-math\",\"mode\":\"" + mode + "\"}");
    }

    private ResultActions answer(StudentFixtures.Browser by, UUID match, int questionNo, int option) throws Exception {
        return post("/api/student/arena/matches/" + match + "/answers", by, "a", "{\"questionNo\":" + questionNo + ",\"optionId\":" + option + "}");
    }

    private ResultActions get(String path, StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions post(String path, StudentFixtures.Browser by, String suffix, String body) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private UUID course(UUID center, UUID owner) {
        return jdbc.queryForObject("INSERT INTO courses (center_id, title, created_by) VALUES (?, 'Khoá thử', ?) RETURNING id", UUID.class, center, owner);
    }

    private void enroll(StudentFixtures.Browser student, UUID center, UUID course) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, course);
    }

    private void nickname(StudentFixtures.Browser student, UUID center, String nickname) {
        jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname) VALUES (?, ?, ?) ON CONFLICT (student_id, center_id) DO UPDATE SET nickname = EXCLUDED.nickname",
                student.studentId(), center, nickname);
    }

    private void setting(String key, String value) {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key);
        engine.refreshSettings();
    }

    private void resetSettings() {
        Map<String, String> defaults = Map.of("arena.questions_per_match", "10", "arena.countdown_seconds", "3", "arena.reveal_seconds", "2", "arena.max_live_players", "200",
                "arena.energy_daily_cap", "100", "arena.badge_wins", "10");
        defaults.forEach((key, value) -> jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key));
        engine.refreshSettings();
    }

    private int rating(StudentFixtures.Browser student) {
        return jdbc.queryForObject("SELECT rating FROM arena_ratings WHERE student_id = ?", Integer.class, student.studentId());
    }

    private int energyBalance(StudentFixtures.Browser student) {
        return jdbc.queryForObject("SELECT energy_balance FROM student_stats WHERE student_id = ? AND center_id = ?", Integer.class, student.studentId(), centerA);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private UUID liveMatchRow() {
        UUID season = jdbc.queryForObject("SELECT id FROM arena_seasons WHERE name = 'Mùa 1'", UUID.class);
        UUID topic = jdbc.queryForObject("SELECT id FROM arena_topics WHERE key = 'quick-math'", UUID.class);
        return jdbc.queryForObject("INSERT INTO arena_matches (center_id, season_id, topic_id, mode, question_count, questions) VALUES (?, ?, ?, 'DUEL', 3, '[]') RETURNING id", UUID.class, centerA,
                season, topic);
    }

    private ArenaStore.Outcome outcome(StudentFixtures.Browser student, int energy) {
        return new ArenaStore.Outcome(new LiveMatch.Standing(student.studentId(), 0, 300, 3, 3, 1, "WIN"), 0, 25, energy);
    }

    @Autowired
    EnergyGrants grantsBean;

    private void addFinishedMatches(UUID season, int matches) {
        UUID topic = jdbc.queryForObject("SELECT id FROM arena_topics WHERE key = 'quick-math'", UUID.class);
        for (int i = 0; i < matches; i++) {
            UUID id = jdbc.queryForObject("INSERT INTO arena_matches (center_id, season_id, topic_id, mode, question_count, questions, status, finished_at) VALUES (?, ?, ?, 'DUEL', 3, '[]', 'DONE', now()) RETURNING id",
                    UUID.class, centerA, season, topic);
            jdbc.update("INSERT INTO arena_match_players (match_id, student_id, center_id, seat, score, correct_count, placement, result, rating_before, rating_after, energy) VALUES (?, ?, ?, 0, 100, 1, 1, 'WIN', 0, 25, 5)",
                    id, anna.studentId(), centerA);
            jdbc.update("INSERT INTO arena_match_players (match_id, student_id, center_id, seat, score, correct_count, placement, result, rating_before, rating_after, energy) VALUES (?, ?, ?, 1, 0, 0, 2, 'LOSS', 0, 0, 5)",
                    id, bob.studentId(), centerA);
        }
    }
}
