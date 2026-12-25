package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PublishedCourses.ExamConfig;
import com.moovpark.moovapp.content.PublishedCourses.ScoreRow;
import com.moovpark.moovapp.content.WritingRubrics;
import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExamScoringTest {

    private final ObjectMapper json = new ObjectMapper();
    private static final UUID WRITING = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TASK_1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TASK_2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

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

    @Test
    void theSecondOfTwoIeltsWritingTasksCountsDouble() throws Exception {
        // (5 + 2 x 7) / 3 = 6.33 làm tròn 6.5; chia đều sẽ ra 6.0.
        JsonNode scale = ExamScoring.scale(json, ielts(), writings(true, true), Map.of(TASK_1, 5.0, TASK_2, 7.0));
        assertThat(scale.at("/sections/0/score").asDouble()).isEqualTo(6.5);
        // Task 1 bỏ trống tính 0: (0 + 2 x 7) / 3 = 4.67 làm tròn 4.5.
        assertThat(ExamScoring.scale(json, ielts(), writings(false, true), Map.of(TASK_2, 7.0)).at("/sections/0/score").asDouble()).isEqualTo(4.5);
        // Task 2 bỏ trống: (7 + 0) / 3 = 2.33 làm tròn 2.5.
        assertThat(ExamScoring.scale(json, ielts(), writings(true, false), Map.of(TASK_1, 7.0)).at("/sections/0/score").asDouble()).isEqualTo(2.5);
    }

    @Test
    void toeicWritingIsReportedOutOf200InStepsOf10() throws Exception {
        ExamConfig toeic = new ExamConfig(List.of(), "TOEIC_SCALED", Map.of());
        // Không có trọng số Task 2: (150 + 160) / 2 = 155 làm tròn 160.
        JsonNode scale = ExamScoring.scale(json, toeic, writings(true, true), Map.of(TASK_1, 150.0, TASK_2, 160.0));
        assertThat(scale.at("/sections/0/score").asDouble()).isEqualTo(160.0);
        assertThat(scale.at("/sections/0/max").asInt()).isEqualTo(200);
        assertThat(scale.get("overall").asDouble()).isEqualTo(160.0);
    }

    @Test
    void aTeacherGradesToeicWritingFrom0To200InStepsOf10() {
        assertThat(ExamGradingService.validScore("TOEIC_SCALED", 0)).isTrue();
        assertThat(ExamGradingService.validScore("TOEIC_SCALED", 200)).isTrue();
        assertThat(ExamGradingService.validScore("TOEIC_SCALED", 210)).isFalse();
        assertThat(ExamGradingService.validScore("TOEIC_SCALED", 155)).isFalse();
        assertThat(ExamGradingService.validScore("TOEIC_SCALED", -10)).isFalse();
    }

    private static Map<String, BigDecimal> given(Object... pairs) {
        Map<String, BigDecimal> given = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            given.put((String) pairs[i], new BigDecimal(pairs[i + 1].toString()));
        }
        return given;
    }

    private static double total(String scale, String rubric, String taskType, Map<String, BigDecimal> given) {
        List<WritingRubrics.RubricCriterion> criteria = WritingRubrics.criteria(rubric, taskType);
        return ExamGradingService.total(scale, criteria, ExamGradingService.marks(criteria, given));
    }

    @Test
    void criteriaBecomeTheScoreOfTheWritingByTheScaleOfTheExam() throws Exception {
        // IELTS: 6+7+6+6 = 6.25 làm tròn LÊN 6.5; 6.75 lên 7.0.
        double task1 = total("IELTS_BAND", "IELTS_ACADEMIC", "IELTS_TASK_1", given("TASK_ACHIEVEMENT", 6, "COHERENCE_COHESION", 6, "LEXICAL_RESOURCE", 6, "GRAMMAR", 6));
        double task2 = total("IELTS_BAND", "IELTS_ACADEMIC", "IELTS_TASK_2", given("TASK_RESPONSE", 6, "COHERENCE_COHESION", 7, "LEXICAL_RESOURCE", 6, "GRAMMAR", 6));
        assertThat(task1).isEqualTo(6.0);
        assertThat(task2).isEqualTo(6.5);
        assertThat(total("IELTS_BAND", "IELTS_GENERAL", "IELTS_TASK_1", given("TASK_ACHIEVEMENT", 7, "COHERENCE_COHESION", 7, "LEXICAL_RESOURCE", 7, "GRAMMAR", 6))).isEqualTo(7.0);
        // Task 2 hệ số 2: (6.0 + 2 x 6.5) / 3 = 6.33 làm tròn 6.5.
        JsonNode scale = ExamScoring.scale(json, ielts(), writings(true, true), Map.of(TASK_1, task1, TASK_2, task2));
        assertThat(scale.at("/sections/0/score").asDouble()).isEqualTo(6.5);
        // Cambridge: tổng trên tổng tối đa, quy về 100, làm tròn số nguyên.
        assertThat(total("NONE", "CAMBRIDGE_A2_KEY", "EMAIL", given("CONTENT", 4, "ORGANISATION", 3, "LANGUAGE", 5))).isEqualTo(80.0);
        assertThat(total("NONE", "CAMBRIDGE_B1_PRELIMINARY", "STORY", given("CONTENT", 3, "COMMUNICATIVE_ACHIEVEMENT", 3, "ORGANISATION", 3, "LANGUAGE", 4))).isEqualTo(65.0);
        assertThat(total("NONE", "CAMBRIDGE_A2_FLYERS", "PICTURE_STORY", given("HOLISTIC", 3))).isEqualTo(60.0);
        assertThat(total("NONE", "CAMBRIDGE_A1_MOVERS", "MOVERS_WRITE_SENTENCE", given("COMPREHENSIBLE", 1, "ACCURACY", 0))).isEqualTo(50.0);
        assertThat(total("NONE", "CAMBRIDGE_A1_MOVERS", "MOVERS_COMPLETE_SENTENCE", given("ACCURACY", 1))).isEqualTo(100.0);
        // TOEIC Viết: điểm thô của câu; "4.0" vẫn là số nguyên 4.
        assertThat(total("TOEIC_RAW", "TOEIC_SW", "TOEIC_W_OPINION_ESSAY", given("HOLISTIC", "4.0"))).isEqualTo(4.0);
    }

    @Test
    void theCriteriaMustBeExactlyThoseOfTheTaskWholeNumbersWithinTheMaximum() {
        for (Map<String, BigDecimal> bad : List.of(given("CONTENT", 4, "ORGANISATION", 3), given("CONTENT", 4, "ORGANISATION", 3, "LANGUAGE", 5, "GRAMMAR", 1),
                given("CONTENT", 4, "ORGANISATION", 3, "GRAMMAR", 1), given("CONTENT", 6, "ORGANISATION", 3, "LANGUAGE", 5), given("CONTENT", -1, "ORGANISATION", 3, "LANGUAGE", 5),
                given("CONTENT", "4.5", "ORGANISATION", 3, "LANGUAGE", 5))) {
            assertThatThrownBy(() -> ExamGradingService.marks(WritingRubrics.criteria("CAMBRIDGE_A2_KEY", "EMAIL"), bad)).as(bad.toString()).isInstanceOf(ApiException.class);
        }
    }

    @Test
    void toeicRawAddsThePointsOfEveryWritingAndNeverConvertsThem() throws Exception {
        ExamConfig toeic = new ExamConfig(List.of(), "TOEIC_RAW", Map.of());
        List<UUID> ids = java.util.stream.IntStream.range(0, 8).mapToObj(i -> UUID.randomUUID()).toList();
        Map<UUID, Integer> maxes = new LinkedHashMap<>();
        Map<UUID, Double> grades = new LinkedHashMap<>();
        StringBuilder activities = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            int max = i < 5 ? 3 : i < 7 ? 4 : 5;
            maxes.put(ids.get(i), max);
            grades.put(ids.get(i), (double) max);
            activities.append(i == 0 ? "" : ",").append("{\"id\":\"" + ids.get(i) + "\",\"type\":\"WRITING\",\"answered\":true}");
        }
        // Đề không chia phần: phần không có tên, điểm thô vẫn cộng được.
        JsonNode result = json.readTree("{\"sections\":[{\"pointsEarned\":0,\"pointsPossible\":0}],\"activities\":[" + activities + "]}");
        JsonNode full = ExamScoring.scale(json, toeic, result, grades, maxes);
        assertThat(full.get("overall").asInt()).isEqualTo(28);
        assertThat(full.get("max").asInt()).isEqualTo(28);
        assertThat(full.at("/sections/0/score").asInt()).isEqualTo(28);
        assertThat(full.at("/sections/0/max").asInt()).isEqualTo(28);

        grades.remove(ids.get(7));
        JsonNode waiting = ExamScoring.scale(json, toeic, result, grades, maxes);
        assertThat(waiting.get("pendingWriting").asBoolean()).isTrue();
        assertThat(waiting.has("overall")).isFalse();
        assertThat(waiting.get("max").asInt()).isEqualTo(28);
        // Lời gọi 4 tham số (không biết điểm tối đa) vẫn cộng được, chỉ không có max.
        assertThat(ExamScoring.scale(json, toeic, result, grades).has("max")).isFalse();
    }

    private JsonNode writings(boolean first, boolean second) throws Exception {
        return json.readTree("{\"sections\":[{\"name\":\"Writing\",\"pointsEarned\":0,\"pointsPossible\":0}],\"activities\":["
                + "{\"id\":\"" + TASK_1 + "\",\"type\":\"WRITING\",\"section\":\"Writing\",\"answered\":" + first + "},"
                + "{\"id\":\"" + TASK_2 + "\",\"type\":\"WRITING\",\"section\":\"Writing\",\"answered\":" + second + "}]}");
    }
}
