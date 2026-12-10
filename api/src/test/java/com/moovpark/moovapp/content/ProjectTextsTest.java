package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** K9b: phần chữ dịch được của bài dự án là CHỈ đề bài (khối chữ) và lời giải thích; mọi thứ khác lấy từ bài gốc, kể cả khi AI trả thêm trường. */
class ProjectTextsTest {

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode node(String text) throws Exception {
        return json.readTree(text);
    }

    private static final String BASE = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm nút\"},{\"type\":\"IMAGE\",\"mediaId\":\"11111111-1111-1111-1111-111111111111\",\"alt\":\"hình\"}],"
            + "\"design\":{\"components\":[{\"id\":\"Button1\",\"props\":{\"Text\":\"Bấm\"}}]},\"blocks\":[],\"rubric\":{\"minBlocks\":2},\"explanation\":\"Dùng khối\"}";

    @Test
    void theProjectionHoldsOnlyThePromptAndTheExplanation() throws Exception {
        JsonNode sent = ProjectTexts.projection(node(BASE));
        assertThat(sent.fieldNames()).toIterable().containsExactlyInAnyOrder("prompt", "explanation");
        assertThat(sent.toString()).doesNotContain("Button1").doesNotContain("minBlocks");
        assertThat(ProjectTexts.projection(node("{\"prompt\":[],\"explanation\":\"  \"}")).has("explanation")).isFalse();
    }

    @Test
    void theOverlayTakesOnlyTheTextBlocksAndTheExplanationAndIgnoresEverythingElseTheAnswerCarries() throws Exception {
        JsonNode merged = ProjectTexts.overlay(node(BASE), node("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Make the button\"},{\"type\":\"IMAGE\",\"mediaId\":\"22222222-2222-2222-2222-222222222222\",\"alt\":\"x\"}],"
                + "\"explanation\":\"Use blocks\",\"design\":{\"evil\":true},\"rubric\":{\"minBlocks\":0},\"blocks\":[1]}"));
        assertThat(merged.at("/prompt/0/markdown").asText()).isEqualTo("Make the button");
        assertThat(merged.at("/prompt/1/mediaId").asText()).as("khối ảnh giữ của bài gốc").isEqualTo("11111111-1111-1111-1111-111111111111");
        assertThat(merged.get("explanation").asText()).isEqualTo("Use blocks");
        assertThat(merged.get("design")).isEqualTo(node(BASE).get("design"));
        assertThat(merged.get("rubric")).isEqualTo(node(BASE).get("rubric"));
        assertThat(merged.get("blocks")).isEqualTo(node(BASE).get("blocks"));
    }

    @Test
    void aPromptOfAnotherShapeAndAnExplanationTheBaseNeverHadAreIgnored() throws Exception {
        JsonNode base = node("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Một\"}],\"rubric\":{}}");
        JsonNode merged = ProjectTexts.overlay(base, node("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"One\"},{\"type\":\"TEXT\",\"markdown\":\"Two\"}],\"explanation\":\"invented\"}"));
        assertThat(merged).isEqualTo(base);
        assertThat(ProjectTexts.sameShape(base.get("prompt"), node("[{\"type\":\"IMAGE\"}]"))).isFalse();
        assertThat(ProjectTexts.sameShape(base.get("prompt"), node("[{\"type\":\"TEXT\",\"markdown\":\"One\"}]"))).isTrue();
        // Chữ rỗng hay quá dài không thay chữ gốc.
        assertThat(ProjectTexts.overlay(base, node("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"  \"}]}")).at("/prompt/0/markdown").asText()).isEqualTo("Một");
        assertThat(ProjectTexts.overlay(base, node("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"" + "x".repeat(4_001) + "\"}]}")).at("/prompt/0/markdown").asText()).isEqualTo("Một");
    }

    @Test
    void onlyTheThreeProjectTypesAreProjects() {
        assertThat(ProjectTexts.TYPES).containsExactlyInAnyOrder("BLOCK_STAGE", "BLOCK_JR", "APP_BUILDER");
        assertThat(ProjectTexts.isProjectType("CODE_GRID")).isFalse();
        assertThat(ProjectTexts.isProjectType(null)).isFalse();
    }
}
