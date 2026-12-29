package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ExamSpeakingTotalsTest {

    private static final UUID SPEAKING = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    void theTeacherScoreReplacesTheMachineScoreAndEveryTotalFollows() throws Exception {
        ObjectNode result = (ObjectNode) new ObjectMapper().readTree("""
                {"activities":[{"id":"11111111-1111-1111-1111-111111111111","type":"SPEAKING","section":"Speaking","graded":true,"fraction":0.4,"pointsPossible":10,"pointsEarned":4},
                               {"id":"22222222-2222-2222-2222-222222222222","type":"MCQ","section":"Reading","graded":true,"fraction":1.0,"pointsPossible":10,"pointsEarned":10}],
                 "sections":[{"name":"Speaking","pointsEarned":4,"pointsPossible":10},{"name":"Reading","pointsEarned":10,"pointsPossible":10}],
                 "pointsEarned":14,"pointsPossible":20,"correctCount":1,"gradableCount":2}""");

        ExamSpeakingTotals.apply(result, SPEAKING, 100, "Đọc tốt", Instant.EPOCH);

        assertThat(result.path("pointsEarned").asInt()).isEqualTo(20);
        assertThat(result.path("correctCount").asInt()).isEqualTo(2);
        assertThat(result.at("/sections/0/pointsEarned").asInt()).isEqualTo(10);
        assertThat(result.at("/sections/1/pointsEarned").asInt()).isEqualTo(10);
        assertThat(result.at("/activities/0/aiFraction").asDouble()).isEqualTo(0.4);

        // Chấm lại: điểm máy vẫn giữ, tổng tính theo điểm mới.
        ExamSpeakingTotals.apply(result, SPEAKING, 0, null, Instant.EPOCH);

        assertThat(result.path("pointsEarned").asInt()).isEqualTo(10);
        assertThat(result.path("correctCount").asInt()).isEqualTo(1);
        assertThat(result.at("/activities/0/aiFraction").asDouble()).isEqualTo(0.4);
        assertThat(result.at("/activities/0/teacher").has("comment")).isFalse();
    }
}
