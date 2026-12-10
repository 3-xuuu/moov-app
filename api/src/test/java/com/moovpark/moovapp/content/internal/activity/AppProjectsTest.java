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

    private static final String A2_DESIGN = "{\"components\":["
            + "{\"id\":\"Slider1\",\"type\":\"Slider\",\"parent\":null,\"props\":{\"Min\":0,\"Max\":10,\"Value\":5}},"
            + "{\"id\":\"Check1\",\"type\":\"CheckBox\",\"parent\":null,\"props\":{\"Text\":\"Nhớ\",\"Checked\":true}},"
            + "{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":null,\"props\":{}},"
            + "{\"id\":\"Notifier1\",\"type\":\"Notifier\",\"parent\":null,\"props\":{}},"
            + "{\"id\":\"Speech1\",\"type\":\"TextToSpeech\",\"parent\":null,\"props\":{}}]}";

    private static String event(String component, String event, String body) {
        return "{\"type\":\"event\",\"component\":\"" + component + "\",\"event\":\"" + event + "\",\"body\":[" + body + "]}";
    }

    private static final String NUM1 = "{\"type\":\"num\",\"value\":1}";
    private static final String TXT = "{\"type\":\"text\",\"value\":\"xin chào\"}";

    @Test
    void newComponentsAndTheirEventsAndMethodsAreAccepted() throws Exception {
        String blocks = "[" + event("Slider1", "ValueChanged", "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"get_prop\",\"component\":\"Slider1\",\"prop\":\"Value\"}}") + ","
                + event("Check1", "Changed", "{\"type\":\"call\",\"component\":\"Speech1\",\"method\":\"Speak\",\"args\":[" + TXT + "]},{\"type\":\"call\",\"component\":\"Speech1\",\"method\":\"Stop\"}") + ","
                + event("Notifier1", "AfterChoosing", "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"get_prop\",\"component\":\"Notifier1\",\"prop\":\"Choice\"}}") + ","
                + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Notifier1\",\"method\":\"ShowAlert\",\"args\":[" + TXT + "]},"
                + "{\"type\":\"call\",\"component\":\"Notifier1\",\"method\":\"ShowChooseDialog\",\"args\":[" + TXT + "," + TXT + "," + TXT + "]}") + "]";
        AppProjects.Checked project = check(A2_DESIGN, blocks);
        assertThat(project.componentTypes()).containsExactlyInAnyOrder("Slider", "CheckBox", "Label", "Notifier", "TextToSpeech");
        assertThat(project.events()).contains("Slider.ValueChanged", "CheckBox.Changed", "Notifier.AfterChoosing");
        assertThat(project.blocks().at("/3/body/1/args").size()).isEqualTo(3);
        // Lệnh không đối số giữ hình dạng cũ (không có trường args).
        assertThat(project.blocks().at("/1/body/1").has("args")).isFalse();
    }

    @Test
    void callArgumentsMustMatchTheMethodExactly() {
        String call = "{\"type\":\"call\",\"component\":\"Speech1\",\"method\":\"Speak\"%s}";
        assertInvalid(A2_DESIGN, "[" + event("Screen1", "Initialize", call.formatted("")) + "]", "cần 1 đối số");
        assertInvalid(A2_DESIGN, "[" + event("Screen1", "Initialize", call.formatted(",\"args\":[" + TXT + "," + TXT + "]")) + "]", "cần 1 đối số");
        assertInvalid(A2_DESIGN, "[" + event("Screen1", "Initialize", call.formatted(",\"args\":\"x\"")) + "]", "cần 1 đối số");
        assertInvalid(A2_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Speech1\",\"method\":\"Stop\",\"args\":[" + TXT + "]}") + "]", "cần 0 đối số");
        assertInvalid(A2_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Notifier1\",\"method\":\"ShowAlert\",\"args\":[{\"type\":\"get_var\",\"name\":\"ghost\"}]}") + "]", "chưa khai báo");
        // Đặt Notifier.Choice khi chạy là không được; thành phần ẩn của loại mới chỉ ở gốc.
        assertInvalid(A2_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"set_prop\",\"component\":\"Notifier1\",\"prop\":\"Choice\",\"value\":" + TXT + "}") + "]", "không đặt được");
        assertInvalid("{\"components\":[{\"id\":\"R1\",\"type\":\"VerticalArrangement\"},{\"id\":\"N1\",\"type\":\"Notifier\",\"parent\":\"R1\"}]}", "[]", "thành phần ẩn");
        // Choice chỉ có khi chạy: không lưu được trong thiết kế (chữ trong đó sẽ lọt qua phép quét liên hệ khi xuất bản).
        assertInvalid("{\"components\":[{\"id\":\"N1\",\"type\":\"Notifier\",\"props\":{\"Choice\":\"gọi 0901234567\"}}]}", "[]", "chỉ có khi chạy");
        assertInvalid("{\"components\":[{\"id\":\"S1\",\"type\":\"Slider\",\"props\":{\"Value\":5000}}]}", "[]", "từ -1000");
    }

    @Test
    void tinyDbStoresWithMethodsAndReadsWithAValueBlock() throws Exception {
        String design = "{\"components\":[{\"id\":\"Label1\",\"type\":\"Label\"},{\"id\":\"DB1\",\"type\":\"TinyDB\"}]}";
        String get = "{\"type\":\"db_get\",\"component\":\"DB1\",\"tag\":" + TXT + ",\"fallback\":{\"type\":\"num\",\"value\":0}}";
        String blocks = "[" + event("Screen1", "Initialize",
                "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":" + get + "},"
                        + "{\"type\":\"call\",\"component\":\"DB1\",\"method\":\"StoreValue\",\"args\":[" + TXT + "," + TXT + "]},"
                        + "{\"type\":\"call\",\"component\":\"DB1\",\"method\":\"ClearTag\",\"args\":[" + TXT + "]},"
                        + "{\"type\":\"call\",\"component\":\"DB1\",\"method\":\"ClearAll\"}") + "]";
        AppProjects.Checked project = check(design, blocks);
        assertThat(project.componentTypes()).contains("TinyDB");
        assertThat(project.blocks().at("/0/body/0/value/type").asText()).isEqualTo("db_get");
        assertThat(project.blocks().at("/0/body/1/args").size()).isEqualTo(2);
        // Đọc dữ liệu phải trỏ vào một TinyDB có thật; thiếu tag hay giá trị mặc định là sai; StoreValue cần đúng 2 đối số; TinyDB là thành phần ẩn, chỉ ở gốc.
        assertInvalid(design, "[" + event("Screen1", "Initialize", "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":" + get.replace("DB1", "Label1") + "}") + "]", "TinyDB");
        assertInvalid(design, "[" + event("Screen1", "Initialize", "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"db_get\",\"component\":\"DB1\",\"tag\":" + TXT + "}}") + "]", "");
        assertInvalid(design, "[" + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"DB1\",\"method\":\"StoreValue\",\"args\":[" + TXT + "]}") + "]", "cần 2 đối số");
        assertInvalid("{\"components\":[{\"id\":\"R1\",\"type\":\"VerticalArrangement\"},{\"id\":\"DB1\",\"type\":\"TinyDB\",\"parent\":\"R1\"}]}", "[]", "thành phần ẩn");
    }

    private static final String SENSOR_DESIGN = "{\"components\":[{\"id\":\"Label1\",\"type\":\"Label\"},{\"id\":\"Accel1\",\"type\":\"AccelerometerSensor\"},"
            + "{\"id\":\"Orient1\",\"type\":\"OrientationSensor\"},{\"id\":\"Steps1\",\"type\":\"Pedometer\"},{\"id\":\"Gps1\",\"type\":\"LocationSensor\"},"
            + "{\"id\":\"Scan1\",\"type\":\"BarcodeScanner\"},{\"id\":\"Voice1\",\"type\":\"SpeechRecognizer\"}]}";

    private static String show(String component, String prop) {
        return "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"get_prop\",\"component\":\"" + component + "\",\"prop\":\"" + prop + "\"}}";
    }

    @Test
    void sensorsAreHiddenReadOnlyAtRuntimeAndListedAsSensors() throws Exception {
        String blocks = "[" + event("Accel1", "AccelerationChanged", show("Accel1", "XAccel")) + "," + event("Orient1", "OrientationChanged", show("Orient1", "Pitch")) + ","
                + event("Gps1", "LocationChanged", show("Gps1", "Latitude")) + "," + event("Scan1", "AfterScan", show("Scan1", "Result")) + ","
                + event("Voice1", "AfterGettingText", show("Voice1", "Result")) + ","
                + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Steps1\",\"method\":\"Start\"},{\"type\":\"call\",\"component\":\"Scan1\",\"method\":\"DoScan\"},"
                + "{\"type\":\"call\",\"component\":\"Voice1\",\"method\":\"GetText\"}," + show("Steps1", "SimpleSteps")) + "]";
        AppProjects.Checked project = check(SENSOR_DESIGN, blocks);
        assertThat(project.componentTypes()).containsAll(AppProjects.SENSORS);
        assertThat(project.events()).contains("AccelerometerSensor.AccelerationChanged", "BarcodeScanner.AfterScan", "SpeechRecognizer.AfterGettingText");
        // Giá trị cảm biến chỉ đọc: không đặt được, không lưu trong thiết kế (chữ quét hay nói ra có thể là tên, số điện thoại); cảm biến là thành phần ẩn, chỉ ở gốc.
        assertInvalid(SENSOR_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"set_prop\",\"component\":\"Scan1\",\"prop\":\"Result\",\"value\":" + TXT + "}") + "]", "không đặt được");
        assertInvalid("{\"components\":[{\"id\":\"Scan1\",\"type\":\"BarcodeScanner\",\"props\":{\"Result\":\"gọi 0901234567\"}}]}", "[]", "chỉ có khi chạy");
        assertInvalid("{\"components\":[{\"id\":\"R1\",\"type\":\"VerticalArrangement\"},{\"id\":\"G1\",\"type\":\"LocationSensor\",\"parent\":\"R1\"}]}", "[]", "thành phần ẩn");
        // Phương thức đúng số đối số; sự kiện không có thì từ chối.
        assertInvalid(SENSOR_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Scan1\",\"method\":\"DoScan\",\"args\":[" + TXT + "]}") + "]", "");
        assertInvalid(SENSOR_DESIGN, "[" + event("Steps1", "Tick", show("Steps1", "SimpleSteps")) + "]", "");
    }

    private static final String TRANSLATOR_DESIGN = "{\"components\":[{\"id\":\"Label1\",\"type\":\"Label\"},{\"id\":\"Tr1\",\"type\":\"Translator\"}]}";

    @Test
    void theTranslatorIsAHiddenRuntimeOnlyComponentWithTwoArgumentsAndIsNotASensor() throws Exception {
        String blocks = "[" + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Tr1\",\"method\":\"Translate\",\"args\":[" + TXT + ",{\"type\":\"text\",\"value\":\"en\"}]}") + ","
                + event("Tr1", "AfterTranslate", show("Tr1", "Result")) + "]";
        AppProjects.Checked project = check(TRANSLATOR_DESIGN, blocks);
        assertThat(project.componentTypes()).contains("Translator");
        assertThat(project.events()).contains("Translator.AfterTranslate");
        // Không cần phụ huynh bật cảm biến: nó không chạm cảm biến nào (phụ huynh cho dùng AI thì api kiểm mỗi lượt).
        assertThat(AppProjects.SENSORS).doesNotContain("Translator");
        // Kết quả chỉ có khi chạy: không đặt được, không lưu trong thiết kế (chữ dịch có thể mang liên hệ).
        assertInvalid(TRANSLATOR_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"set_prop\",\"component\":\"Tr1\",\"prop\":\"Result\",\"value\":" + TXT + "}") + "]", "không đặt được");
        assertInvalid("{\"components\":[{\"id\":\"Tr1\",\"type\":\"Translator\",\"props\":{\"Result\":\"gọi 0901234567\"}}]}", "[]", "chỉ có khi chạy");
        assertInvalid("{\"components\":[{\"id\":\"R1\",\"type\":\"VerticalArrangement\"},{\"id\":\"Tr1\",\"type\":\"Translator\",\"parent\":\"R1\"}]}", "[]", "thành phần ẩn");
        // Đúng hai đối số; không có sự kiện nào khác.
        assertInvalid(TRANSLATOR_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Tr1\",\"method\":\"Translate\",\"args\":[" + TXT + "]}") + "]", "");
        assertInvalid(TRANSLATOR_DESIGN, "[" + event("Tr1", "Tick", show("Tr1", "Result")) + "]", "");
        assertInvalid(TRANSLATOR_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"call\",\"component\":\"Tr1\",\"method\":\"Speak\",\"args\":[" + TXT + "]}") + "]", "");
    }

    private static final String GAME_DESIGN = "{\"components\":[{\"id\":\"Label1\",\"type\":\"Label\"},{\"id\":\"Canvas1\",\"type\":\"Canvas\",\"props\":{\"Width\":280,\"Height\":300,\"BackgroundColor\":\"#ffffff\"}},"
            + "{\"id\":\"Ball1\",\"type\":\"Ball\",\"parent\":\"Canvas1\",\"props\":{\"X\":10,\"Y\":20,\"Speed\":120,\"Heading\":45,\"Radius\":10}},"
            + "{\"id\":\"Sprite1\",\"type\":\"ImageSprite\",\"parent\":\"Canvas1\"}]}";

    @Test
    void canvasAndSpritesAreCheckedWithEventsMethodsAndHierarchy() throws Exception {
        String blocks = "[" + event("Canvas1", "Touched", "{\"type\":\"call\",\"component\":\"Canvas1\",\"method\":\"DrawCircle\",\"args\":[{\"type\":\"get_prop\",\"component\":\"Canvas1\",\"prop\":\"TouchedX\"},"
                + "{\"type\":\"get_prop\",\"component\":\"Canvas1\",\"prop\":\"TouchedY\"},{\"type\":\"num\",\"value\":5}]},{\"type\":\"call\",\"component\":\"Canvas1\",\"method\":\"DrawLine\",\"args\":[NUM,NUM,NUM,NUM]},"
                + "{\"type\":\"call\",\"component\":\"Canvas1\",\"method\":\"Clear\"}") + ","
                + event("Ball1", "EdgeReached", "{\"type\":\"call\",\"component\":\"Ball1\",\"method\":\"Bounce\",\"args\":[{\"type\":\"get_prop\",\"component\":\"Ball1\",\"prop\":\"Edge\"}]}") + ","
                + event("Ball1", "CollidedWith", "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"get_prop\",\"component\":\"Ball1\",\"prop\":\"Other\"}}") + ","
                + event("Sprite1", "Dragged", "{\"type\":\"call\",\"component\":\"Sprite1\",\"method\":\"MoveTo\",\"args\":[{\"type\":\"get_prop\",\"component\":\"Sprite1\",\"prop\":\"DragX\"},{\"type\":\"num\",\"value\":0}]}") + "]";
        AppProjects.Checked project = check(GAME_DESIGN, blocks.replace("NUM", "{\"type\":\"num\",\"value\":1}"));
        assertThat(project.componentTypes()).contains("Canvas", "Ball", "ImageSprite");
        assertThat(project.events()).contains("Canvas.Touched", "Ball.EdgeReached", "Ball.CollidedWith", "ImageSprite.Dragged");
        // Hierarchy: nhân vật chỉ trong Canvas, Canvas chỉ chứa nhân vật.
        assertInvalid("{\"components\":[{\"id\":\"Ball1\",\"type\":\"Ball\"}]}", "[]", "phải nằm trong một Canvas");
        assertInvalid("{\"components\":[{\"id\":\"R1\",\"type\":\"VerticalArrangement\"},{\"id\":\"Ball1\",\"type\":\"Ball\",\"parent\":\"R1\"}]}", "[]", "phải nằm trong một Canvas");
        assertInvalid("{\"components\":[{\"id\":\"C1\",\"type\":\"Canvas\"},{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":\"C1\"}]}", "[]", "Canvas chỉ chứa");
        assertInvalid("{\"components\":[{\"id\":\"C1\",\"type\":\"Canvas\"},{\"id\":\"C2\",\"type\":\"Canvas\",\"parent\":\"C1\"}]}", "[]", "Canvas chỉ chứa");
        // Canvas nằm được trong khối xếp; nhân vật phải cùng màn với Canvas của nó.
        check("{\"components\":[{\"id\":\"R1\",\"type\":\"VerticalArrangement\"},{\"id\":\"C1\",\"type\":\"Canvas\",\"parent\":\"R1\"},{\"id\":\"B1\",\"type\":\"Ball\",\"parent\":\"C1\"}]}", "[]");
        // Phương thức đúng số đối số; thuộc tính chạm và va chỉ có khi chạy; khoảng giá trị.
        assertInvalid(GAME_DESIGN, "[" + event("Canvas1", "Touched", "{\"type\":\"call\",\"component\":\"Canvas1\",\"method\":\"DrawLine\",\"args\":[{\"type\":\"num\",\"value\":1}]}") + "]", "cần 4 đối số");
        assertInvalid(GAME_DESIGN, "[" + event("Screen1", "Initialize", "{\"type\":\"set_prop\",\"component\":\"Canvas1\",\"prop\":\"TouchedX\",\"value\":{\"type\":\"num\",\"value\":1}}") + "]", "không đặt được");
        assertInvalid("{\"components\":[{\"id\":\"C1\",\"type\":\"Canvas\",\"props\":{\"TouchedX\":5}}]}", "[]", "chỉ có khi chạy");
        assertInvalid("{\"components\":[{\"id\":\"C1\",\"type\":\"Canvas\"},{\"id\":\"B1\",\"type\":\"Ball\",\"parent\":\"C1\",\"props\":{\"Other\":\"x\"}}]}", "[]", "chỉ có khi chạy");
        assertInvalid("{\"components\":[{\"id\":\"C1\",\"type\":\"Canvas\",\"props\":{\"Width\":900}}]}", "[]", "từ 100");
        assertInvalid("{\"components\":[{\"id\":\"C1\",\"type\":\"Canvas\"},{\"id\":\"B1\",\"type\":\"Ball\",\"parent\":\"C1\",\"props\":{\"Heading\":400}}]}", "[]", "từ 0 đến 359");
    }

    @Test
    void aCanvasHoldsAtMostTwentySprites() {
        StringBuilder components = new StringBuilder("{\"components\":[{\"id\":\"C1\",\"type\":\"Canvas\"}");
        for (int i = 1; i <= 21; i++) {
            components.append(",{\"id\":\"B").append(i).append("\",\"type\":\"Ball\",\"parent\":\"C1\"}");
        }
        assertInvalid(components + "]}", "[]", "tối đa 20 nhân vật");
    }

    private static String proc(String name, String params, String body) {
        return "{\"type\":\"proc_def\",\"name\":\"" + name + "\",\"params\":" + params + ",\"body\":[" + body + "]}";
    }

    private static String callProc(String name, String... args) {
        return "{\"type\":\"proc_call\",\"name\":\"" + name + "\",\"args\":[" + String.join(",", args) + "]}";
    }

    @Test
    void proceduresWithParametersAreCheckedAndNormalised() throws Exception {
        String show = "{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"join\",\"parts\":[{\"type\":\"get_var\",\"name\":\"ten\"},{\"type\":\"get_var\",\"name\":\"tuoi\"}]}}";
        // Gọi thủ tục khai SAU trình xử lý gọi nó; tham số che biến toàn cục cùng tên; thủ tục gọi thủ tục.
        String blocks = "[" + event("Slider1", "ValueChanged", callProc("chao", TXT, NUM1)) + ","
                + "{\"type\":\"declare\",\"name\":\"ten\",\"value\":" + TXT + "},"
                + proc("chao", "[\"ten\",\"tuoi\"]", show + "," + callProc("im")) + "," + proc("im", "[]", "{\"type\":\"call\",\"component\":\"Speech1\",\"method\":\"Stop\"}") + "]";
        AppProjects.Checked project = check(A2_DESIGN, blocks);
        assertThat(project.blocks().at("/2/type").asText()).isEqualTo("proc_def");
        assertThat(project.blocks().at("/2/params").toString()).isEqualTo("[\"ten\",\"tuoi\"]");
        assertThat(project.blocks().at("/0/body/0/args").size()).isEqualTo(2);
        // proc_def và proc_call tính vào số khối: 1 + 3 (set_prop, join, 2 get_var -> 4) ...
        assertThat(project.blockCount()).isGreaterThan(10);
    }

    @Test
    void procedureRulesAreEnforced() {
        String ok = proc("p", "[\"x\"]", "");
        assertInvalid(A2_DESIGN, "[" + ok + "," + ok + "]", "trùng tên");
        assertInvalid(A2_DESIGN, "[" + proc("1bad", "[]", "") + "]", "tên thủ tục");
        assertInvalid(A2_DESIGN, "[" + proc("p", "[\"a\",\"b\",\"c\",\"d\"]", "") + "]", "tối đa 3 tham số");
        assertInvalid(A2_DESIGN, "[" + proc("p", "[\"a\",\"a\"]", "") + "]", "trùng");
        assertInvalid(A2_DESIGN, "[" + proc("p", "[\"a b\"]", "") + "]", "tên tham số");
        assertInvalid(A2_DESIGN, "[" + ok + "," + event("Screen1", "Initialize", callProc("p")) + "]", "cần 1 đối số");
        assertInvalid(A2_DESIGN, "[" + event("Screen1", "Initialize", callProc("ghost")) + "]", "thủ tục chưa khai báo");
        // Tham số chỉ dùng được trong thân thủ tục của nó.
        assertInvalid(A2_DESIGN, "[" + ok + "," + event("Screen1", "Initialize", "{\"type\":\"set_var\",\"name\":\"x\",\"value\":" + NUM1 + "}") + "]", "chưa khai báo");
        assertInvalid(A2_DESIGN, "[" + proc("p", "[\"x\"]", "") + "," + proc("q", "[]", "{\"type\":\"set_var\",\"name\":\"x\",\"value\":" + NUM1 + "}") + "]", "chưa khai báo");
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 11; i++) {
            many.append(i > 0 ? "," : "").append(proc("p" + i, "[]", ""));
        }
        assertInvalid(A2_DESIGN, many + "]", "quá 10 thủ tục");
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
        assertInvalid(design, "[{\"type\":\"alert\"}]", "trình xử lý sự kiện");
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
