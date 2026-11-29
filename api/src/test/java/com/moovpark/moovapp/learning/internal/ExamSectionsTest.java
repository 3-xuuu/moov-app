package com.moovpark.moovapp.learning.internal;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExamSectionsTest {

    private static final Instant START = Instant.parse("2026-11-29T08:00:00Z");
    private static final List<String> NAMES = List.of("Listening", "Reading", "Writing");
    private static final List<Integer> MINUTES = List.of(30, 60, 60);

    private static ExamSections.Plan at(String time, Map<Integer, Instant> closed) {
        return ExamSections.plan(NAMES, MINUTES, START, closed, Instant.parse(time));
    }

    @Test
    void sectionsRunBackToBackFromTheStartTime() {
        ExamSections.Plan first = at("2026-11-29T08:10:00Z", Map.of());
        assertThat(first.current()).isZero();
        assertThat(first.finished()).isFalse();
        assertThat(first.slots()).extracting(ExamSections.Slot::status).containsExactly("CURRENT", "UPCOMING", "UPCOMING");
        assertThat(first.slots().get(1).startsAt()).isEqualTo(Instant.parse("2026-11-29T08:30:00Z"));
        assertThat(first.slots().get(2).endsAt()).isEqualTo(Instant.parse("2026-11-29T10:30:00Z"));

        // Hết giờ Listening mà không ai bấm gì: sang Reading ngay, phần Listening khoá.
        ExamSections.Plan second = at("2026-11-29T08:30:01Z", Map.of());
        assertThat(second.current()).isEqualTo(1);
        assertThat(second.slots()).extracting(ExamSections.Slot::status).containsExactly("DONE", "CURRENT", "UPCOMING");
        assertThat(at("2026-11-29T09:45:00Z", Map.of()).currentName()).isEqualTo("Writing");
    }

    @Test
    void closingASectionEarlyStartsTheNextOneRightAway() {
        ExamSections.Plan plan = at("2026-11-29T08:20:00Z", Map.of(0, Instant.parse("2026-11-29T08:15:00Z")));
        assertThat(plan.current()).isEqualTo(1);
        assertThat(plan.slots().get(0).endsAt()).isEqualTo(Instant.parse("2026-11-29T08:15:00Z"));
        assertThat(plan.slots().get(1).startsAt()).isEqualTo(Instant.parse("2026-11-29T08:15:00Z"));
        assertThat(plan.slots().get(1).endsAt()).isEqualTo(Instant.parse("2026-11-29T09:15:00Z"));
    }

    @Test
    void aCloseTimeAfterTheSectionDeadlineOrBeforeItStartedIsIgnored() {
        assertThat(at("2026-11-29T08:40:00Z", Map.of(0, Instant.parse("2026-11-29T09:00:00Z"))).current()).isEqualTo(1);
        assertThat(at("2026-11-29T08:00:00Z", Map.of(0, Instant.parse("2026-11-29T07:00:00Z"))).current()).isZero();
    }

    @Test
    void afterTheLastSectionTheExamIsFinishedAndStaysOnTheLastSlot() {
        ExamSections.Plan plan = at("2026-11-29T11:00:00Z", Map.of());
        assertThat(plan.finished()).isTrue();
        assertThat(plan.current()).isEqualTo(2);
        assertThat(plan.slots()).extracting(ExamSections.Slot::status).containsOnly("DONE");
        // Đúng giờ kết thúc phần cuối vẫn còn là phần hiện tại (không hụt một tích tắc).
        assertThat(at("2026-11-29T10:30:00Z", Map.of()).finished()).isFalse();
    }
}
