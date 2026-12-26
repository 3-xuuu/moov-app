package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chữ đọc to (K8): khối nào được đọc, chữ thuần gửi TTS, và khoá tra audio (một nơi cho cả dựng lẫn phát). */
class ReadAloudTextTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    @Test
    void fencedCodeIsNeverSpoken() {
        assertThat(ReadAloudText.plain("Xem mã:\n```python\nprint(1)\nfor i in x:\n```\nrồi chạy thử.")).isEqualTo("Xem mã: rồi chạy thử.");
        assertThat(ReadAloudText.plain("Gõ `print` nhé.")).as("mã ngắn trong câu vẫn đọc").isEqualTo("Gõ print nhé.");
        assertThat(ReadAloudText.plain("```js\nlet a = 1;\n```")).isEmpty();
        assertThat(ReadAloudText.plain("Đoạn mở\n```\nkhông đóng")).isEqualTo("Đoạn mở");
    }

    @Test
    void markdownBecomesPlainSpeakableText() {
        assertThat(ReadAloudText.plain("**Chào** các *bạn*! Xem [hình](https://x.y/z) nhé.")).isEqualTo("Chào các bạn! Xem hình nhé.");
        assertThat(ReadAloudText.plain("# Tiêu đề\n- Một\n- Hai\n1. Ba")).isEqualTo("Tiêu đề Một Hai Ba");
        assertThat(ReadAloudText.plain("Tính $$x^2 + 1$$ rồi nói.")).isEqualTo("Tính rồi nói.");
        assertThat(ReadAloudText.plain("![con mèo](a.png) dễ thương")).isEqualTo("con mèo dễ thương");
        assertThat(ReadAloudText.plain("  nhiều \n\n khoảng   trắng ")).isEqualTo("nhiều khoảng trắng");
        // Không còn chữ hay số nào thì không có gì để đọc.
        assertThat(ReadAloudText.plain("***")).isEmpty();
        assertThat(ReadAloudText.plain("$$x$$")).isEmpty();
        assertThat(ReadAloudText.plain(null)).isEmpty();
        assertThat(ReadAloudText.plain("10 + 5")).isEqualTo("10 + 5");
    }

    @Test
    void theKeyIsStableForTheSameTextAndDiffersAcrossTextsAndLanguages() {
        String a = ReadAloudText.hash("Chào bạn");
        assertThat(a).isEqualTo(ReadAloudText.hash("Chào bạn")).isNotEqualTo(ReadAloudText.hash("Chào bạn.")).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(ReadAloudText.sourceRef("vi", a)).isEqualTo("vi:" + a).hasSizeLessThanOrEqualTo(64);
        assertThat(ReadAloudText.sourceRef("en", a)).isNotEqualTo(ReadAloudText.sourceRef("vi", a));
        assertThatThrownBy(() -> ReadAloudText.sourceRef("VI;DROP", a)).isInstanceOf(IllegalArgumentException.class);
        assertThat(ReadAloudText.validLanguage("zh-Hans")).isTrue();
        assertThat(ReadAloudText.validLanguage("")).isFalse();
        assertThat(ReadAloudText.validLanguage(null)).isFalse();
    }

    @Test
    void onlyThePromptAndReadingBlocksAreSpokenNeverTheProgramBlocksOrTheAnswers() {
        // Đề dạng prompt: chỉ khối TEXT, theo thứ tự; ảnh, audio bị bỏ; đáp án (options) không bao giờ.
        JsonNode mcq = json("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Câu một\"},{\"type\":\"IMAGE\",\"mediaId\":\"x\"},{\"type\":\"TEXT\",\"markdown\":\"Câu hai\"}],\"options\":[{\"id\":\"a\",\"text\":\"ĐÁP-ÁN\",\"correct\":true}]}");
        assertThat(ReadAloudText.texts("MCQ", mcq)).containsExactly("Câu một", "Câu hai");
        // Bài đọc dùng `blocks`.
        JsonNode page = json("{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"Đọc đi\"}]}");
        assertThat(ReadAloudText.texts("CONTENT", page)).containsExactly("Đọc đi");
        assertThat(ReadAloudText.texts("PASSAGE", page)).containsExactly("Đọc đi");
        // Xưởng App: `blocks` là chương trình khối của dự án, KHÔNG phải đề bài.
        JsonNode app = json("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app\"}],\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"khối-chương-trình\"}]}");
        assertThat(ReadAloudText.texts("APP_BUILDER", app)).containsExactly("Làm app");
        assertThat(ReadAloudText.texts("BLOCK_JR", json("{}"))).isEmpty();
    }

    /** Câu luyện nói chỉ cần giọng AI khi giáo viên chưa có file; chúng không nằm trong chữ đọc to thường (không bao giờ mang cờ speak, autoplay). */
    @Test
    void onlySpeakingSentencesWithoutATeacherFileNeedAnAiVoice() {
        JsonNode speaking = json("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Đọc to\"}],\"sentences\":["
                + "{\"id\":\"s1\",\"text\":\"No field\"},{\"id\":\"s2\",\"text\":\"Recorded\",\"audioMediaId\":\"0b0e7a4e-1111-4222-8333-444455556666\"},"
                + "{\"id\":\"s3\",\"text\":\"Null file\",\"audioMediaId\":null},{\"id\":\"s4\",\"text\":\"Empty file\",\"audioMediaId\":\"\"}]}");
        assertThat(ReadAloudText.sentences("SPEAKING", speaking)).containsExactly("No field", "Null file", "Empty file");
        assertThat(ReadAloudText.texts("SPEAKING", speaking)).containsExactly("Đọc to");
        assertThat(ReadAloudText.sentences("MCQ", speaking)).isEmpty();
        assertThat(ReadAloudText.sentences("DIALOGUE", speaking)).isEmpty();
        assertThat(ReadAloudText.sentences("SPEAKING", json("{}"))).isEmpty();
    }

    /** Nhóm 13: SAY, STEP, Bí kíp (lời và từng gợi ý) và lời mở đầu của khoá là chữ đọc to, theo thứ tự hiện. */
    @Test
    void sayStepGuideAndIntroTextsAreSpokenInOrder() {
        JsonNode story = json("{\"blocks\":[{\"type\":\"SAY\",\"text\":\"Chào cậu\",\"mood\":\"WAVE\"},{\"type\":\"TEXT\",\"markdown\":\"**Đọc** đi\"},{\"type\":\"STEP\",\"text\":\"Bấm cờ\"},{\"type\":\"IMAGE\",\"mediaId\":\"x\"}]}");
        assertThat(ReadAloudText.texts("CONTENT", story)).containsExactly("Chào cậu", "**Đọc** đi", "Bấm cờ");
        // Bí kíp ở snapshot: gợi ý là chuỗi (không có chỗ gắn cờ); ở bản phát cho em gợi ý là {text} có chỗ gắn cờ.
        JsonNode raw = json("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm mèo chạy\"}],\"guide\":{\"say\":\"Cần cờ\",\"blocks\":[\"onflag\"],\"hints\":[\"Kéo cờ\",\"Thêm khối\"]}}");
        assertThat(ReadAloudText.texts("BLOCK_JR", raw)).containsExactly("Làm mèo chạy", "Cần cờ", "Kéo cờ", "Thêm khối");
        assertThat(ReadAloudText.speakables("BLOCK_JR", raw).stream().filter(s -> s.node() == null)).hasSize(2);
        JsonNode delivered = json("{\"prompt\":[],\"guide\":{\"say\":\"Cần cờ\",\"blocks\":[],\"hints\":[{\"text\":\"Kéo cờ\"}]}}");
        assertThat(ReadAloudText.speakables("BLOCK_JR", delivered)).extracting(ReadAloudText.Speakable::text).containsExactly("Cần cờ", "Kéo cờ");
        assertThat(ReadAloudText.speakables("BLOCK_JR", delivered)).allSatisfy(s -> assertThat(s.node()).isNotNull());
        // Tên khối của Bí kíp (mã máy) không bao giờ đọc.
        assertThat(ReadAloudText.texts("BLOCK_JR", raw)).doesNotContain("onflag");
        assertThat(ReadAloudText.introTexts(json("[{\"say\":\"Mình đi nào\",\"mood\":\"HAPPY\"},{\"say\":\"Sẵn sàng chưa?\"}]"))).containsExactly("Mình đi nào", "Sẵn sàng chưa?");
        assertThat(ReadAloudText.introTexts(null)).isEmpty();
    }
}
