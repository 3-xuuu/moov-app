package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Đảo câu và đáp án của một lần thi (Nhóm 12, E1): ổn định theo lần thi, không đổi nội dung. */
class ExamShuffleTest {

    private final ObjectMapper json = new ObjectMapper();

    private PublishedCourses.ExamActivity mcq(UUID id) {
        ObjectNode content = json.createObjectNode();
        var options = content.putArray("options");
        for (String key : List.of("a", "b", "c", "d", "e")) {
            options.addObject().put("id", key).put("text", key.toUpperCase());
        }
        return new PublishedCourses.ExamActivity(id, "MCQ", "Câu", 1, null, content);
    }

    private List<PublishedCourses.ExamActivity> bank(int n) {
        List<PublishedCourses.ExamActivity> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(mcq(UUID.randomUUID()));
        }
        return list;
    }

    @Test
    void theSameAttemptAlwaysGetsTheSameOrderAndNothingIsLostOrAdded() {
        List<PublishedCourses.ExamActivity> bank = bank(12);
        UUID attempt = UUID.randomUUID();
        List<PublishedCourses.ExamActivity> first = ExamShuffle.questions(bank, attempt);
        assertThat(ExamShuffle.questions(bank, attempt)).isEqualTo(first);
        assertThat(first).containsExactlyInAnyOrderElementsOf(bank);
    }

    @Test
    void differentAttemptsGetDifferentOrdersAndTheOriginalListIsNotTouched() {
        List<PublishedCourses.ExamActivity> bank = bank(12);
        List<PublishedCourses.ExamActivity> snapshot = List.copyOf(bank);
        long different = java.util.stream.IntStream.range(0, 20).filter(i -> !ExamShuffle.questions(bank, UUID.randomUUID()).equals(bank)).count();
        assertThat(different).isGreaterThan(15);
        assertThat(bank).isEqualTo(snapshot);
    }

    @Test
    void optionsAreReorderedPerQuestionButKeepTheirIdsAndTexts() {
        PublishedCourses.ExamActivity question = mcq(UUID.randomUUID());
        UUID attempt = UUID.randomUUID();
        PublishedCourses.ExamActivity shuffled = ExamShuffle.options(question, attempt);
        assertThat(ExamShuffle.options(question, attempt).content()).isEqualTo(shuffled.content());
        List<String> ids = new ArrayList<>();
        shuffled.content().path("options").forEach(o -> {
            ids.add(o.get("id").asText());
            assertThat(o.get("text").asText()).isEqualTo(o.get("id").asText().toUpperCase());
        });
        assertThat(ids).containsExactlyInAnyOrder("a", "b", "c", "d", "e");
        // Bản gốc không đổi.
        assertThat(question.content().path("options").get(0).get("id").asText()).isEqualTo("a");
    }

    @Test
    void onlyMultipleChoiceHasItsOptionsShuffled() {
        PublishedCourses.ExamActivity other = new PublishedCourses.ExamActivity(UUID.randomUUID(), "FILL_BLANK", "x", 1, null, mcq(UUID.randomUUID()).content());
        assertThat(ExamShuffle.options(other, UUID.randomUUID())).isSameAs(other);
    }
}
