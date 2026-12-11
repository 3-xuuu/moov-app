package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.content.PublishedCourses;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Luật đạt của đề (Nhóm 12, E1): theo % điểm hay số câu đúng, tính lần cao nhất hay lần cuối. */
class ExamPassTest {

    private static PublishedCourses.ExamRules percent(int pass, String scoreCounts) {
        return new PublishedCourses.ExamRules(pass, null, 0, null, false, "PERCENT", null, false, false, "AFTER_SUBMIT", scoreCounts);
    }

    private static PublishedCourses.ExamRules count(int needed, String scoreCounts) {
        return new PublishedCourses.ExamRules(70, null, 0, null, false, "CORRECT_COUNT", needed, false, false, "AFTER_SUBMIT", scoreCounts);
    }

    @Test
    void percentModePassesFromThePassScoreUp() {
        assertThat(ExamPass.passed(percent(70, null), 70.0, 1)).isTrue();
        assertThat(ExamPass.passed(percent(70, null), 69.99, 9)).isFalse();
        assertThat(ExamPass.passed(percent(70, null), null, 9)).isFalse();
    }

    @Test
    void correctCountModeIgnoresThePercentAndNeedsTheCount() {
        assertThat(ExamPass.passed(count(7, null), 10.0, 7)).isTrue();
        assertThat(ExamPass.passed(count(7, null), 100.0, 6)).isFalse();
        // Lần thi lưu trước E1 không có số câu đúng: chưa đạt chứ không đạt oan.
        assertThat(ExamPass.passed(count(7, null), 100.0, null)).isFalse();
    }

    @Test
    void theCountedAttemptFollowsScoreCountsAndNoAttemptMeansNoVerdict() {
        ExamStore.Stats bestThenWorse = new ExamStore.Stats(2, Instant.now(), 90.0, 9, 20.0, 2);
        assertThat(ExamPass.passedByStats(percent(70, "BEST"), bestThenWorse)).isTrue();
        assertThat(ExamPass.passedByStats(percent(70, "LAST"), bestThenWorse)).isFalse();
        assertThat(ExamPass.passedByStats(count(5, "BEST"), bestThenWorse)).isTrue();
        assertThat(ExamPass.passedByStats(count(5, "LAST"), bestThenWorse)).isFalse();
        assertThat(ExamPass.passedByStats(percent(70, null), ExamStore.Stats.NONE)).isNull();
    }

    @Test
    void rulesStoredBeforeThisChangeReadAsTheOldBehaviour() {
        PublishedCourses.ExamRules old = new PublishedCourses.ExamRules(70, 3, 24, null, true);
        assertThat(old.passMode()).isEqualTo("PERCENT");
        assertThat(old.showAnswers()).isEqualTo("AFTER_SUBMIT");
        assertThat(old.scoreCounts()).isEqualTo("BEST");
        assertThat(old.shuffleQuestions()).isFalse();
        assertThat(old.byCorrectCount()).isFalse();
    }
}
