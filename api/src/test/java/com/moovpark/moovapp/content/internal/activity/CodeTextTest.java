package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** B27: bài lập trình bằng chữ qua codec (lưu) và bộ chấm (nộp: so đầu ra, không chạy mã). */
class CodeTextTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());
    private final ActivityScorer scorer = new ActivityScorer(mapper);

    private static final String PROMPT = "[{\"type\":\"TEXT\",\"markdown\":\"Cộng hai số.\"}]";
    private static final String T1 = "{\"id\":\"t1\",\"input\":\"2 3\",\"expected\":\"5\"}";
    private static final String T2 = "{\"id\":\"t2\",\"input\":\"10 20\",\"expected\":\"30\",\"hidden\":true}";

    private String content(String language, String... tests) {
        return "{\"prompt\":" + PROMPT + ",\"language\":\"" + language + "\",\"timeLimitSeconds\":3,\"tests\":[" + String.join(",", tests) + "],\"sampleSolution\":\"print(1)\"}";
    }

    private ActivityContent parse(String json) throws Exception {
        return codec.parse(ActivityType.CODE_TEXT, mapper.readTree(json)).content();
    }

    private void assertInvalid(String json, String part) {
        assertThatThrownBy(() -> parse(json)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("ACTIVITY_INVALID");
            assertThat(e.getMessage()).contains(part);
        });
    }

    private ActivityScorer.Result score(ActivityContent content, String answer) throws Exception {
        return scorer.score(content, mapper.readTree(answer), (p, i) -> p + i);
    }

    @Test
    void bothLanguagesAreAcceptedAndMissingFieldsGetDefaults() throws Exception {
        assertThat(parse(content("PYTHON", T1, T2))).isInstanceOf(ActivityContent.CodeText.class);
        ActivityContent.CodeText js = (ActivityContent.CodeText) parse(content("JAVASCRIPT", "{\"id\":\"t1\",\"expected\":\"5\"}"));
        assertThat(js.tests().get(0).input()).isEmpty();
        assertThat(js.starterCode()).isEmpty();
    }

    @Test
    void theTestSetIsChecked() {
        assertInvalid(content("PYTHON", T1, T1), "trùng");
        assertInvalid(content("PYTHON", T2), "ít nhất một test không ẩn");
        assertInvalid(content("RUBY", T1), "language");
        assertInvalid(content("PYTHON"), "tests");
        assertInvalid(content("PYTHON", "{\"id\":\"t1\",\"expected\":\" \"}"), "expected");
        assertInvalid(content("PYTHON", "{\"id\":\"t1\",\"expected\":\"" + "a".repeat(2001) + "\"}"), "expected");
        assertInvalid(content("PYTHON", T1).replace("\"timeLimitSeconds\":3", "\"timeLimitSeconds\":60"), "timeLimitSeconds");
        assertInvalid(content("PYTHON", T1).replace("\"sampleSolution\":\"print(1)\"", "\"sampleSolution\":\"\""), "sampleSolution");
        assertInvalid(content("PYTHON", T1).replace("\"sampleSolution\":\"print(1)\"", "\"sampleSolution\":\"" + "x".repeat(20_001) + "\""), "sampleSolution");
    }

    @Test
    void theScoreIsTheShareOfTestsWhoseOutputMatchesAfterNormalising() throws Exception {
        ActivityContent content = parse(content("PYTHON", T1, T2, "{\"id\":\"t3\",\"input\":\"\",\"expected\":\"a\\nb\"}"));
        ActivityScorer.Result all = score(content, "{\"code\":\"x\",\"outputs\":[\"5\\n\",\"30  \",\"a  \\r\\nb\\r\\n\\r\\n\"]}");
        assertThat(all.fraction()).isEqualTo(1);
        ActivityScorer.Result part = score(content, "{\"code\":\"x\",\"outputs\":[\"5\",\"31\",null]}");
        assertThat(part.fraction()).isEqualTo(1.0 / 3);
        assertThat(part.feedback().get("passed").asInt()).isEqualTo(1);
        // Khoảng trắng ĐẦU dòng và chữ hoa thường có nghĩa: không so lỏng hơn mức cần.
        assertThat(score(content, "{\"code\":\"x\",\"outputs\":[\" 5\",\"30\",\"A\\nb\"]}").fraction()).isEqualTo(1.0 / 3);
    }

    @Test
    void theFeedbackNeverCarriesTheExpectedOutputOfAHiddenTest() throws Exception {
        ActivityContent content = parse(content("PYTHON", T1, T2));
        String feedback = score(content, "{\"code\":\"x\",\"outputs\":[\"5\",\"nope\"]}").feedback().toString();
        assertThat(feedback).contains("\"expected\":\"5\"").doesNotContain("30");
    }

    @Test
    void aBadAnswerShapeIsRejected() throws Exception {
        ActivityContent content = parse(content("PYTHON", T1, T2));
        for (String bad : new String[]{"{\"outputs\":[\"5\",\"30\"]}", "{\"code\":\" \",\"outputs\":[\"5\",\"30\"]}", "{\"code\":\"x\"}", "{\"code\":\"x\",\"outputs\":[\"5\"]}",
                "{\"code\":\"x\",\"outputs\":[\"5\",\"30\",\"1\"]}", "{\"code\":\"x\",\"outputs\":[\"5\",\"" + "a".repeat(5001) + "\"]}", "{\"code\":\"" + "x".repeat(20_001) + "\",\"outputs\":[\"5\",\"30\"]}"}) {
            assertThatThrownBy(() -> score(content, bad)).as(bad.substring(0, Math.min(40, bad.length()))).isInstanceOf(ApiException.class);
        }
    }
}
