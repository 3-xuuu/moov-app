package com.moovpark.moovapp.learning.internal;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Khoảng giờ ngừng học (B16): qua nửa đêm (21:00 tới 05:00) và trong cùng một ngày (01:00 tới 05:00). */
class StudyGateTest {

    private static final LocalTime UNTIL = LocalTime.of(5, 0);

    @Test
    void aCurfewThatCrossesMidnightBlocksTheEveningAndTheEarlyMorningOnly() {
        LocalTime from = LocalTime.of(21, 0);
        assertThat(StudyGate.inCurfew(LocalTime.of(20, 59), from, UNTIL)).isFalse();
        assertThat(StudyGate.inCurfew(LocalTime.of(21, 0), from, UNTIL)).isTrue();
        assertThat(StudyGate.inCurfew(LocalTime.of(23, 59), from, UNTIL)).isTrue();
        assertThat(StudyGate.inCurfew(LocalTime.MIDNIGHT, from, UNTIL)).isTrue();
        assertThat(StudyGate.inCurfew(LocalTime.of(4, 59), from, UNTIL)).isTrue();
        assertThat(StudyGate.inCurfew(LocalTime.of(5, 0), from, UNTIL)).isFalse();
        assertThat(StudyGate.inCurfew(LocalTime.of(12, 0), from, UNTIL)).isFalse();
    }

    @Test
    void aCurfewInsideOneDayOnlyBlocksBetweenTheTwoTimes() {
        LocalTime from = LocalTime.of(1, 0);
        assertThat(StudyGate.inCurfew(LocalTime.of(0, 59), from, UNTIL)).isFalse();
        assertThat(StudyGate.inCurfew(LocalTime.of(1, 0), from, UNTIL)).isTrue();
        assertThat(StudyGate.inCurfew(LocalTime.of(4, 59), from, UNTIL)).isTrue();
        assertThat(StudyGate.inCurfew(LocalTime.of(5, 0), from, UNTIL)).isFalse();
        assertThat(StudyGate.inCurfew(LocalTime.of(23, 0), from, UNTIL)).isFalse();
    }

    @Test
    void aCurfewStartingExactlyWhenItEndsIsNeverActive() {
        assertThat(StudyGate.inCurfew(LocalTime.of(3, 0), UNTIL, UNTIL)).isFalse();
        assertThat(StudyGate.inCurfew(LocalTime.of(5, 0), UNTIL, UNTIL)).isFalse();
    }
}
