package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bộ chạy lưới phía server. Các ca mẫu ở {@code grid-cases/cases.json} DÙNG CHUNG với bộ chạy TypeScript ({@code web/e2e/grid-runner.spec.ts}): hai bên phải
 * cho cùng kết quả cho từng ca, nên sửa luật ở một bên mà quên bên kia sẽ làm một trong hai bài test đỏ.
 */
class GridRunnerTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TestFactory
    Stream<DynamicTest> everySharedCaseGivesTheExpectedResult() throws IOException {
        JsonNode cases = cases();
        assertThat(cases.size()).isGreaterThan(20);
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode c : cases) {
            tests.add(DynamicTest.dynamicTest(c.get("name").asText(), () -> {
                List<String> rows = new ArrayList<>();
                c.get("rows").forEach(row -> rows.add(row.asText()));
                List<GridRunner.Node> program = JSON.readerForListOf(GridRunner.Node.class).readValue(c.get("program"));
                GridRunner.Result result = GridRunner.run(rows, c.get("starBlocks").asInt(), program);
                JsonNode actual = JSON.valueToTree(result);
                assertThat(actual).isEqualTo(c.get("expected"));
            }));
        }
        return tests.stream();
    }

    @Test
    void theStepLimitStopsALoopThatNeverEnds() {
        List<GridRunner.Node> program = List.of(new GridRunner.Node("r", "REPEAT", 1_000_000, List.of(new GridRunner.Node("w", "WAIT", null, null, null, null)), null, null));
        GridRunner.Result result = GridRunner.run(List.of(">*"), 5, program);
        assertThat(result.error().reason()).isEqualTo("STEP_LIMIT");
        assertThat(result.steps()).isEqualTo(GridRunner.STEP_LIMIT + 1);
    }

    @Test
    void blocksAreCountedIncludingNestedOnes() {
        List<GridRunner.Node> inner = List.of(new GridRunner.Node("a", "FORWARD", null, null, null, null));
        List<GridRunner.Node> program = List.of(new GridRunner.Node("i", "IF_OBSTACLE", null, null, inner, inner), new GridRunner.Node("r", "REPEAT", 2, inner, null, null));
        assertThat(GridRunner.countBlocks(program)).isEqualTo(5);
        assertThat(GridRunner.coinsIn(List.of("o.o", ">*o"))).isEqualTo(3);
    }

    static JsonNode cases() throws IOException {
        try (InputStream in = GridRunnerTest.class.getResourceAsStream("/grid-cases/cases.json")) {
            return JSON.readTree(in);
        }
    }
}
