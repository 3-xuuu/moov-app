package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Hành trình của bé (Nhóm 13) qua codec: khối CONTENT SAY, STEP, {@code phase}, và {@code guide} (Bí kíp) của bốn loại bài thực hành. CONTENT cũ không đổi một byte.
 */
class JourneyContentTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());

    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề bài\"}";
    private static final String PROMPT = "[" + TEXT + "]";

    private ActivityCodec.Parsed parse(ActivityType type, String json) throws Exception {
        return codec.parse(type, mapper.readTree(json));
    }

    private void assertInvalid(ActivityType type, String json, String part) {
        assertThatThrownBy(() -> parse(type, json)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("ACTIVITY_INVALID");
            assertThat(e.getMessage()).contains(part);
        });
    }

    // ── SAY, STEP, phase ──────────────────────────────────────────────────────

    @Test
    void aStoryPageWithSayStepAndAPhaseIsAcceptedAndNormalised() throws Exception {
        UUID image = UUID.randomUUID();
        ActivityCodec.Parsed parsed = parse(ActivityType.CONTENT, "{\"phase\":\"EXPLORE\",\"blocks\":[{\"type\":\"SAY\",\"text\":\"  Chào cậu!  \",\"mood\":\"WAVE\"},"
                + TEXT + ",{\"type\":\"SAY\",\"text\":\"Thử nhé\"},{\"type\":\"STEP\",\"text\":\"Bấm cờ xanh\",\"imageMediaId\":\"" + image + "\"}]}");
        JsonNode json = parsed.json();
        assertThat(json.get("phase").asText()).isEqualTo("EXPLORE");
        assertThat(json.at("/blocks/0/text").asText()).as("bỏ khoảng trắng hai đầu").isEqualTo("Chào cậu!");
        assertThat(json.at("/blocks/2/mood").asText()).as("vắng cảm xúc là HAPPY").isEqualTo("HAPPY");
        assertThat(json.at("/blocks/3/imageMediaId").asText()).isEqualTo(image.toString());
        // Ảnh của bước đi vào danh sách media của bài (để kiểm quyền và chặn xoá).
        assertThat(parsed.content().mediaRefs()).containsExactly(new ActivityContent.MediaRef(image, "IMAGE"));
        // Đọc lại JSON đã lưu cho ra đúng nội dung đó.
        assertThat(codec.read(ActivityType.CONTENT, json)).isEqualTo(parsed.content());
    }

    @Test
    void anOldContentPageIsStoredExactlyAsBefore() throws Exception {
        String old = "{\"blocks\":[" + TEXT + ",{\"type\":\"IMAGE\",\"mediaId\":\"" + UUID.randomUUID() + "\",\"alt\":\"mèo\"}]}";
        JsonNode stored = parse(ActivityType.CONTENT, old).json();
        assertThat(stored.has("phase")).as("không thêm khoá phase").isFalse();
        assertThat(stored).isEqualTo(mapper.readTree(old));
    }

    @Test
    void sayIsAtMost160CharactersAndStepAtMost300AndNeitherMayBeBlank() throws Exception {
        parse(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"" + "x".repeat(160) + "\"}]}");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"" + "x".repeat(161) + "\"}]}", "size must be between");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"  \"}]}", "must not be blank");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"a\"},{\"type\":\"STEP\",\"text\":\"" + "y".repeat(301) + "\"}]}", "size must be between");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"STEP\",\"text\":\"\"}]}", "must not be blank");
    }

    @Test
    void unknownMoodPhaseOrFieldIsRejectedAndAStepNeverComesBeforeTheFirstSay() {
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"a\",\"mood\":\"ANGRY\"}]}", "không đúng định dạng");
        assertInvalid(ActivityType.CONTENT, "{\"phase\":\"MIDDLE\",\"blocks\":[" + TEXT + "]}", "không đúng định dạng");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"a\",\"colour\":\"red\"}]}", "không đúng định dạng");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"STEP\",\"text\":\"b\"},{\"type\":\"SAY\",\"text\":\"a\"}]}", "STEP không được đứng trước");
    }

    @Test
    void sayAndStepBelongToContentPagesOnly() {
        assertInvalid(ActivityType.MCQ, "{\"prompt\":[{\"type\":\"SAY\",\"text\":\"a\"}],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}]}", "chỉ dùng trong trang CONTENT");
        assertInvalid(ActivityType.PASSAGE, "{\"blocks\":[{\"type\":\"STEP\",\"text\":\"a\"}],\"questions\":[{\"id\":\"q1\",\"kind\":\"TFNG\",\"prompt\":\"x\",\"answer\":\"TRUE\"}]}", "chỉ dùng trong trang CONTENT");
    }

    // ── guide (Bí kíp) ────────────────────────────────────────────────────────

    private static String jr(String guide) {
        return "{\"prompt\":" + PROMPT + ",\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1}" + (guide == null ? "" : ",\"guide\":" + guide) + "}";
    }

    @Test
    void aJrGuideIsAcceptedNormalisedAndCountsItsDemoAsAnImage() throws Exception {
        UUID demo = UUID.randomUUID();
        ActivityCodec.Parsed parsed = parse(ActivityType.BLOCK_JR, jr("{\"say\":\" Cần khối cờ \",\"blocks\":[\"onflag\",\"forward\"],\"demoMediaId\":\"" + demo + "\",\"hints\":[\"Kéo cờ ra\",\"Thêm khối đi\",\"Lặp lại\"]}"));
        JsonNode guide = parsed.json().get("guide");
        assertThat(guide.get("say").asText()).isEqualTo("Cần khối cờ");
        assertThat(guide.get("blocks")).hasSize(2);
        assertThat(guide.get("hints")).hasSize(3);
        assertThat(parsed.content().mediaRefs()).contains(new ActivityContent.MediaRef(demo, "IMAGE"));
        // Bí kíp tối giản: chỉ lời, danh sách vắng thành rỗng.
        JsonNode minimal = parse(ActivityType.BLOCK_JR, jr("{\"say\":\"Cố lên\"}")).json().get("guide");
        assertThat(minimal.get("blocks")).isEmpty();
        assertThat(minimal.get("hints")).isEmpty();
        assertThat(minimal.has("demoMediaId")).isFalse();
        // Không có Bí kíp: không có khoá guide.
        assertThat(parse(ActivityType.BLOCK_JR, jr(null)).json().has("guide")).isFalse();
    }

    @Test
    void aGuideBreakingTheLimitsOrTheBlockRulesOfItsTypeIsRejected() {
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"" + "x".repeat(161) + "\"}"), "guide.say");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"\"}"), "guide.say");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"a\",\"blocks\":[\"onflag\",\"forward\",\"back\",\"up\",\"down\",\"left\",\"right\"]}"), "guide.blocks");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"a\",\"hints\":[\"1\",\"2\",\"3\",\"4\"]}"), "guide.hints");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"a\",\"hints\":[\"" + "h".repeat(161) + "\"]}"), "guide.hints");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"a\",\"hints\":[\"  \"]}"), "guide.hints");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"a\",\"blocks\":[\"nokhoi\"]}"), "khối không hợp lệ");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"a\",\"blocks\":[\"onflag\",\"onflag\"]}"), "bị trùng");
        assertInvalid(ActivityType.BLOCK_JR, jr("{\"say\":\"a\",\"extra\":1}"), "không đúng định dạng");
    }

    @Test
    void stageGridAndAppGuidesFollowTheirOwnBlockNames() throws Exception {
        String stage = "{\"prompt\":" + PROMPT + ",\"rubric\":{\"requiredSprites\":[],\"requiredOpcodes\":[\"motion_movesteps\"],\"requiredEvents\":[],\"minBlocks\":1}";
        parse(ActivityType.BLOCK_STAGE, stage + ",\"guide\":{\"say\":\"Đi tới\",\"blocks\":[\"event_whenflagclicked\",\"motion_movesteps\"],\"hints\":[\"Kéo cờ\"]}}");
        assertInvalid(ActivityType.BLOCK_STAGE, stage + ",\"guide\":{\"say\":\"a\",\"blocks\":[\"MoveSteps\"]}}", "khối không hợp lệ");

        String grid = "{\"prompt\":" + PROMPT + ",\"rows\":[\">o*\"],\"allowedBlocks\":[\"FORWARD\",\"PICK\"],\"maxBlocks\":6,\"starBlocks\":3,"
                + "\"sampleSolution\":[{\"id\":\"a\",\"type\":\"FORWARD\"},{\"id\":\"b\",\"type\":\"PICK\"},{\"id\":\"c\",\"type\":\"FORWARD\"}]";
        ActivityCodec.Parsed parsed = parse(ActivityType.CODE_GRID, grid + ",\"guide\":{\"say\":\"Đi rồi nhặt\",\"blocks\":[\"FORWARD\",\"PICK\"]}}");
        assertThat(parsed.json().at("/guide/blocks")).hasSize(2);
        assertInvalid(ActivityType.CODE_GRID, grid + ",\"guide\":{\"say\":\"a\",\"blocks\":[\"FLY\"]}}", "khối không hợp lệ");

        String app = "{\"prompt\":" + PROMPT + ",\"design\":{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]},"
                + "\"blocks\":[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[]}],\"imageMediaIds\":[],\"audioMediaIds\":[],"
                + "\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":0}";
        parse(ActivityType.APP_BUILDER, app + ",\"guide\":{\"say\":\"Cần nút\",\"blocks\":[\"Button\",\"Button.Click\"]}}");
        assertInvalid(ActivityType.APP_BUILDER, app + ",\"guide\":{\"say\":\"a\",\"blocks\":[\"Rocket\"]}}", "khối không hợp lệ");
    }

    @Test
    void theGuideIsOnlyOnTheFourPracticeTypes() {
        assertInvalid(ActivityType.MCQ, "{\"prompt\":" + PROMPT + ",\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}],\"guide\":{\"say\":\"a\"}}", "không đúng định dạng");
        assertThat(List.of(ActivityType.BLOCK_JR, ActivityType.BLOCK_STAGE, ActivityType.APP_BUILDER, ActivityType.CODE_GRID)).hasSize(4);
    }
}
