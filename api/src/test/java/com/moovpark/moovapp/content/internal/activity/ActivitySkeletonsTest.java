package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ActivitySkeletonsTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode j(String text) throws Exception {
        return mapper.readTree(text);
    }

    @Test
    void onlyTextMayDifferBetweenTheBaseAndATranslation() throws Exception {
        String base = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Which?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Dog\",\"correct\":false}],\"multiple\":false,\"explanation\":\"x\"}";
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("Which?", "Cái nào?").replace("Cat", "Mèo").replace("Dog", "Chó").replace(",\"explanation\":\"x\"", "")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("\"correct\":true", "\"correct\":false").replace("\"text\":\"Dog\",\"correct\":false", "\"text\":\"Dog\",\"correct\":true")))).isFalse();
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("\"id\":\"b\"", "\"id\":\"z\"")))).isFalse();
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("\"multiple\":false", "\"multiple\":true")))).isFalse();
    }

    @Test
    void numbersCodeAndAnswersThatAreNotTextStayIdentical() throws Exception {
        String numeric = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"1+1\"}],\"answer\":2,\"tolerance\":0,\"unit\":\"cm\"}";
        assertThat(ActivitySkeletons.sameAs(j(numeric), j(numeric.replace("1+1", "Một cộng một").replace("\"unit\":\"cm\"", "\"unit\":\"xăng-ti-mét\"")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(numeric), j(numeric.replace("\"answer\":2", "\"answer\":3")))).isFalse();
        String code = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Print\"}],\"language\":\"PYTHON\",\"starterCode\":\"\",\"timeLimitSeconds\":2,\"tests\":[{\"id\":\"t1\",\"input\":\"1\",\"expected\":\"1\",\"hidden\":false}],\"sampleSolution\":\"print(input())\"}";
        assertThat(ActivitySkeletons.sameAs(j(code), j(code.replace("Print", "In ra")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(code), j(code.replace("\"expected\":\"1\"", "\"expected\":\"một\"")))).as("test là mã, không dịch").isFalse();
        String fill = "{\"text\":\"The {{1}}\",\"blanks\":[{\"answers\":[\"cat\"],\"caseSensitive\":false}]}";
        assertThat(ActivitySkeletons.sameAs(j(fill), j("{\"text\":\"Con {{1}}\",\"blanks\":[{\"answers\":[\"mèo\",\"con mèo\"],\"caseSensitive\":false}]}"))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(fill), j("{\"text\":\"Con {{1}}\",\"blanks\":[{\"answers\":[\"mèo\"],\"caseSensitive\":true}]}"))).isFalse();
    }

    /** Nhóm 13: lời SAY, STEP và chữ của Bí kíp dịch được; mood, phase, tên khối của Bí kíp, ảnh và media thì không. */
    @Test
    void storyAndGuideTextsMayDifferButMoodPhaseBlocksAndMediaMayNot() throws Exception {
        String page = "{\"phase\":\"OPEN\",\"blocks\":[{\"type\":\"SAY\",\"text\":\"Chào cậu\",\"mood\":\"WAVE\"},{\"type\":\"STEP\",\"text\":\"Bấm cờ\",\"imageMediaId\":\"11111111-1111-1111-1111-111111111111\"}]}";
        assertThat(ActivitySkeletons.sameAs(j(page), j(page.replace("Chào cậu", "Hello").replace("Bấm cờ", "Press the flag")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(page), j(page.replace("WAVE", "PROUD")))).isFalse();
        assertThat(ActivitySkeletons.sameAs(j(page), j(page.replace("OPEN", "CLOSE")))).isFalse();
        assertThat(ActivitySkeletons.sameAs(j(page), j(page.replace("11111111", "22222222")))).isFalse();
        String jr = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm\"}],\"rubric\":{\"minBlocks\":1},\"guide\":{\"say\":\"Cần cờ\",\"blocks\":[\"onflag\"],\"hints\":[\"Kéo cờ\",\"Thêm khối\"]}}";
        assertThat(ActivitySkeletons.sameAs(j(jr), j(jr.replace("Cần cờ", "Need flag").replace("Kéo cờ", "Drag").replace("Thêm khối", "Add")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(jr), j(jr.replace("\"onflag\"", "\"forward\"")))).as("tên khối là mã máy").isFalse();
        assertThat(ActivitySkeletons.sameAs(j(jr), j(jr.replace(",\"Thêm khối\"", "")))).as("số gợi ý phải giữ").isFalse();
    }

    @Test
    void anAppStarterMayChangeItsComponentTextsAndTextBlocksButNotColorsIdsOrBlocks() throws Exception {
        String app = "{\"prompt\":[],\"design\":{\"components\":[{\"id\":\"Btn\",\"type\":\"Button\",\"props\":{\"Text\":\"Bấm\",\"Hint\":\"Gõ\",\"BackgroundColor\":\"#fff\"}}]},"
                + "\"blocks\":[{\"type\":\"text\",\"value\":\"Chào\"},{\"type\":\"num\",\"value\":1}],\"rubric\":{\"minBlocks\":2}}";
        assertThat(ActivitySkeletons.sameAs(j(app), j(app.replace("Bấm", "Tap").replace("Gõ", "Type").replace("Chào", "Hello")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(app), j(app.replace("#fff", "#000")))).as("màu giữ nguyên").isFalse();
        assertThat(ActivitySkeletons.sameAs(j(app), j(app.replace("\"id\":\"Btn\"", "\"id\":\"Btn2\"")))).isFalse();
        assertThat(ActivitySkeletons.sameAs(j(app), j(app.replace("\"value\":1", "\"value\":2")))).as("số trong khối giữ nguyên").isFalse();
    }

    /** Cài đặt AI chấm viết là của giáo viên: bản AI dịch không mang theo vẫn cùng khung, chữ đề bài thì dịch được. */
    @Test
    void theTeachersAiGuideIsNotPartOfTheShape() throws Exception {
        String writing = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Write.\"}],\"maxWords\":50,\"aiGuide\":{\"rubric\":\"CAMBRIDGE_A2_KEY\",\"taskType\":\"EMAIL\"}}";
        String translated = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Viết.\"}],\"maxWords\":50}";
        assertThat(ActivitySkeletons.sameAs(j(writing), j(translated))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(writing), j(translated.replace("50", "60")))).isFalse();
    }
}
