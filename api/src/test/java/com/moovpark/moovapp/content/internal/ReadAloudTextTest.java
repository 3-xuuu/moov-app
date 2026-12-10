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
        assertThat(ReadAloudText.markdowns("MCQ", mcq)).containsExactly("Câu một", "Câu hai");
        // Bài đọc dùng `blocks`.
        JsonNode page = json("{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"Đọc đi\"}]}");
        assertThat(ReadAloudText.markdowns("CONTENT", page)).containsExactly("Đọc đi");
        assertThat(ReadAloudText.markdowns("PASSAGE", page)).containsExactly("Đọc đi");
        // Xưởng App: `blocks` là chương trình khối của dự án, KHÔNG phải đề bài.
        JsonNode app = json("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app\"}],\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"khối-chương-trình\"}]}");
        assertThat(ReadAloudText.markdowns("APP_BUILDER", app)).containsExactly("Làm app");
        assertThat(ReadAloudText.markdowns("BLOCK_JR", json("{}"))).isEmpty();
    }
}
