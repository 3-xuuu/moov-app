package com.moovpark.moovapp.content;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Cùng các ca biên với {@code web/scripts/reading.test.mjs}: hai bên phải coi cùng một câu là ngắn hay dài. */
class ReadingTextTest {

    @Test
    void anApostropheInsideAWordDoesNotSplitItAndDigitsAreNotWords() {
        assertThat(ReadingText.words("Don't stop, it\u2019s 3 o'clock!")).isEqualTo(4);
        assertThat(ReadingText.words(" ")).isZero();
    }

    @Test
    void aTextIsLongAboveTwoHundredCharactersOrSixtyWords() {
        assertThat(ReadingText.isLong("x".repeat(200))).isFalse();
        assertThat(ReadingText.isLong("x".repeat(201))).isTrue();
        assertThat(ReadingText.isLong("a ".repeat(60))).isFalse();
        assertThat(ReadingText.isLong("a ".repeat(61))).isTrue();
        assertThat(ReadingText.isLong("\uD83D\uDE00".repeat(200))).isFalse();
    }
}
