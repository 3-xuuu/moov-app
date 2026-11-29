package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PublishedCourses.ExamConfig;
import com.moovpark.moovapp.content.PublishedCourses.ScoreRow;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ExamScoringTest {

    private final ObjectMapper json = new ObjectMapper();
    private static final UUID WRITING = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static final List<ScoreRow> LISTENING = List.of(new ScoreRow(0, 0), new ScoreRow(10, 4.5), new ScoreRow(20, 6.0), new ScoreRow(30, 7.5), new ScoreRow(39, 9.0));
    private static final List<ScoreRow> READING = List.of(new ScoreRow(0, 0), new ScoreRow(15, 5.0), new ScoreRow(30, 7.0));

    private ExamConfig ielts() {
        return new ExamConfig(List.of(), "IELTS_BAND", Map.of("Listening", LISTENING, "Reading", READING));
    }

    private JsonNode result(int listening, int reading, boolean writingAnswered) throws Exception {
        return json.readTree("{\"sections\":[{\"name\":\"Listening\",\"pointsEarned\":" + listening + ",\"pointsPossible\":40},{\"name\":\"Reading\",\"pointsEarned\":" + reading
                + ",\"pointsPossible\":40},{\"name\":\"Writing\",\"pointsEarned\":0,\"pointsPossible\":0},{\"name\":\"Speaking\",\"pointsEarned\":3,\"pointsPossible\":5}],"
                + "\"activities\":[{\"id\":\"" + WRITING + "\",\"type\":\"WRITING\",\"section\":\"Writing\",\"answered\":" + writingAnswered + "}]}");
    }

    @Test
    void aRawScoreTakesTheScaledScoreOfTheHighestRowNotAboveIt() {
        assertThat(ExamScoring.lookup(LISTENING, 0)).isEqualTo(0.0);
        assertThat(ExamScoring.lookup(LISTENING, 9)).isEqualTo(0.0);
        assertThat(ExamScoring.lookup(LISTENING, 10)).isEqualTo(4.5);
        assertThat(ExamScoring.lookup(LISTENING, 29)).isEqualTo(6.0);
        assertThat(ExamScoring.lookup(LISTENING, 40)).isEqualTo(9.0);
        assertThat(ExamScoring.lookup(List.of(), 5)).isNull();
    }

    @Test
    void ieltsBandsRoundToHalfAPoint() {
        assertThat(ExamScoring.roundBand(6.25)).isEqualTo(6.5);
        assertThat(ExamScoring.roundBand(6.75)).isEqualTo(7.0);
        assertThat(ExamScoring.roundBand(6.24)).isEqualTo(6.0);
        assertThat(ExamScoring.roundBand(5.0)).isEqualTo(5.0);
    }

    @Test
    void theOverallBandWaitsForWritingAndIgnoresSectionsWithoutAScale() throws Exception {
        // Writing đã làm nhưng chưa chấm: chưa có điểm tổng, Listening và Reading đã có band; Speaking không có band.
        JsonNode pending = ExamScoring.scale(json, ielts(), result(30, 15, true), Map.of());
        assertThat(pending.get("pendingWriting").asBoolean()).isTrue();
        assertThat(pending.has("overall")).isFalse();
        assertThat(pending.at("/sections/0/score").asDouble()).isEqualTo(7.5);
        assertThat(pending.at("/sections/1/score").asDouble()).isEqualTo(5.0);
        assertThat(pending.at("/sections/2/pending").asBoolean()).isTrue();
        assertThat(pending.at("/sections/3").has("score")).isFalse();

        // Giáo viên chấm Writing 6.5: tổng = (7.5 + 5.0 + 6.5) / 3 = 6.33 làm tròn 6.5.
        JsonNode graded = ExamScoring.scale(json, ielts(), result(30, 15, true), Map.of(WRITING, 6.5));
        assertThat(graded.get("pendingWriting").asBoolean()).isFalse();
        assertThat(graded.at("/sections/2/score").asDouble()).isEqualTo(6.5);
        assertThat(graded.get("overall").asDouble()).isEqualTo(6.5);
    }

    @Test
    void anUnansweredWritingScoresZeroWithoutWaitingForATeacher() throws Exception {
        JsonNode scale = ExamScoring.scale(json, ielts(), result(30, 30, false), Map.of());
        assertThat(scale.get("pendingWriting").asBoolean()).isFalse();
        assertThat(scale.at("/sections/2/score").asDouble()).isEqualTo(0.0);
        // (7.5 + 7.0 + 0) / 3 = 4.83 -> 5.0
        assertThat(scale.get("overall").asDouble()).isEqualTo(5.0);
    }

    @Test
    void toeicAddsTheScaledSectionsAndAnExamWithoutAScaleHasNone() throws Exception {
        ExamConfig toeic = new ExamConfig(List.of(), "TOEIC_SCALED", Map.of("Listening", List.of(new ScoreRow(0, 5), new ScoreRow(10, 100)), "Reading", List.of(new ScoreRow(0, 5), new ScoreRow(10, 150))));
        JsonNode result = json.readTree("{\"sections\":[{\"name\":\"Listening\",\"pointsEarned\":12,\"pointsPossible\":100},{\"name\":\"Reading\",\"pointsEarned\":3,\"pointsPossible\":100}],\"activities\":[]}");
        JsonNode scale = ExamScoring.scale(json, toeic, result, Map.of());
        assertThat(scale.get("overall").asDouble()).isEqualTo(105.0);
        assertThat(ExamScoring.scale(json, ExamConfig.NONE, result, Map.of())).isNull();
    }
}
