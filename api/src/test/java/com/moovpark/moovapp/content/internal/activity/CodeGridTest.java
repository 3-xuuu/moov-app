package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** B24: bài lập trình Robot qua codec (lưu), bộ chấm (nộp) và bộ phát cho học sinh (không lộ lời giải mẫu). */
class CodeGridTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());
    private final ActivityScorer scorer = new ActivityScorer(mapper);

    private static final String PROMPT = "[{\"type\":\"TEXT\",\"markdown\":\"Giúp Robot\"}]";
    private static final String SAMPLE = "[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"b\",\"type\":\"PICK\"},{\"id\":\"c\",\"type\":\"FORWARD\"}]";

    private String grid(String rows, String allowed, int max, int star, String sample) {
        return "{\"prompt\":" + PROMPT + ",\"rows\":" + rows + ",\"allowedBlocks\":" + allowed + ",\"maxBlocks\":" + max + ",\"starBlocks\":" + star + ",\"sampleSolution\":" + sample
                + ",\"explanation\":\"vì thế\"}";
    }

    private String valid() {
        return grid("[\">o*\"]", "[\"FORWARD\",\"PICK\",\"REPEAT\"]", 6, 3, SAMPLE);
    }

    private ActivityContent parse(String json) throws Exception {
        return codec.parse(ActivityType.CODE_GRID, mapper.readTree(json)).content();
    }

    private void assertInvalid(String json, String part) {
        assertThatThrownBy(() -> parse(json)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("ACTIVITY_INVALID");
            assertThat(e.getMessage()).contains(part);
        });
    }

    @Test
    void aSolvableGridIsAccepted() throws Exception {
        assertThat(parse(valid())).isInstanceOf(ActivityContent.CodeGrid.class);
    }

    @Test
    void theGridMustHaveOneStartOneGoalAndEvenRows() {
        assertInvalid(grid("[\"..*\"]", "[\"FORWARD\"]", 6, 3, SAMPLE), "ô xuất phát");
        assertInvalid(grid("[\">>*\"]", "[\"FORWARD\"]", 6, 3, SAMPLE), "ô xuất phát");
        assertInvalid(grid("[\">..\"]", "[\"FORWARD\"]", 6, 3, SAMPLE), "đích");
        assertInvalid(grid("[\">.*\",\"..\"]", "[\"FORWARD\"]", 6, 3, SAMPLE), "dài bằng nhau");
        assertInvalid(grid("[\">?*\"]", "[\"FORWARD\"]", 6, 3, SAMPLE), "không hợp lệ");
        assertInvalid(grid("[\"" + ">".repeat(1) + ".".repeat(10) + "*\"]", "[\"FORWARD\"]", 6, 3, SAMPLE), "size must be between 1 and 10");
    }

    @Test
    void blocksAndLimitsAreChecked() {
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"FORWARD\"]", 6, 3, SAMPLE), "trùng");
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"FLY\"]", 6, 3, SAMPLE), "không tồn tại");
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"PICK\"]", 6, 7, SAMPLE), "3 sao");
    }

    @Test
    void theSampleSolutionMustUseAllowedBlocksFitTheLimitAndReallySolveTheGrid() {
        // Dùng khối không được phép.
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\"]", 6, 3, SAMPLE), "không được dùng");
        // Nhiều khối hơn mức tối đa.
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"PICK\"]", 2, 2, SAMPLE), "nhiều hơn");
        // Không nhặt xu: chưa giải trọn bài.
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"PICK\"]", 6, 3, "[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"c\",\"type\":\"FORWARD\"}]"), "không giải được");
        // Không về đích.
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"PICK\"]", 6, 3, "[{\"id\":\"a\",\"type\":\"FORWARD\"}]"), "không giải được");
        // Id trùng, REPEAT thiếu thân, lặp quá nhiều lần.
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"PICK\"]", 6, 3, "[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"a\",\"type\":\"PICK\"}]"), "trùng");
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"REPEAT\"]", 6, 3, "[{\"id\":\"r\",\"type\":\"REPEAT\",\"times\":2}]"), "bên trong");
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"REPEAT\"]", 6, 3, "[{\"id\":\"r\",\"type\":\"REPEAT\",\"times\":99,\"body\":[{\"id\":\"f\",\"type\":\"FORWARD\"}]}]"), "lặp");
        // Khối thường mang phần con.
        assertInvalid(grid("[\">o*\"]", "[\"FORWARD\",\"PICK\"]", 6, 3, "[{\"id\":\"a\",\"type\":\"FORWARD\",\"body\":[{\"id\":\"b\",\"type\":\"PICK\"}]}]"), "không có phần lặp");
    }

    @Test
    void anUnknownFieldIsRejectedLikeEveryOtherType() {
        assertInvalid(valid().replace("\"explanation\"", "\"anwser\":1,\"explanation\""), "không đúng định dạng");
    }

    @Test
    void scoringRunsTheStudentProgramOnTheServerAndNeverRevealsTheSampleSolution() throws Exception {
        ActivityContent content = parse(valid());
        ActivityScorer.Result full = scorer.score(content, mapper.readTree("{\"program\":" + SAMPLE + "}"), (p, i) -> p + i);
        assertThat(full.fraction()).isEqualTo(1);
        JsonNode result = full.feedback().get("result");
        assertThat(result.get("reached").asBoolean()).isTrue();
        assertThat(result.get("stars").asInt()).isEqualTo(3);
        assertThat(result.get("blocks").asInt()).isEqualTo(3);
        assertThat(full.feedback().get("explanation").asText()).isEqualTo("vì thế");
        assertThat(full.feedback().toString()).doesNotContain("sampleSolution");

        // Về đích nhưng bỏ sót xu: nửa điểm, 1 sao.
        ActivityScorer.Result partial = scorer.score(content, mapper.readTree("{\"program\":[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"c\",\"type\":\"FORWARD\"}]}"), (p, i) -> p + i);
        assertThat(partial.fraction()).isEqualTo(0.5);
        assertThat(partial.feedback().at("/result/stars").asInt()).isEqualTo(1);

        // Lỗi: 0 điểm, kèm khối gây lỗi và lý do.
        ActivityScorer.Result crash = scorer.score(content, mapper.readTree("{\"program\":[{\"id\":\"x\",\"type\":\"FORWARD\"},{\"id\":\"y\",\"type\":\"FORWARD\"},{\"id\":\"z\",\"type\":\"FORWARD\"}]}"), (p, i) -> p + i);
        assertThat(crash.fraction()).isEqualTo(0);
        assertThat(crash.feedback().at("/result/error/reason").asText()).isEqualTo("OUT_OF_GRID");
        assertThat(crash.feedback().at("/result/error/blockId").asText()).isEqualTo("z");
    }

    @Test
    void aSubmittedProgramThatBreaksTheRulesIsAnInvalidAnswerNotAZero() throws Exception {
        ActivityContent content = parse(valid());
        for (String program : new String[] {"[]", "[{\"id\":\"a\",\"type\":\"TURN_LEFT\"}]", "[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"a\",\"type\":\"FORWARD\"}]",
                "[{\"id\":\"a b\",\"type\":\"FORWARD\"}]", "[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"b\",\"type\":\"FORWARD\"},{\"id\":\"c\",\"type\":\"FORWARD\"},{\"id\":\"d\",\"type\":\"FORWARD\"},{\"id\":\"e\",\"type\":\"FORWARD\"},{\"id\":\"f\",\"type\":\"FORWARD\"},{\"id\":\"g\",\"type\":\"FORWARD\"}]"}) {
            assertThatThrownBy(() -> scorer.score(content, mapper.readTree("{\"program\":" + program + "}"), (p, i) -> p + i))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ANSWER_INVALID"));
        }
        assertThatThrownBy(() -> scorer.score(content, mapper.readTree("{}"), (p, i) -> p + i)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> scorer.score(content, mapper.readTree("{\"program\":[],\"x\":1}"), (p, i) -> p + i)).isInstanceOf(ApiException.class);
    }

    @Test
    void anInfiniteLookingProgramStopsAtTheStepLimitInsteadOfHangingTheServer() throws Exception {
        ActivityContent content = parse(grid("[\">o*\"]", "[\"FORWARD\",\"PICK\",\"REPEAT\",\"WAIT\"]", 12, 3, SAMPLE));
        String nested = "[{\"id\":\"r1\",\"type\":\"REPEAT\",\"times\":20,\"body\":[{\"id\":\"r2\",\"type\":\"REPEAT\",\"times\":20,\"body\":[{\"id\":\"r3\",\"type\":\"REPEAT\",\"times\":20,\"body\":[{\"id\":\"w\",\"type\":\"WAIT\"}]}]}]}]";
        ActivityScorer.Result result = scorer.score(content, mapper.readTree("{\"program\":" + nested + "}"), (p, i) -> p + i);
        assertThat(result.fraction()).isEqualTo(0);
        assertThat(result.feedback().at("/result/error/reason").asText()).isEqualTo("STEP_LIMIT");
    }
}
