package com.moovpark.moovapp.arena.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Luật một trận (B22) với đồng hồ giả: mọi mốc thời gian do test đưa vào, nên không có ngủ chờ và kết quả luôn như nhau. Mỗi câu là "Câu n" với 4 lựa chọn;
 * đáp án đúng ở chỉ số 1 ("ĐÚNG-BÍ-MẬT").
 */
class LiveMatchTest {

    private static final long SECOND = Duration.ofSeconds(1).toNanos();
    /** Mỗi câu 10 giây, đếm ngược 1 giây, xem đáp án 2 giây; đúng 100 điểm cộng tối đa 50 theo thời gian còn lại; combo từ câu đúng thứ 3, thêm 50. */
    private static final LiveMatch.Rules RULES = new LiveMatch.Rules(10 * SECOND, SECOND, 2 * SECOND, 100, 50, 3, 50, 100);

    private final UUID anna = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final ObjectMapper json = new ObjectMapper();

    private LiveMatch match(int questions) {
        List<LiveMatch.Question> list = new java.util.ArrayList<>();
        for (int i = 1; i <= questions; i++) {
            list.add(new LiveMatch.Question("Câu " + i, List.of("sai-a", "ĐÚNG-BÍ-MẬT", "sai-b", "sai-c"), 1));
        }
        return new LiveMatch(UUID.randomUUID(), LiveMatch.Mode.DUEL, true, list, List.of(new LiveMatch.Seat(anna, "Anna", 3, 0), new LiveMatch.Seat(bob, "Bob", 5, 250)), RULES, 0);
    }

    @Test
    void anOrderQuestionTakesAnyNumberInItsAnswerSpaceAndOnlyTheExactEncodedOrderIsRight() {
        LiveMatch.Question order = new LiveMatch.Question("Xếp", List.of("b", "c", "a"), AnswerCode.encode(new int[]{2, 0, 1}, 3), "ORDER", null, 3);
        LiveMatch match = new LiveMatch(UUID.randomUUID(), LiveMatch.Mode.DUEL, true, List.of(order), List.of(new LiveMatch.Seat(anna, "Anna", 3, 0), new LiveMatch.Seat(bob, "Bob", 5, 250)), RULES, 0);
        match.advance(SECOND);
        LiveMatch.ArenaQuestionView view = match.snapshot(anna, 2 * SECOND).question();
        assertThat(view.kind()).isEqualTo("ORDER");
        assertThat(view.slots()).isEqualTo(3);
        assertThat(view.options()).extracting(LiveMatch.ArenaOptionView::text).containsExactly("b", "c", "a");
        // 27 là ngoài khoảng (3 mũ 3 = 27 giá trị, 0 đến 26): bị từ chối, trả lời đúng khoảng thì nhận.
        assertThatThrownBy(() -> match.answer(anna, 1, 27, 2 * SECOND)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_OPTION_INVALID"));
        match.answer(anna, 1, AnswerCode.encode(new int[]{2, 0, 1}, 3), 2 * SECOND);
        match.answer(bob, 1, AnswerCode.encode(new int[]{0, 1, 2}, 3), 2 * SECOND);
        LiveMatch.ArenaReveal reveal = match.snapshot(anna, 3 * SECOND).reveal();
        assertThat(reveal.correctOptionId()).isEqualTo(AnswerCode.encode(new int[]{2, 0, 1}, 3));
        assertThat(reveal.answers()).extracting(LiveMatch.ArenaAnswerView::correct).containsExactly(true, false);
    }

    @Test
    void aChoiceQuestionStillRefusesAnythingAboveThree() {
        LiveMatch match = match(1);
        match.advance(SECOND);
        assertThatThrownBy(() -> match.answer(anna, 1, 4, 2 * SECOND)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_OPTION_INVALID"));
    }

    @Test
    void countsDownThenOpensTheFirstQuestionWithFourOptions() {
        LiveMatch match = match(3);
        LiveMatch.ArenaSnapshot start = match.snapshot(anna, 0);
        assertThat(start.phase()).isEqualTo("COUNTDOWN");
        assertThat(start.questionNo()).isZero();
        assertThat(start.question()).isNull();
        assertThat(start.phaseEndsInMs()).isEqualTo(1000);
        assertThat(start.totalQuestions()).isEqualTo(3);

        assertThat(match.advance(SECOND - 1)).isFalse();
        assertThat(match.advance(SECOND)).isTrue();
        LiveMatch.ArenaSnapshot open = match.snapshot(anna, SECOND + 2 * SECOND);
        assertThat(open.phase()).isEqualTo("QUESTION");
        assertThat(open.questionNo()).isEqualTo(1);
        assertThat(open.question().options()).hasSize(4);
        assertThat(open.phaseEndsInMs()).isEqualTo(8000);
        assertThat(open.seq()).isGreaterThan(start.seq());
    }

    @Test
    void answeringBeforeTheQuestionOpensOrForAFutureQuestionIsRefused() {
        LiveMatch match = match(3);
        assertThatThrownBy(() -> match.answer(anna, 1, 1, 0)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_QUESTION_NOT_OPEN"));
        match.advance(SECOND);
        assertThatThrownBy(() -> match.answer(anna, 2, 1, SECOND)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_QUESTION_NOT_OPEN"));
    }

    @Test
    void anAnswerAfterTheDeadlineIsLateEvenIfTheTickerHasNotClosedTheQuestionYet() {
        LiveMatch match = match(3);
        match.advance(SECOND);
        long deadline = SECOND + 10 * SECOND;
        // Một nano giây trước hạn: còn nhận.
        match.answer(anna, 1, 1, deadline - 1);
        // Đúng hạn: đã quá (Bob chưa trả lời nên câu chưa tự đóng, ticker cũng chưa chạy).
        assertThatThrownBy(() -> match.answer(bob, 1, 1, deadline)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("ARENA_ANSWER_LATE");
            assertThat(e.status().value()).isEqualTo(409);
        });
        match.advance(deadline);
        assertThatThrownBy(() -> match.answer(bob, 1, 1, deadline + SECOND)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_ANSWER_LATE"));
        // Câu đã chuyển sang xem đáp án rồi sang câu 2: trả lời lại câu 1 vẫn trễ.
        match.advance(deadline + 2 * SECOND);
        assertThatThrownBy(() -> match.answer(bob, 1, 1, deadline + 2 * SECOND)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_ANSWER_LATE"));
    }

    @Test
    void answeringTwiceAndAnInvalidOptionAreRefusedWithoutChangingTheFirstAnswer() {
        LiveMatch match = match(3);
        match.advance(SECOND);
        match.answer(anna, 1, 2, SECOND + 1);
        assertThatThrownBy(() -> match.answer(anna, 1, 1, SECOND + 2)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_ALREADY_ANSWERED"));
        assertThatThrownBy(() -> match.answer(bob, 1, 4, SECOND + 2)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_OPTION_INVALID"));
        assertThatThrownBy(() -> match.answer(bob, 1, -1, SECOND + 2)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ARENA_OPTION_INVALID"));
        assertThat(match.snapshot(anna, SECOND + 3).question().myChoice()).isEqualTo(2);
        // Bob chưa trả lời gì (lựa chọn sai không ghi): vẫn trả lời được.
        match.answer(bob, 1, 1, SECOND + 4);
    }

    @Test
    void nothingInTheSnapshotRevealsTheAnswerOrWhoWasRightUntilTheQuestionCloses() throws Exception {
        LiveMatch match = match(3);
        match.advance(SECOND);
        match.answer(anna, 1, 1, SECOND + SECOND);
        // Anna đúng, Bob chưa trả lời: Bob thấy "Anna đã trả lời" nhưng không thấy điểm đổi, đáp án đúng, hay Anna chọn gì.
        LiveMatch.ArenaSnapshot forBob = match.snapshot(bob, SECOND + 2 * SECOND);
        assertThat(forBob.players()).anySatisfy(p -> {
            assertThat(p.nickname()).isEqualTo("Anna");
            assertThat(p.answered()).isTrue();
            assertThat(p.score()).isZero();
        });
        assertThat(forBob.question().myChoice()).isNull();
        assertThat(forBob.reveal()).isNull();
        assertThat(forBob.result()).isNull();
        String raw = json.writeValueAsString(forBob);
        assertThat(raw).doesNotContain("\"correct\"").doesNotContain("\"fired\"").doesNotContain("\"points\"").doesNotContain("\"reveal\":{").doesNotContain("studentId");
        // Chỉ Anna thấy lựa chọn của chính mình.
        assertThat(match.snapshot(anna, SECOND + 2 * SECOND).question().myChoice()).isEqualTo(1);
    }

    @Test
    void theQuestionClosesEarlyWhenEveryoneAnsweredThenScoresAreCountedAndTheFastestCorrectFires() throws Exception {
        LiveMatch match = match(3);
        match.advance(SECOND);
        // Anna đúng sau 2 giây (còn 8/10: thưởng 40), Bob đúng sau 5 giây (còn 5/10: thưởng 25).
        match.answer(anna, 1, 1, SECOND + 2 * SECOND);
        match.answer(bob, 1, 1, SECOND + 5 * SECOND);
        LiveMatch.ArenaSnapshot reveal = match.snapshot(anna, SECOND + 5 * SECOND);
        assertThat(reveal.phase()).isEqualTo("REVEAL");
        assertThat(reveal.reveal().correctOptionId()).isEqualTo(1);
        assertThat(reveal.reveal().answers()).extracting(LiveMatch.ArenaAnswerView::nickname, LiveMatch.ArenaAnswerView::points, LiveMatch.ArenaAnswerView::fired)
                .containsExactly(tuple("Anna", 140, true), tuple("Bob", 125, false));
        assertThat(reveal.players()).extracting(LiveMatch.ArenaPlayerView::score).containsExactly(140, 125);
        // Xem đáp án 2 giây từ lúc câu đóng (không phải từ hạn), rồi sang câu 2.
        assertThat(reveal.phaseEndsInMs()).isEqualTo(2000);
        match.advance(SECOND + 5 * SECOND + 2 * SECOND);
        assertThat(match.snapshot(anna, 0).questionNo()).isEqualTo(2);
        assertThat(json.writeValueAsString(match.snapshot(anna, 0).question())).doesNotContain("correct");
    }

    @Test
    void aQuestionNobodyAnswersClosesAtTheDeadlineScoresNothingAndBreaksTheStreak() {
        LiveMatch match = match(3);
        match.advance(SECOND);
        long deadline = SECOND + 10 * SECOND;
        match.advance(deadline);
        LiveMatch.ArenaSnapshot reveal = match.snapshot(anna, deadline);
        assertThat(reveal.phase()).isEqualTo("REVEAL");
        assertThat(reveal.reveal().answers()).allSatisfy(a -> {
            assertThat(a.optionId()).isNull();
            assertThat(a.correct()).isFalse();
            assertThat(a.fired()).isFalse();
            assertThat(a.points()).isZero();
        });
        // Mốc câu 2 tính từ mốc đã lên lịch: ticker chậm 3 giây vẫn đưa câu 2 về đúng thời điểm.
        match.advance(deadline + 5 * SECOND);
        LiveMatch.ArenaSnapshot second = match.snapshot(anna, deadline + 5 * SECOND);
        assertThat(second.questionNo()).isEqualTo(2);
        assertThat(second.phaseEndsInMs()).isEqualTo(7000);
    }

    @Test
    void theThirdCorrectAnswerInARowStartsTheComboAndAWrongAnswerResetsIt() {
        LiveMatch match = match(5);
        long t = SECOND;
        match.advance(t);
        // Anna đúng 3 câu liền (mỗi câu trả lời ngay lúc mở: thưởng tốc độ tối đa 50), Bob luôn sai.
        long[] scoreAfter = new long[5];
        for (int q = 1; q <= 5; q++) {
            int annaOption = q == 4 ? 0 : 1;
            match.answer(anna, q, annaOption, t);
            match.answer(bob, q, 0, t);
            scoreAfter[q - 1] = match.snapshot(anna, t).players().get(0).score();
            t += 2 * SECOND;
            match.advance(t);
        }
        // 150, 300, (câu 3: 150 + combo 50) = 500, câu 4 sai = 500, câu 5 đúng nhưng chuỗi mới còn 1 = 650.
        assertThat(scoreAfter).containsExactly(150, 300, 500, 500, 650);
        assertThat(match.snapshot(anna, t).phase()).isEqualTo("DONE");
    }

    @Test
    void theMatchEndsWithPlacementsAndATieForFirstIsADraw() {
        LiveMatch match = match(3);
        long t = SECOND;
        match.advance(t);
        for (int q = 1; q <= 3; q++) {
            // Cùng đáp đúng cùng lúc: bằng điểm từng câu.
            match.answer(anna, q, 1, t);
            match.answer(bob, q, 1, t);
            t += 2 * SECOND;
            match.advance(t);
        }
        assertThat(match.isDone()).isTrue();
        assertThat(match.standings()).extracting(LiveMatch.Standing::placement).containsExactly(1, 1);
        assertThat(match.standings()).extracting(LiveMatch.Standing::result).containsExactly("DRAW", "DRAW");
        LiveMatch.ArenaSnapshot done = match.snapshot(bob, t);
        assertThat(done.phase()).isEqualTo("DONE");
        assertThat(done.phaseEndsInMs()).isZero();
        assertThat(done.result().saved()).isFalse();
        assertThat(done.result().rows()).allSatisfy(row -> {
            assertThat(row.ratingDelta()).isNull();
            assertThat(row.energy()).isNull();
        });

        match.applySaved(Map.of(anna, new LiveMatch.Saved(5, 10), bob, new LiveMatch.Saved(255, 10)));
        LiveMatch.ArenaSnapshot saved = match.snapshot(bob, t);
        assertThat(saved.result().saved()).isTrue();
        assertThat(saved.result().rows()).extracting(LiveMatch.ArenaResultRow::nickname, LiveMatch.ArenaResultRow::ratingDelta, LiveMatch.ArenaResultRow::energy, LiveMatch.ArenaResultRow::me)
                .containsExactly(tuple("Anna", 5, 10, false), tuple("Bob", 5, 10, true));
    }

    @Test
    void aTickerThatStalledForTheWholeMatchStillReplaysEveryStepInOrder() {
        LiveMatch match = match(3);
        // Một lần advance sau 5 phút: đi qua mọi câu và dừng ở DONE, không lặp vô hạn.
        assertThat(match.advance(300 * SECOND)).isTrue();
        assertThat(match.isDone()).isTrue();
        assertThat(match.advance(301 * SECOND)).isFalse();
        // Mốc xong là mốc đã lên lịch (đếm ngược 1 + 3 câu x (10 + 2) giây), không phải lúc ticker tỉnh dậy.
        assertThat(match.finishedAt()).isEqualTo(SECOND + 3 * 12 * SECOND);
    }

    @Test
    void aMatchNobodyAnsweredIsNoContestAndStandingsCountEachPlayersAnswers() {
        LiveMatch idle = match(3);
        assertThat(idle.noContest()).isFalse();
        idle.advance(300 * SECOND);
        assertThat(idle.noContest()).isTrue();
        assertThat(idle.standings()).extracting(LiveMatch.Standing::answered).containsExactly(0, 0);
        assertThat(idle.snapshot(anna, 0).result().noContest()).isTrue();

        // Chỉ Anna trả lời (đúng 2 trong 3 câu): trận có kết quả, Bob có 0 câu trả lời.
        LiveMatch partial = match(3);
        long t = SECOND;
        partial.advance(t);
        partial.answer(anna, 1, 1, t);
        partial.advance(t + 10 * SECOND);
        partial.advance(t + 12 * SECOND);
        partial.answer(anna, 2, 1, t + 12 * SECOND);
        partial.advance(300 * SECOND);
        assertThat(partial.isDone()).isTrue();
        assertThat(partial.noContest()).isFalse();
        assertThat(partial.standings()).extracting(LiveMatch.Standing::answered).containsExactly(2, 0);
        assertThat(partial.snapshot(anna, 0).result().noContest()).isFalse();
    }

    @Test
    void aMatchWhereNobodyScoredIsNoContestEvenIfSomeoneAnsweredWrongSoOneWrongAnswerPlusAnIdleAccountCannotFarm() {
        LiveMatch match = match(3);
        long t = SECOND;
        match.advance(t);
        // Anna trả lời SAI một câu (lựa chọn 0; đáp án đúng của bộ câu thử là lựa chọn 1), Bob bỏ trận: 0-0 không được thành HOÀ có điểm hạng.
        match.answer(anna, 1, 0, t);
        match.advance(300 * SECOND);
        assertThat(match.isDone()).isTrue();
        assertThat(match.standings()).extracting(LiveMatch.Standing::score).containsExactly(0, 0);
        assertThat(match.standings()).extracting(LiveMatch.Standing::answered).containsExactly(1, 0);
        assertThat(match.noContest()).isTrue();
    }

    @Test
    void aMatchWhoseResultCouldNotBeSavedSaysSoInTheFinalSnapshotSoTheClientStopsWaiting() {
        LiveMatch match = match(3);
        match.advance(300 * SECOND);
        assertThat(match.snapshot(anna, 0).result().saveFailed()).isFalse();
        long before = match.snapshot(anna, 0).seq();
        match.markSaveFailed();
        LiveMatch.ArenaResult result = match.snapshot(anna, 0).result();
        assertThat(result.saveFailed()).isTrue();
        assertThat(result.saved()).isFalse();
        assertThat(match.snapshot(anna, 0).seq()).isGreaterThan(before);
    }

    @Test
    void aStrangerCannotAnswerAndIsNotAPlayer() {
        LiveMatch match = match(3);
        UUID stranger = UUID.randomUUID();
        assertThat(match.hasPlayer(stranger)).isFalse();
        assertThat(match.hasPlayer(anna)).isTrue();
        assertThatThrownBy(() -> match.answer(stranger, 1, 1, SECOND)).isInstanceOf(IllegalArgumentException.class);
    }
}
