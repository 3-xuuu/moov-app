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
    void theOverlayTakesOnlyTheTextAndImageBlocksAndTheExplanationAndIgnoresEverythingElseTheAnswerCarries() throws Exception {
        JsonNode merged = ProjectTexts.overlay(node(BASE), node("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Make the button\"},{\"type\":\"IMAGE\",\"mediaId\":\"22222222-2222-2222-2222-222222222222\",\"alt\":\"x\"}],"
                + "\"explanation\":\"Use blocks\",\"design\":{\"evil\":true},\"rubric\":{\"minBlocks\":0},\"blocks\":[1]}"));
        assertThat(merged.at("/prompt/0/markdown").asText()).isEqualTo("Make the button");
        assertThat(merged.at("/prompt/1/mediaId").asText()).as("ảnh theo ngôn ngữ của bản dịch (CourseTextService kiểm ảnh thuộc trung tâm)").isEqualTo("22222222-2222-2222-2222-222222222222");
        assertThat(merged.at("/prompt/1/alt").asText()).isEqualTo("x");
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

    private static final String WITH_GUIDE = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm mèo chạy\"}],\"rubric\":{},\"guide\":{\"say\":\"Cần khối cờ.\",\"blocks\":[\"onflag\",\"forward\"],"
            + "\"demoMediaId\":\"11111111-1111-1111-1111-111111111111\",\"hints\":[\"Kéo cờ ra.\",\"Thêm khối đi.\"]}}";

    /** Nhóm 13: chữ của Bí kíp (lời và gợi ý) dịch được; tên khối và media là mã máy nên không đi qua AI và không bị AI đổi. */
    @Test
    void theGuideTextsAreTranslatedButItsBlocksAndDemoNeverLeaveOrChange() throws Exception {
        JsonNode sent = ProjectTexts.projection(node(WITH_GUIDE));
        assertThat(sent.at("/guide").fieldNames()).toIterable().containsExactlyInAnyOrder("say", "hints");
        assertThat(sent.toString()).doesNotContain("onflag").doesNotContain("11111111");

        JsonNode merged = ProjectTexts.overlay(node(WITH_GUIDE), node("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Make the cat run\"}],"
                + "\"guide\":{\"say\":\"I need the flag block.\",\"blocks\":[\"evil\"],\"demoMediaId\":\"22222222-2222-2222-2222-222222222222\",\"hints\":[\"Drag the flag out.\",\"Add a move block.\"]}}"));
        assertThat(merged.at("/guide/say").asText()).isEqualTo("I need the flag block.");
        assertThat(merged.at("/guide/hints/1").asText()).isEqualTo("Add a move block.");
        assertThat(merged.at("/guide/blocks")).isEqualTo(node(WITH_GUIDE).at("/guide/blocks"));
        assertThat(merged.at("/guide/demoMediaId").asText()).isEqualTo("11111111-1111-1111-1111-111111111111");

        // Số gợi ý khác, chữ rỗng hay quá dài: giữ nguyên chữ gốc của Bí kíp; bản gốc không có Bí kíp thì AI không bịa ra được.
        assertThat(ProjectTexts.overlay(node(WITH_GUIDE), node("{\"guide\":{\"say\":\"Hi\",\"hints\":[\"one\"]}}")).at("/guide/say").asText()).isEqualTo("Cần khối cờ.");
        assertThat(ProjectTexts.overlay(node(WITH_GUIDE), node("{\"guide\":{\"say\":\"" + "x".repeat(161) + "\",\"hints\":[\"a\",\"b\"]}}")).at("/guide/say").asText()).isEqualTo("Cần khối cờ.");
        assertThat(ProjectTexts.overlay(node(BASE), node("{\"guide\":{\"say\":\"invented\",\"hints\":[]}}")).has("guide")).isFalse();
    }

    private static final String APP = "{\"prompt\":[],\"design\":{\"screens\":[\"Screen1\"],\"components\":[{\"id\":\"Btn\",\"type\":\"Button\",\"parent\":null,\"screen\":\"Screen1\",\"props\":{\"Text\":\"Bấm\",\"BackgroundColor\":\"#fff\",\"FontSize\":14}}]},"
            + "\"blocks\":[{\"type\":\"event\",\"component\":\"Btn\",\"event\":\"Click\",\"body\":[{\"type\":\"text\",\"value\":\"Chào\"},{\"type\":\"num\",\"value\":1}]}],\"rubric\":{\"minBlocks\":2}}";

    @Test
    void anAppStarterTakesTheTranslatedTextsOfComponentsAndTextBlocksButNothingElse() throws Exception {
        JsonNode merged = ProjectTexts.overlay(node(APP), node("{\"design\":{\"components\":[{\"id\":\"Btn\",\"type\":\"Button\",\"parent\":null,\"screen\":\"Screen1\",\"props\":{\"Text\":\"Tap\",\"BackgroundColor\":\"#000\",\"FontSize\":99}}]},"
                + "\"blocks\":[{\"type\":\"event\",\"component\":\"Btn\",\"event\":\"Click\",\"body\":[{\"type\":\"text\",\"value\":\"Hello\"},{\"type\":\"num\",\"value\":1}]}]}"));
        assertThat(merged.at("/design/components/0/props/Text").asText()).isEqualTo("Tap");
        assertThat(merged.at("/design/components/0/props/BackgroundColor").asText()).as("màu không dịch").isEqualTo("#fff");
        assertThat(merged.at("/design/components/0/props/FontSize").asInt()).isEqualTo(14);
        assertThat(merged.at("/blocks/0/body/0/value").asText()).isEqualTo("Hello");
        assertThat(merged.at("/rubric")).isEqualTo(node(APP).get("rubric"));
    }

    @Test
    void anAppStarterOfAnotherStructureKeepsTheBaseTexts() throws Exception {
        // Khác id thành phần: không ghép chữ thành phần. Khối khác loại: không ghép chữ khối.
        JsonNode merged = ProjectTexts.overlay(node(APP), node("{\"design\":{\"components\":[{\"id\":\"Other\",\"type\":\"Button\",\"parent\":null,\"screen\":\"Screen1\",\"props\":{\"Text\":\"Tap\"}}]},"
                + "\"blocks\":[{\"type\":\"event\",\"component\":\"Btn\",\"event\":\"Click\",\"body\":[{\"type\":\"num\",\"value\":\"Hello\"},{\"type\":\"num\",\"value\":1}]}]}"));
        assertThat(merged.at("/design/components/0/props/Text").asText()).isEqualTo("Bấm");
        assertThat(merged.at("/blocks/0/body/0/value").asText()).isEqualTo("Chào");
    }
}
