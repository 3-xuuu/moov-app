package com.moovpark.moovapp.arena.internal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Xếp hạng, điểm hạng và bậc: hàm thuần của Đấu trường (B22). */
class ScoringAndTiersTest {

    @Test
    void placementsShareTheBestPlaceAmongTiedScoresAndKeepInputOrder() {
        assertThat(Scoring.placements(new int[]{10, 30, 20})).containsExactly(3, 1, 2);
        assertThat(Scoring.placements(new int[]{10, 10, 5})).containsExactly(1, 1, 3);
        assertThat(Scoring.placements(new int[]{7, 7})).containsExactly(1, 1);
        assertThat(Scoring.placements(new int[]{0, 0, 0, 0})).containsExactly(1, 1, 1, 1);
    }

    @Test
    void ratingDeltasFollowThePlacementAndTiedPlayersSplitTheirPlaces() {
        int[] two = {25, -15};
        assertThat(Scoring.ratingDeltas(new int[]{200, 100}, two)).containsExactly(25, -15);
        assertThat(Scoring.ratingDeltas(new int[]{100, 200}, two)).containsExactly(-15, 25);
        // Hoà: chia đều phần của hạng 1 và 2: (25 - 15) / 2 = 5 mỗi em.
        assertThat(Scoring.ratingDeltas(new int[]{100, 100}, two)).containsExactly(5, 5);
        int[] four = {25, 10, -5, -15};
        assertThat(Scoring.ratingDeltas(new int[]{40, 10, 30, 20}, four)).containsExactly(25, -15, 10, -5);
        // Hai em bằng điểm ở hạng 2 và 3: (10 - 5) / 2 = 2 (làm tròn về 0).
        assertThat(Scoring.ratingDeltas(new int[]{40, 20, 20, 10}, four)).containsExactly(25, 2, 2, -15);
        // Hai em cuối bằng điểm: (-5 + -6) / 2 = -5 (chia nguyên làm tròn về 0, không phải -6).
        assertThat(Scoring.ratingDeltas(new int[]{9, 1, 1}, new int[]{25, -5, -6})).containsExactly(25, -5, -5);
    }

    @Test
    void aTableWithTheWrongSizeIsRejected() {
        assertThatThrownBy(() -> Scoring.ratingDeltas(new int[]{1, 2, 3}, new int[]{25, -15})).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resultIsWinForALoneFirstDrawForSharedFirstAndLossOtherwise() {
        int[] placements = Scoring.placements(new int[]{30, 20, 10});
        assertThat(Scoring.result(placements[0], placements)).isEqualTo("WIN");
        assertThat(Scoring.result(placements[1], placements)).isEqualTo("LOSS");
        int[] tied = Scoring.placements(new int[]{30, 30, 10});
        assertThat(Scoring.result(tied[0], tied)).isEqualTo("DRAW");
        assertThat(Scoring.result(tied[2], tied)).isEqualTo("LOSS");
    }

    @Test
    void tiersAreTwelveStepsOfTierPointsAndTheLastOneIsOpenEnded() {
        assertThat(Tiers.of(0, 100)).isEqualTo(new Tiers("BRONZE", 1));
        assertThat(Tiers.of(99, 100)).isEqualTo(new Tiers("BRONZE", 1));
        assertThat(Tiers.of(100, 100)).isEqualTo(new Tiers("BRONZE", 2));
        assertThat(Tiers.of(300, 100)).isEqualTo(new Tiers("SILVER", 1));
        assertThat(Tiers.of(800, 100)).isEqualTo(new Tiers("GOLD", 3));
        assertThat(Tiers.of(900, 100)).isEqualTo(new Tiers("DIAMOND", 1));
        assertThat(Tiers.of(1100, 100)).isEqualTo(new Tiers("DIAMOND", 3));
        assertThat(Tiers.of(99_999, 100)).isEqualTo(new Tiers("DIAMOND", 3));
        assertThat(Tiers.of(-50, 100)).isEqualTo(new Tiers("BRONZE", 1));
        assertThat(Tiers.of(900, 100).index()).isEqualTo(3);
        assertThat(Tiers.of(0, 100).index()).isZero();
    }
}
