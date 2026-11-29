package com.moovpark.moovapp.arena.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thách đấu bằng mã (B23) qua HTTP thật và engine thật với đồng hồ giả: tạo, vào bằng mã, sẵn sàng, rời, hết hạn, trung tâm khác, tranh chấp chỗ, hạn mức dò mã, job dọn, và trận
 * giao hữu (không đổi điểm hạng, không thưởng năng lượng, không vào bảng tuần).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ArenaChallengeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final long SECOND = Duration.ofSeconds(1).toNanos();
    private static final String CODE_PATTERN = "[A-Z2-9]{6}";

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
    ArenaChallengePurger purger;
    final ObjectMapper json = new ObjectMapper();

    final AtomicLong now = new AtomicLong(1_000L * SECOND);
    UUID centerA;
    UUID centerB;
    UUID courseA;
    UUID courseB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    StudentFixtures.Browser cara;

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
        for (StudentFixtures.Browser student : List.of(anna, bob, cara)) {
            enroll(student, centerA, courseA);
        }
        nickname(anna, centerA, "Anna");
        nickname(bob, centerA, "Bob");
        nickname(cara, centerA, "Cara");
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
        Map.of("arena.questions_per_match", "10", "arena.countdown_seconds", "3", "arena.reveal_seconds", "2", "arena.challenge_joins_per_minute", "10", "arena.challenge_creates_per_hour",
                "30", "arena.challenge_minutes", "10").forEach((key, value) -> jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key));
        engine.refreshSettings();
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Tạo, vào, sẵn sàng ───────────────────────────────────────────────────

    @Test
    void creatingGivesACodeAndTheFriendJoinsWithItTypedLooselyThenBothReadyStartsTheMatch() throws Exception {
        JsonNode created = body(create(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge.role").value("CREATOR")).andExpect(jsonPath("$.challenge.status").value("WAITING_OPPONENT"))
                .andExpect(jsonPath("$.challenge.topicKey").value("quick-math")).andExpect(jsonPath("$.challenge.other").doesNotExist()));
        String code = created.at("/challenge/code").asText();
        assertThat(code).matches(CODE_PATTERN);
        assertThat(created.at("/challenge/expiresInSeconds").asLong()).isBetween(590L, 600L);

        // Mã gõ thường, thừa khoảng trắng vẫn vào được.
        join(bob, "a", "  " + code.toLowerCase() + " ").andExpect(status().isOk()).andExpect(jsonPath("$.challenge.role").value("OPPONENT")).andExpect(jsonPath("$.challenge.status").value("READY_CHECK"))
                .andExpect(jsonPath("$.challenge.other.nickname").value("Anna")).andExpect(jsonPath("$.challenge.meReady").value(false));
        get("/api/student/arena/challenges/current", anna, "a").andExpect(jsonPath("$.challenge.status").value("READY_CHECK")).andExpect(jsonPath("$.challenge.other.nickname").value("Bob"));

        ready(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge.meReady").value(true)).andExpect(jsonPath("$.challenge.otherReady").value(false))
                .andExpect(jsonPath("$.challenge.status").value("READY_CHECK"));
        get("/api/student/arena/challenges/current", bob, "a").andExpect(jsonPath("$.challenge.otherReady").value(true)).andExpect(jsonPath("$.challenge.meReady").value(false));
        // Bấm sẵn sàng lần hai không đổi gì.
        ready(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge.status").value("READY_CHECK"));
        ready(bob, "a").andExpect(status().isOk());

        UUID match = awaitMatch(anna);
        assertThat(awaitMatch(bob)).isEqualTo(match);
        assertThat(jdbc.queryForObject("SELECT ranked FROM arena_matches WHERE id = ?", Boolean.class, match)).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM arena_challenges WHERE code = ?", String.class, code)).isEqualTo("STARTED");
        assertThat(jdbc.queryForObject("SELECT match_id FROM arena_challenges WHERE code = ?", UUID.class, code)).isEqualTo(match);
        // Hàng chờ ghép trận cũng báo MATCHED với đúng trận đó, nên máy khách mở trận bằng cùng đường với ghép trận.
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("MATCHED")).andExpect(jsonPath("$.matchId").value(match.toString()));
    }

    @Test
    void aFriendlyMatchIsRecordedButChangesNoRatingEnergyOrWeeklyBoard() throws Exception {
        UUID match = startFriendly();
        List<Integer> correct = correctOptions(match);
        for (int q = 1; q <= 3; q++) {
            answer(anna, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            // Bob trả lời sai mọi câu.
            answer(bob, match, q, (correct.get(q - 1) + 1) % 4).andExpect(status().isNoContent());
            advance(1);
        }
        awaitSaved(match);

        assertThat(jdbc.queryForObject("SELECT status FROM arena_matches WHERE id = ?", String.class, match)).isEqualTo("DONE");
        assertThat(count("arena_ratings")).isZero();
        assertThat(jdbc.queryForObject("SELECT coalesce(sum(energy), 0) FROM arena_match_players WHERE match_id = ?", Integer.class, match)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM arena_match_players WHERE match_id = ? AND rating_before = rating_after", Integer.class, match)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA'", Integer.class)).isZero();
        // Người thắng vẫn được ghi là thắng trận giao hữu.
        assertThat(jdbc.queryForObject("SELECT result FROM arena_match_players WHERE match_id = ? AND student_id = ?", String.class, match, anna.studentId())).isEqualTo("WIN");

        JsonNode snapshot = body(get("/api/student/arena/matches/" + match, anna, "a").andExpect(status().isOk()));
        assertThat(snapshot.at("/result/ranked").asBoolean(true)).isFalse();
        assertThat(snapshot.at("/result/saved").asBoolean()).isTrue();
        get("/api/student/arena", anna, "a").andExpect(jsonPath("$.recent[0].ranked").value(false)).andExpect(jsonPath("$.recent[0].ratingDelta").value(0)).andExpect(jsonPath("$.recent[0].energy").value(0))
                .andExpect(jsonPath("$.me.rating").value(0));
        // Bảng tuần: trận giao hữu không đóng góp điểm hạng, nên không ai có mặt.
        get("/api/student/arena/board", anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.entries.length()").value(0));
        // Cả hai em được nhả ra: tạo thách đấu mới được ngay.
        awaitIdle(anna);
        create(anna, "a").andExpect(status().isOk());
    }

    // ── Cổng vào và lỗi ──────────────────────────────────────────────────────

    @Test
    void aWrongOwnFullOrExpiredCodeIsRejectedAndOtherCentersSeeTheSameNotFound() throws Exception {
        String code = codeOf(create(anna, "a"));
        // Em ở trung tâm khác (có khoá, có biệt danh ở đó) nhập mã của trung tâm A: như mã sai.
        StudentFixtures.Browser outsider = students.login("student7@example.com", null);
        enroll(outsider, centerB, courseB);
        nickname(outsider, centerB, "Zed");
        join(outsider, "b", code).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
        join(bob, "a", "ZZZZZZ").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
        join(bob, "a", "ab").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
        // Mã có ký tự ngoài bảng chữ (0, 1, I, L, O) cũng chỉ là không tìm thấy.
        join(bob, "a", "O0I1L1").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));

        join(anna, "a", code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHALLENGE_OWN"));
        join(bob, "a", code).andExpect(status().isOk());
        join(cara, "a", code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHALLENGE_FULL"));
        // Bob vào lại đúng thách đấu của mình thì không sao.
        join(bob, "a", code).andExpect(status().isOk()).andExpect(jsonPath("$.challenge.status").value("READY_CHECK"));

        // Hết hạn: tính lúc đọc, không cần job.
        jdbc.update("UPDATE arena_challenges SET expires_at = now() - interval '1 second' WHERE code = ?", code);
        join(cara, "a", code).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
        get("/api/student/arena/challenges/current", anna, "a").andExpect(jsonPath("$.challenge").doesNotExist());
        get("/api/student/arena/challenges/current", bob, "a").andExpect(jsonPath("$.challenge").doesNotExist());
        ready(anna, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
        // Mã đã hết hạn nằm lại trong DB (chưa dọn) không cản người khác tạo thách đấu mới.
        create(anna, "a").andExpect(status().isOk());
    }

    @Test
    void readyNeedsAFriendAndAMistypedCodeDoesNotDropTheChallengeIAlreadyOpened() throws Exception {
        String code = codeOf(create(anna, "a"));
        ready(anna, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
        ready(cara, "a").andExpect(status().isNotFound());

        join(anna, "a", "ZZZZZZ").andExpect(status().isNotFound());
        get("/api/student/arena/challenges/current", anna, "a").andExpect(jsonPath("$.challenge.code").value(code)).andExpect(jsonPath("$.challenge.status").value("WAITING_OPPONENT"));
    }

    @Test
    void theChallengeGatesFollowTheQueueGates() throws Exception {
        StudentFixtures.Browser noNick = students.login("student5@example.com", null);
        enroll(noNick, centerA, courseA);
        create(noNick, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NICKNAME_REQUIRED"));

        StudentFixtures.Browser outsider = students.login("student6@example.com", null);
        create(outsider, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        post("/api/student/arena/challenges", anna, "a", "{\"topic\":\"nope\"}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ARENA_TOPIC_NOT_FOUND"));

        String code = codeOf(create(anna, "a"));
        jdbc.update("UPDATE enrollments SET access_start = now() - interval '60 days', access_end = now() - interval '1 hour' WHERE student_id = ?", bob.studentId());
        join(bob, "a", code).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        create(bob, "a").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        // Chưa đăng nhập.
        mvc.perform(MockMvcRequestBuilders.get("/api/student/arena/challenges/current").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void queueingAndChallengingExcludeEachOther() throws Exception {
        queue(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.state").value("WAITING"));
        // Tạo thách đấu thì rời hàng chờ ghép trận.
        String code = codeOf(create(anna, "a"));
        get("/api/student/arena/queue", anna, "a").andExpect(jsonPath("$.state").value("IDLE"));
        // Đang có thách đấu mở thì không xếp hàng được (nếu không em bị ghép vào trận ranked trong lúc bạn bấm sẵn sàng).
        queue(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_IN_CHALLENGE"));
        // Bạn vào thách đấu cũng vậy.
        join(bob, "a", code).andExpect(status().isOk());
        queue(bob, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_IN_CHALLENGE"));
        // Rời thì xếp hàng lại được.
        delete("/api/student/arena/challenges/current", bob, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge").doesNotExist());
        queue(bob, "a").andExpect(status().isOk());
        // Đang xếp hàng mà nhập mã: rời hàng chờ rồi vào.
        join(bob, "a", code).andExpect(status().isOk());
        get("/api/student/arena/queue", bob, "a").andExpect(jsonPath("$.state").value("IDLE"));
    }

    @Test
    void aStudentInsideALiveMatchCannotCreateOrJoin() throws Exception {
        UUID match = startFriendly();
        assertThat(match).isNotNull();
        create(anna, "a").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_IN_MATCH"));
        StudentFixtures.Browser other = cara;
        // Cara tạo thách đấu rồi Anna (đang trong trận) nhập mã: bị từ chối, thách đấu của Cara vẫn mở.
        String code = codeOf(create(other, "a"));
        join(anna, "a", code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARENA_IN_MATCH"));
        get("/api/student/arena/challenges/current", cara, "a").andExpect(jsonPath("$.challenge.status").value("WAITING_OPPONENT"));
    }

    // ── Rời, tranh chấp, hạn mức ─────────────────────────────────────────────

    @Test
    void theCreatorLeavingCancelsAndTheFriendLeavingReopensTheChallenge() throws Exception {
        String second = codeOf(create(anna, "a"));
        join(bob, "a", second).andExpect(status().isOk());
        ready(anna, "a").andExpect(status().isOk());
        // Bạn rời: người tạo thấy thách đấu mở lại và cờ sẵn sàng của họ bị xoá (họ đã bấm khi thấy Bob, không phải bạn sau).
        delete("/api/student/arena/challenges/current", bob, "a").andExpect(status().isOk());
        get("/api/student/arena/challenges/current", anna, "a").andExpect(jsonPath("$.challenge.status").value("WAITING_OPPONENT")).andExpect(jsonPath("$.challenge.other").doesNotExist())
                .andExpect(jsonPath("$.challenge.meReady").value(false));
        join(cara, "a", second).andExpect(status().isOk()).andExpect(jsonPath("$.challenge.status").value("READY_CHECK")).andExpect(jsonPath("$.challenge.otherReady").value(false));
        ready(cara, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge.status").value("READY_CHECK"));

        // Người tạo rời: thách đấu huỷ, mã dùng lại được.
        delete("/api/student/arena/challenges/current", anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge").doesNotExist());
        get("/api/student/arena/challenges/current", cara, "a").andExpect(jsonPath("$.challenge").doesNotExist());
        join(bob, "a", second).andExpect(status().isNotFound());
        // Rời khi không có gì cũng không sao.
        delete("/api/student/arena/challenges/current", anna, "a").andExpect(status().isOk());
    }

    @Test
    void twoFriendsEnteringTheSameCodeAtOnceOnlyOneGetsTheSeat() throws Exception {
        String code = codeOf(create(anna, "a"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (StudentFixtures.Browser friend : List.of(bob, cara)) {
                results.add(pool.submit(() -> {
                    go.await();
                    return join(friend, "a", code).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM arena_challenges WHERE code = ? AND opponent_id IS NOT NULL", Integer.class, code)).isEqualTo(1);
    }

    @Test
    void aDoubleTappedCreateGivesOneChallengeAndNoServerError() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return create(anna, "a").andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM arena_challenges WHERE creator_id = ? AND status = 'OPEN'", Integer.class, anna.studentId())).isEqualTo(1);
    }

    @Test
    void afterAFriendlyMatchTheOldChallengeNeverComesBackNotEvenWhenTheStudentQueuesForARankedMatch() throws Exception {
        UUID match = startFriendly();
        List<Integer> correct = correctOptions(match);
        for (int q = 1; q <= 3; q++) {
            answer(anna, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            answer(bob, match, q, correct.get(q - 1)).andExpect(status().isNoContent());
            advance(1);
        }
        awaitSaved(match);
        awaitIdle(anna);
        get("/api/student/arena/challenges/current", anna, "a").andExpect(jsonPath("$.challenge").doesNotExist());
        // Xếp hàng ghép trận tính điểm: thách đấu cũ không được hiện lại với `matchId` null hay trận khác.
        queue(anna, "a").andExpect(status().isOk());
        get("/api/student/arena/challenges/current", anna, "a").andExpect(jsonPath("$.challenge").doesNotExist());
    }

    @Test
    void pressingReadyAgainAfterTheMatchStartedIsNotAnError() throws Exception {
        UUID match = startFriendly();
        // Bấm đúp, hoặc bấm sau khi bạn đã bấm và trận đã bắt đầu: trả thách đấu hiện tại (trận đã dựng), không phải 404.
        ready(bob, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge.status").value("STARTED")).andExpect(jsonPath("$.challenge.matchId").value(match.toString()));
        ready(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.challenge.status").value("STARTED"));
        assertThat(count("arena_matches")).isEqualTo(1);
        // Em không có thách đấu nào thì vẫn là 404.
        ready(cara, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHALLENGE_NOT_FOUND"));
    }

    @Test
    void bothReadyAtTheSameInstantStartExactlyOneMatch() throws Exception {
        String code = codeOf(create(anna, "a"));
        join(bob, "a", code).andExpect(status().isOk());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (StudentFixtures.Browser player : List.of(anna, bob)) {
                results.add(pool.submit(() -> {
                    go.await();
                    return ready(player, "a").andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        UUID match = awaitMatch(anna);
        assertThat(awaitMatch(bob)).isEqualTo(match);
        assertThat(count("arena_matches")).isEqualTo(1);
    }

    @Test
    void guessingCodesIsRateLimitedPerStudentAndCountsWrongCodes() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = CAST('3' AS jsonb) WHERE key = 'arena.challenge_joins_per_minute'");
        for (int i = 0; i < 3; i++) {
            join(bob, "a", "ZZZZZ" + (2 + i)).andExpect(status().isNotFound());
        }
        join(bob, "a", "ZZZZZ9").andExpect(status().isTooManyRequests());
        // Hạn mức theo từng em: bạn khác không bị vạ lây.
        join(cara, "a", "ZZZZZZ").andExpect(status().isNotFound());
    }

    @Test
    void creatingIsRateLimitedPerStudentAndPerHour() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = CAST('2' AS jsonb) WHERE key = 'arena.challenge_creates_per_hour'");
        create(anna, "a").andExpect(status().isOk());
        create(anna, "a").andExpect(status().isOk());
        create(anna, "a").andExpect(status().isTooManyRequests());
        create(bob, "a").andExpect(status().isOk());
    }

    @Test
    void anotherCenterOnlyEverSeesItsOwnChallengeEvenWithTheSameCode() throws Exception {
        // Hai trung tâm có thể trùng mã (mã chỉ duy nhất trong trung tâm). Ghi thẳng một thách đấu của B mang đúng mã của A.
        String code = codeOf(create(anna, "a"));
        StudentFixtures.Browser outsider = students.login("student7@example.com", null);
        enroll(outsider, centerB, courseB);
        nickname(outsider, centerB, "Zed");
        UUID topic = jdbc.queryForObject("SELECT id FROM arena_topics WHERE key = 'quick-math'", UUID.class);
        jdbc.update("INSERT INTO arena_challenges (center_id, code, creator_id, topic_id, expires_at) VALUES (?, ?, ?, ?, now() + interval '5 minutes')", centerB, code, outsider.studentId(), topic);
        join(bob, "a", code).andExpect(status().isOk()).andExpect(jsonPath("$.challenge.other.nickname").value("Anna"));
        get("/api/student/arena/challenges/current", outsider, "b").andExpect(jsonPath("$.challenge.status").value("WAITING_OPPONENT"));
    }

    // ── Job dọn ──────────────────────────────────────────────────────────────

    @Test
    void thePurgerCancelsExpiredOpenChallengesAndDeletesOldFinishedOnes() throws Exception {
        String open = codeOf(create(anna, "a"));
        String expired = codeOf(create(bob, "a"));
        String old = codeOf(create(cara, "a"));
        jdbc.update("UPDATE arena_challenges SET expires_at = now() - interval '1 minute' WHERE code = ?", expired);
        jdbc.update("UPDATE arena_challenges SET status = 'CANCELLED', created_at = now() - interval '30 days' WHERE code = ?", old);

        assertThat(purger.runOnce()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM arena_challenges WHERE code = ?", String.class, open)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT status FROM arena_challenges WHERE code = ?", String.class, expired)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM arena_challenges WHERE code = ?", Integer.class, old)).isZero();
        // Chạy lại không còn gì để dọn; thách đấu còn hạn không bị đụng.
        assertThat(purger.runOnce()).isZero();
        get("/api/student/arena/challenges/current", anna, "a").andExpect(jsonPath("$.challenge.code").value(open));
        // Mã đã huỷ dùng lại được cho thách đấu mới của trung tâm.
        create(bob, "a").andExpect(status().isOk());
    }

    @Test
    void aSecondInstanceHoldingTheAdvisoryLockMakesThePurgerSkip() throws Exception {
        String expired = codeOf(create(anna, "a"));
        jdbc.update("UPDATE arena_challenges SET expires_at = now() - interval '1 minute' WHERE code = ?", expired);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<?> holder = pool.submit(() -> jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Object>) connection -> {
                connection.setAutoCommit(false);
                try (var statement = connection.createStatement()) {
                    statement.execute("SELECT pg_advisory_xact_lock(" + ArenaChallengePurger.LOCK_KEY + ")");
                    locked.countDown();
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    connection.rollback();
                    connection.setAutoCommit(true);
                }
                return null;
            }));
            assertThat(locked.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(purger.runOnce()).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM arena_challenges WHERE code = ?", String.class, expired)).isEqualTo("OPEN");
            release.countDown();
            holder.get();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(purger.runOnce()).isEqualTo(1);
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    /** Anna tạo, Bob vào, cả hai sẵn sàng; trả id trận khi trận đã dựng xong. */
    private UUID startFriendly() throws Exception {
        String code = codeOf(create(anna, "a"));
        join(bob, "a", code).andExpect(status().isOk());
        ready(anna, "a").andExpect(status().isOk());
        ready(bob, "a").andExpect(status().isOk());
        UUID match = awaitMatch(anna);
        assertThat(awaitMatch(bob)).isEqualTo(match);
        return match;
    }

    /** Việc dựng trận (ghi DB) chạy trên luồng riêng: chờ tới khi thách đấu hiện STARTED kèm id trận. */
    private UUID awaitMatch(StudentFixtures.Browser by) throws Exception {
        for (int i = 0; i < 100; i++) {
            JsonNode state = body(get("/api/student/arena/challenges/current", by, "a"));
            JsonNode matchId = state.at("/challenge/matchId");
            if (!matchId.isMissingNode() && !matchId.isNull()) {
                return UUID.fromString(matchId.asText());
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Trận giao hữu không được dựng trong 5 giây");
    }

    private void awaitSaved(UUID match) throws Exception {
        for (int i = 0; i < 100; i++) {
            engine.tick();
            JsonNode snapshot = body(get("/api/student/arena/matches/" + match, anna, "a").andExpect(status().isOk()));
            if (snapshot.has("result") && !snapshot.get("result").isNull() && snapshot.at("/result/saved").asBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Kết quả trận không được lưu trong 5 giây");
    }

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

    private String codeOf(ResultActions created) throws Exception {
        return body(created.andExpect(status().isOk())).at("/challenge/code").asText();
    }

    private ResultActions create(StudentFixtures.Browser by, String suffix) throws Exception {
        return post("/api/student/arena/challenges", by, suffix, "{\"topic\":\"quick-math\"}");
    }

    private ResultActions join(StudentFixtures.Browser by, String suffix, String code) throws Exception {
        return post("/api/student/arena/challenges/join", by, suffix, "{\"code\":\"" + code + "\"}");
    }

    private ResultActions ready(StudentFixtures.Browser by, String suffix) throws Exception {
        return post("/api/student/arena/challenges/current/ready", by, suffix, "{}");
    }

    private ResultActions queue(StudentFixtures.Browser by, String suffix) throws Exception {
        return post("/api/student/arena/queue", by, suffix, "{\"topic\":\"quick-math\",\"mode\":\"DUEL\"}");
    }

    private ResultActions answer(StudentFixtures.Browser by, UUID match, int questionNo, int option) throws Exception {
        return post("/api/student/arena/matches/" + match + "/answers", by, "a", "{\"questionNo\":" + questionNo + ",\"optionId\":" + option + "}");
    }

    private ResultActions get(String path, StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions delete(String path, StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.delete(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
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

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
