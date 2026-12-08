package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** B28: kiểm chặt dự án Xưởng App, chuẩn hoá, rubric tất định, và loại bài APP_BUILDER qua codec và bộ chấm. */
class AppProjectsTest {

    private static final String IMG = "11111111-1111-1111-1111-111111111111";
    private static final String SND = "22222222-2222-2222-2222-222222222222";
    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());
    private final ActivityScorer scorer = new ActivityScorer(mapper);

    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}},"
            + "{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":null,\"props\":{\"Text\":\"0\",\"FontSize\":24,\"TextColor\":\"#FF0000\"}},"
            + "{\"id\":\"Row1\",\"type\":\"HorizontalArrangement\",\"parent\":null,\"props\":{}},"
            + "{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":\"Row1\",\"props\":{\"Picture\":\"" + IMG + "\"}},"
            + "{\"id\":\"Sound1\",\"type\":\"Sound\",\"parent\":null,\"props\":{\"Source\":\"" + SND + "\"}},"
            + "{\"id\":\"Timer1\",\"type\":\"Timer\",\"parent\":null,\"props\":{\"Interval\":1000,\"Enabled\":true}}]}";
    private static final String BLOCKS = "[{\"type\":\"declare\",\"name\":\"score\",\"value\":{\"type\":\"num\",\"value\":0}},"
            + "{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":["
            + "{\"type\":\"set_var\",\"name\":\"score\",\"value\":{\"type\":\"math\",\"op\":\"+\",\"a\":{\"type\":\"get_var\",\"name\":\"score\"},\"b\":{\"type\":\"num\",\"value\":1}}},"
            + "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"join\",\"parts\":[{\"type\":\"text\",\"value\":\"Điểm \"},{\"type\":\"get_var\",\"name\":\"score\"}]}},"
            + "{\"type\":\"call\",\"component\":\"Sound1\",\"method\":\"Play\"},"
            + "{\"type\":\"if\",\"cond\":{\"type\":\"compare\",\"op\":\">\",\"a\":{\"type\":\"get_var\",\"name\":\"score\"},\"b\":{\"type\":\"num\",\"value\":9}},\"then\":[{\"type\":\"set_prop\",\"component\":\"Button1\",\"prop\":\"Enabled\",\"value\":{\"type\":\"bool\",\"value\":false}}]}]},"
            + "{\"type\":\"event\",\"component\":\"Timer1\",\"event\":\"Tick\",\"body\":[]}]";

    private AppProjects.Checked check(String design, String blocks) throws Exception {
        return AppProjects.check(mapper.readTree(design), mapper.readTree(blocks), Set.of(IMG), Set.of(SND));
    }

    private void assertInvalid(String design, String blocks, String part) {
        assertThatThrownBy(() -> check(design, blocks)).isInstanceOf(AppProjects.Invalid.class).hasMessageContaining(part);
    }

    @Test
    void aWellFormedProjectIsAcceptedAndNormalised() throws Exception {
        AppProjects.Checked project = check(DESIGN, BLOCKS);
        assertThat(project.componentTypes()).containsExactlyInAnyOrder("Button", "Label", "HorizontalArrangement", "Image", "Sound", "Timer");
        assertThat(project.events()).containsExactlyInAnyOrder("Button.Click", "Timer.Tick");
        assertThat(project.blockCount()).isGreaterThan(10);
        // Màu về chữ thường; không giữ trường lạ.
        assertThat(project.design().at("/components/1/props/TextColor").asText()).isEqualTo("#ff0000");
        JsonNode extra = mapper.readTree(BLOCKS.replace("\"type\":\"call\"", "\"type\":\"call\",\"evil\":\"x\""));
        assertThat(AppProjects.check(mapper.readTree(DESIGN), extra, Set.of(IMG), Set.of(SND)).blocks().toString()).doesNotContain("evil");
    }

    private static final String TWO_SCREENS = "{\"screens\":[\"Screen1\",\"Screen2\"],\"components\":["
            + "{\"id\":\"Button1\",\"type\":\"Button\",\"screen\":\"Screen1\",\"parent\":null,\"props\":{}},"
            + "{\"id\":\"Label1\",\"type\":\"Label\",\"screen\":\"Screen2\",\"parent\":null,\"props\":{}},"
            + "{\"id\":\"Row2\",\"type\":\"HorizontalArrangement\",\"screen\":\"Screen2\",\"parent\":null,\"props\":{}}]}";
    private static final String OPEN_BLOCKS = "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"open_screen\",\"screen\":\"Screen2\"}]},"
            + "{\"type\":\"event\",\"component\":\"Screen2\",\"event\":\"Initialize\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"Chào\"}},{\"type\":\"close_screen\"}]}]";

    @Test
    void anOldProjectWithoutScreensIsOneScreenAndGainsTheFields() throws Exception {
        AppProjects.Checked project = check(DESIGN, BLOCKS);
        assertThat(project.design().get("screens").toString()).isEqualTo("[\"Screen1\"]");
        assertThat(project.design().at("/components/0/screen").asText()).isEqualTo("Screen1");
        // Screen không tính vào rubric dù có nhiều màn hình.
        assertThat(project.componentTypes()).doesNotContain("Screen");
    }

    @Test
    void severalScreensAreCheckedAndNormalised() throws Exception {
        AppProjects.Checked project = check(TWO_SCREENS, OPEN_BLOCKS);
        assertThat(project.design().get("screens").toString()).isEqualTo("[\"Screen1\",\"Screen2\"]");
        assertThat(project.design().at("/components/1/screen").asText()).isEqualTo("Screen2");
        assertThat(project.events()).contains("Button.Click", "Screen.Initialize");
        assertThat(project.blocks().at("/0/body/0/screen").asText()).isEqualTo("Screen2");
        assertThat(project.blocks().at("/1/body/1/type").asText()).isEqualTo("close_screen");
    }

    @Test
    void screenRulesAreEnforced() {
        String blocks = "[]";
        assertInvalid("{\"screens\":[],\"components\":[]}", blocks, "design.screens");
        assertInvalid("{\"screens\":[\"Screen2\"],\"components\":[]}", blocks, "màn hình đầu tiên");
        assertInvalid("{\"screens\":[\"Screen1\",\"Screen1\"],\"components\":[]}", blocks, "trùng tên");
        assertInvalid("{\"screens\":[\"Screen1\",\"Home\"],\"components\":[]}", blocks, "tên màn hình");
        assertInvalid("{\"screens\":[\"Screen1\",\"Screen2\",\"Screen3\",\"Screen4\",\"Screen5\",\"Screen6\"],\"components\":[]}", blocks, "design.screens");
        // Thành phần ở màn không có, và tên thành phần giống tên màn hình (kể cả màn chưa có).
        assertInvalid(TWO_SCREENS.replace("\"screen\":\"Screen2\",\"parent\":null,\"props\":{}},{\"id\":\"Row2\"", "\"screen\":\"Screen7\",\"parent\":null,\"props\":{}},{\"id\":\"Row2\""), blocks, "màn hình không có");
        assertInvalid(TWO_SCREENS.replace("Label1", "Screen2"), blocks, "trùng tên");
        // Con phải cùng màn với khối xếp chứa nó (Img1 khai SAU Row2 nên lỗi là "khác màn", không phải "chưa khai").
        String child = TWO_SCREENS.substring(0, TWO_SCREENS.length() - 2) + ",{\"id\":\"Img1\",\"type\":\"Image\",\"screen\":\"Screen1\",\"parent\":\"Row2\",\"props\":{}}]}";
        assertInvalid(child, blocks, "cùng màn hình");
    }

    @Test
    void aComponentMayUseAScreenNameThatDoesNotExistSoOldProjectsKeepWorking() throws Exception {
        // Dự án cũ có thể đã có thành phần tên Screen3: vẫn hợp lệ khi chưa có màn Screen3.
        AppProjects.Checked project = check(TWO_SCREENS.replace("Label1", "Screen3"), "[]");
        assertThat(project.design().at("/components/1/id").asText()).isEqualTo("Screen3");
    }

    @Test
    void openScreenAndScreenEventsMustPointAtRealScreens() {
        assertInvalid(TWO_SCREENS, OPEN_BLOCKS.replace("\"screen\":\"Screen2\"}", "\"screen\":\"Screen3\"}"), "màn hình không có");
        // Màn 3 không khai nên sự kiện của nó không có.
        assertInvalid(TWO_SCREENS, OPEN_BLOCKS.replace("\"component\":\"Screen2\"", "\"component\":\"Screen3\""), "sự kiện không có");
        // Mỗi màn có trình xử lý Initialize riêng, nhưng không hai cái cho cùng một màn.
        String twice = OPEN_BLOCKS.substring(0, OPEN_BLOCKS.length() - 1) + ",{\"type\":\"event\",\"component\":\"Screen2\",\"event\":\"Initialize\",\"body\":[]}]";
        assertInvalid(TWO_SCREENS, twice, "hai trình xử lý");
    }

    @Test
    void theDesignIsChecked() {
        assertInvalid("{}", "[]", "components");
        assertInvalid("{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\"},{\"id\":\"Button1\",\"type\":\"Label\"}]}", "[]", "trùng");
        assertInvalid("{\"components\":[{\"id\":\"1bad\",\"type\":\"Button\"}]}", "[]", "tên thành phần");
        assertInvalid("{\"components\":[{\"id\":\"Screen1\",\"type\":\"Button\"}]}", "[]", "trùng tên");
        assertInvalid("{\"components\":[{\"id\":\"X\",\"type\":\"WebViewer\"}]}", "[]", "loại thành phần");
        assertInvalid("{\"components\":[{\"id\":\"L1\",\"type\":\"Label\",\"parent\":\"Nope\"}]}", "[]", "đã khai trước");
        assertInvalid("{\"components\":[{\"id\":\"B1\",\"type\":\"Button\"},{\"id\":\"L1\",\"type\":\"Label\",\"parent\":\"B1\"}]}", "[]", "đã khai trước");
        assertInvalid("{\"components\":[{\"id\":\"R1\",\"type\":\"VerticalArrangement\"},{\"id\":\"T1\",\"type\":\"Timer\",\"parent\":\"R1\"}]}", "[]", "thành phần ẩn");
        assertInvalid("{\"components\":[{\"id\":\"B1\",\"type\":\"Button\",\"props\":{\"Src\":\"x\"}}]}", "[]", "không có thuộc tính");
        assertInvalid("{\"components\":[{\"id\":\"B1\",\"type\":\"Button\",\"props\":{\"Text\":5}}]}", "[]", "chữ");
        assertInvalid("{\"components\":[{\"id\":\"L1\",\"type\":\"Label\",\"props\":{\"FontSize\":200}}]}", "[]", "từ 8 đến 48");
        assertInvalid("{\"components\":[{\"id\":\"L1\",\"type\":\"Label\",\"props\":{\"TextColor\":\"red\"}}]}", "[]", "#rrggbb");
        assertInvalid("{\"components\":[{\"id\":\"I1\",\"type\":\"Image\",\"props\":{\"Picture\":\"33333333-3333-3333-3333-333333333333\"}}]}", "[]", "có sẵn của bài");
        assertInvalid("{\"components\":[{\"id\":\"S1\",\"type\":\"Sound\",\"props\":{\"Source\":\"" + IMG + "\"}}]}", "[]", "âm thanh");
        assertInvalid("{\"components\":[{\"id\":\"T1\",\"type\":\"Timer\",\"props\":{\"Interval\":10}}]}", "[]", "từ 100");
    }

    @Test
    void theBlocksAreChecked() {
        String design = DESIGN;
        assertInvalid(design, "[{\"type\":\"alert\"}]", "khai báo biến hay trình xử lý");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Hover\",\"body\":[]}]", "sự kiện không có");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Nope\",\"event\":\"Click\",\"body\":[]}]", "sự kiện không có");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[]},{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[]}]", "hai trình xử lý");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"http_get\",\"url\":\"https://evil\"}]}]", "loại lệnh không có");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"eval\",\"code\":\"1\"}]}]", "loại lệnh không có");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Image1\",\"prop\":\"Width\",\"value\":{\"type\":\"num\",\"value\":5}}]}]", "không đặt được");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"call\",\"component\":\"Button1\",\"method\":\"Play\"}]}]", "phương thức không có");
        assertInvalid(design, "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"set_var\",\"name\":\"ghost\",\"value\":{\"type\":\"num\",\"value\":1}}]}]", "chưa khai báo");
        assertInvalid(design, "[{\"type\":\"declare\",\"name\":\"a\",\"value\":{\"type\":\"num\",\"value\":1}},{\"type\":\"declare\",\"name\":\"a\",\"value\":{\"type\":\"num\",\"value\":2}}]", "trùng tên");
        assertInvalid(design, "[{\"type\":\"declare\",\"name\":\"a\",\"value\":{\"type\":\"math\",\"op\":\"**\",\"a\":{\"type\":\"num\",\"value\":1},\"b\":{\"type\":\"num\",\"value\":2}}}]", "phép tính");
        assertInvalid(design, "[{\"type\":\"declare\",\"name\":\"a\",\"value\":{\"type\":\"num\",\"value\":1e30}}]", "số không hợp lệ");
        assertInvalid(design, "[{\"type\":\"declare\",\"name\":\"a\",\"value\":{\"type\":\"text\",\"value\":\"" + "x".repeat(501) + "\"}}]", "tối đa");
    }

    @Test
    void textWithControlCharactersOrLoneSurrogatesIsRefusedInsteadOfFailingInTheDatabase() {
        assertInvalid("{\"components\":[{\"id\":\"B1\",\"type\":\"Button\",\"props\":{\"Text\":\"a\\u0000b\"}}]}", "[]", "ký tự điều khiển");
        assertInvalid("{\"components\":[{\"id\":\"B1\",\"type\":\"Button\",\"props\":{\"Text\":\"x\\ud800\"}}]}", "[]", "ký tự điều khiển");
        assertInvalid(DESIGN, "[{\"type\":\"declare\",\"name\":\"a\",\"value\":{\"type\":\"text\",\"value\":\"\\u0007\"}}]", "ký tự điều khiển");
        assertThat(AppProjects.hasBadChars("Xin chào\n\tem 😀")).isFalse();
    }

    @Test
    void theSizeLimitsHold() throws Exception {
        StringBuilder components = new StringBuilder("{\"components\":[");
        for (int i = 0; i < 101; i++) {
            components.append(i > 0 ? "," : "").append("{\"id\":\"L").append(i).append("\",\"type\":\"Label\"}");
        }
        assertInvalid(components + "]}", "[]", "quá 100 thành phần");
        StringBuilder many = new StringBuilder("[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[");
        for (int i = 0; i < 260; i++) {
            many.append(i > 0 ? "," : "").append("{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"a\"}}");
        }
        assertInvalid(DESIGN, many + "]}]", "quá 500 khối");
        // Lồng quá sâu.
        String deep = "{\"type\":\"num\",\"value\":1}";
        for (int i = 0; i < 30; i++) {
            deep = "{\"type\":\"not\",\"a\":" + deep + "}";
        }
        assertInvalid(DESIGN, "[{\"type\":\"declare\",\"name\":\"a\",\"value\":" + deep + "}]", "quá sâu");
    }

    @Test
    void theRubricIsCheckedDeterministically() throws Exception {
        AppProjects.Checked project = check(DESIGN, BLOCKS);
        List<AppProjects.RubricCheck> checks = AppProjects.rubric(project, List.of("Button", "TextBox"), List.of("Button.Click", "Timer.Tick", "ShakeSensor.Shaking"), 5);
        assertThat(checks).extracting(AppProjects.RubricCheck::ok).containsExactly(true, false, true, true, false, true);
        assertThat(AppProjects.rubric(project, List.of(), List.of(), 0)).isEmpty();
    }

    @Test
    void anAppBuilderActivityGoesThroughTheCodecAndTheScorer() throws Exception {
        String content = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app đếm số.\"}],\"design\":" + DESIGN + ",\"blocks\":[],\"rubric\":{\"requiredComponents\":[\"Button\",\"Label\"],"
                + "\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":4},\"imageMediaIds\":[\"" + IMG + "\"],\"audioMediaIds\":[\"" + SND + "\"],\"explanation\":\"gợi ý\"}";
        ActivityContent parsed = codec.parse(ActivityType.APP_BUILDER, mapper.readTree(content)).content();
        assertThat(parsed).isInstanceOf(ActivityContent.AppBuilder.class);
        ActivityScorer.Result full = scorer.score(parsed, mapper.readTree("{\"design\":" + DESIGN + ",\"blocks\":" + BLOCKS + "}"), (p, i) -> p + i);
        assertThat(full.fraction()).isEqualTo(1);
        assertThat(full.feedback().get("checks")).hasSize(4);
        // Dự án trống: thiếu sự kiện và khối.
        ActivityScorer.Result part = scorer.score(parsed, mapper.readTree("{\"design\":" + DESIGN + ",\"blocks\":[]}"), (p, i) -> p + i);
        assertThat(part.fraction()).isEqualTo(0.5);
        // Dự án sai luật là 400, không phải điểm 0.
        assertThatThrownBy(() -> scorer.score(parsed, mapper.readTree("{\"design\":{\"components\":[{\"id\":\"X\",\"type\":\"WebViewer\"}]},\"blocks\":[]}"), (p, i) -> p + i)).isInstanceOf(ApiException.class);
    }

    @Test
    void theTemplateAndTheRubricAreValidatedWhenSaved() throws Exception {
        String bad = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"x\"}],\"design\":{\"components\":[]},\"blocks\":[],\"rubric\":{\"requiredComponents\":[\"Spaceship\"],\"requiredEvents\":[],\"minBlocks\":0}}";
        assertThatThrownBy(() -> codec.parse(ActivityType.APP_BUILDER, mapper.readTree(bad))).isInstanceOf(ApiException.class).hasMessageContaining("loại thành phần");
        String badEvent = bad.replace("\"Spaceship\"", "\"Button\"").replace("\"requiredEvents\":[]", "\"requiredEvents\":[\"Button.Hover\"]");
        assertThatThrownBy(() -> codec.parse(ActivityType.APP_BUILDER, mapper.readTree(badEvent))).isInstanceOf(ApiException.class).hasMessageContaining("sự kiện");
        String badMedia = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"x\"}],\"design\":{\"components\":[{\"id\":\"I1\",\"type\":\"Image\",\"props\":{\"Picture\":\"" + IMG + "\"}}]},\"blocks\":[],"
                + "\"rubric\":{\"requiredComponents\":[],\"requiredEvents\":[],\"minBlocks\":0}}";
        assertThatThrownBy(() -> codec.parse(ActivityType.APP_BUILDER, mapper.readTree(badMedia))).isInstanceOf(ApiException.class).hasMessageContaining("có sẵn của bài");
    }
}
