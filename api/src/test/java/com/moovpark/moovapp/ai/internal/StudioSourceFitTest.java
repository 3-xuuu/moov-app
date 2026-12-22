package com.moovpark.moovapp.ai.internal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Chia trần ký tự cho nhiều nguồn ({@link StudioJobService#fitAll}). */
class StudioSourceFitTest {

    @Test
    void everythingIsKeptWhenItFitsIncludingExactlyAtTheCap() {
        assertThat(StudioJobService.fitAll(List.of("aaaa", "b"), 100)).isEqualTo("aaaa\n\nb");
        assertThat(StudioJobService.fitAll(List.of("aaaa", "b"), 7)).isEqualTo("aaaa\n\nb");
    }

    @Test
    void aLongFirstSourceDoesNotEatTheLaterOnesAndShortOnesGiveTheirRoomAway() {
        String out = StudioJobService.fitAll(List.of("a".repeat(1000), "b".repeat(1000), "c".repeat(10)), 214);
        assertThat(out).isEqualTo("a".repeat(100) + "\n\n" + "b".repeat(100) + "\n\n" + "c".repeat(10));
    }

    @Test
    void theResultNeverExceedsTheCap() {
        assertThat(StudioJobService.fitAll(List.of("aaaa", "bbbb", "cccc"), 3).length()).isLessThanOrEqualTo(3);
    }

    @Test
    void cuttingNeverSplitsASurrogatePair() {
        assertThat(StudioJobService.cut("ab\uD83D\uDC2C", 3)).isEqualTo("ab");
        assertThat(StudioJobService.cut("ab\uD83D\uDC2C", 4)).isEqualTo("ab\uD83D\uDC2C");
        assertThat(StudioJobService.fitAll(List.of("\uD83D\uDC2C\uD83D\uDC2C"), 3)).isEqualTo("\uD83D\uDC2C");
    }

    @Test
    void aLongEnglishFirstDocumentDoesNotDecideTheLanguageAlone() {
        String english = "The dolphin swims in the warm blue sea. ".repeat(150);
        String vietnamese = "Cá heo bơi giữa biển xanh ấm áp mỗi buổi sáng. ".repeat(500);
        assertThat(StudioJobService.detectLanguage(english + "\n\n" + vietnamese, "en")).isEqualTo("vi");
    }
}
