package com.moovpark.moovapp.center.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/** Luật bố cục app ({@link AppLayouts}) theo bộ ca {@code app-layout-cases/cases.json}; web chạy CÙNG file với {@code shared/appLayout.ts}. */
class AppLayoutsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TestFactory
    Stream<DynamicTest> sharedCases() throws IOException {
        JsonNode file;
        try (InputStream in = getClass().getResourceAsStream("/app-layout-cases/cases.json")) {
            file = JSON.readTree(in);
        }
        ObjectNode base = (ObjectNode) file.get("default");
        List<DynamicTest> tests = new ArrayList<>();
        tests.add(DynamicTest.dynamicTest("mặc định", () -> assertThat((JsonNode) JSON.valueToTree(AppLayouts.DEFAULT)).isEqualTo(base)));
        for (JsonNode c : file.get("cases")) {
            tests.add(DynamicTest.dynamicTest(c.get("name").asText(), () -> {
                JsonNode actual = AppLayouts.normalize(c.get("input")).<JsonNode>map(JSON::valueToTree).orElse(null);
                if (c.get("output").isNull()) {
                    assertThat(actual).isNull();
                    return;
                }
                ObjectNode expected = base.deepCopy();
                expected.setAll((ObjectNode) c.get("output"));
                assertThat(actual).isEqualTo(expected);
                // Dựng lại bố cục đã dựng thì không đổi: bản đọc từ database luôn hợp lệ.
                assertThat((JsonNode) JSON.valueToTree(AppLayouts.normalize(actual).orElseThrow())).isEqualTo(expected);
            }));
        }
        return tests.stream();
    }
}
