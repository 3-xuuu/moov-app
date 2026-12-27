package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** B25: bài đọc kèm câu con qua codec (lưu) và bộ chấm (nộp). */
class PassageTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());
    private final ActivityScorer scorer = new ActivityScorer(mapper);

    private static final String BLOCKS = "[{\"type\":\"TEXT\",\"markdown\":\"The giraffe is the tallest land animal.\"}]";
    private static final String MCQ = "{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"What is tallest?\",\"options\":[{\"id\":\"a\",\"text\":\"Giraffe\",\"correct\":true},{\"id\":\"b\",\"text\":\"Cat\"}]}";
    private static final String MULTI = "{\"id\":\"q2\",\"kind\":\"MCQ\",\"multiple\":true,\"prompt\":\"Pick animals\",\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Rock\"},{\"id\":\"c\",\"text\":\"Dog\",\"correct\":true}]}";
    private static final String TFNG = "{\"id\":\"q3\",\"kind\":\"TFNG\",\"prompt\":\"Giraffes live in Asia.\",\"answer\":\"FALSE\"}";
    private static final String FILL = "{\"id\":\"q4\",\"kind\":\"FILL\",\"prompt\":\"The giraffe is the ____ land animal.\",\"answers\":[\"tallest\",\"highest\"]}";

    private String passage(String... questions) {
        return "{\"blocks\":" + BLOCKS + ",\"questions\":[" + String.join(",", questions) + "],\"explanation\":\"vì thế\"}";
    }

    private ActivityContent parse(String json) throws Exception {
        return codec.parse(ActivityType.PASSAGE, mapper.readTree(json)).content();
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
    void aPassageWithAllThreeKindsOfQuestionIsAccepted() throws Exception {
        assertThat(parse(passage(MCQ, MULTI, TFNG, FILL))).isInstanceOf(ActivityContent.Passage.class);
    }

    @Test
    void optionsMayDifferOnlyByCase() throws Exception {
        parse(passage("{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"x\",\"options\":[{\"id\":\"a\",\"text\":\"CO\",\"correct\":true},{\"id\":\"b\",\"text\":\"Co\"}]}"));
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"x\",\"options\":[{\"id\":\"a\",\"text\":\"CO\",\"correct\":true},{\"id\":\"b\",\"text\":\"CO \"}]}"), "trùng");
    }

    @Test
    void eachKindNeedsItsOwnFieldsAndNoOthers() {
        assertInvalid(passage(MCQ, MCQ), "trùng");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"x\",\"options\":[{\"id\":\"a\",\"text\":\"A\",\"correct\":true}]}"), "từ 2 đến 6");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"x\",\"options\":[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"}]}"), "ít nhất một đáp án đúng");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"x\",\"options\":[{\"id\":\"a\",\"text\":\"A\",\"correct\":true},{\"id\":\"b\",\"text\":\"B\",\"correct\":true}]}"), "đúng một đáp án đúng");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"TFNG\",\"prompt\":\"x\"}"), "cần đáp án đúng");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"TFNG\",\"prompt\":\"x\",\"answer\":\"TRUE\",\"answers\":[\"a\"]}"), "không có");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"FILL\",\"prompt\":\"x\"}"), "ít nhất một đáp án");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"FILL\",\"prompt\":\"x\",\"answers\":[\" \"]}"), "must not be blank");
        assertInvalid(passage("{\"id\":\"q1\",\"kind\":\"FILL\",\"prompt\":\"x\",\"answers\":[\"a\"],\"answer\":\"TRUE\"}"), "không có");
    }

    @Test
    void aPassageHoldsAtMostFifteenQuestions() {
        StringBuilder sixteen = new StringBuilder();
        for (int i = 1; i <= 16; i++) {
            sixteen.append(i > 1 ? "," : "").append("{\"id\":\"q").append(i).append("\",\"kind\":\"TFNG\",\"prompt\":\"x\",\"answer\":\"TRUE\"}");
        }
        assertInvalid(passage(sixteen.toString()), "questions");
    }

    @Test
    void scoringIsPerQuestionAndTheFractionIsTheShareOfCorrectOnes() throws Exception {
        ActivityContent content = parse(passage(MCQ, MULTI, TFNG, FILL));
        ActivityScorer.Result all = score(content, "{\"answers\":{\"q1\":{\"optionIds\":[\"a\"]},\"q2\":{\"optionIds\":[\"c\",\"a\"]},\"q3\":{\"value\":\"FALSE\"},\"q4\":{\"text\":\"  Tallest \"}}}");
        assertThat(all.fraction()).isEqualTo(1);
        assertThat(all.feedback().at("/results/q4").asBoolean()).isTrue();

        // Hai câu đúng, một câu bỏ trống, một câu sai: 0,5. Đáp án đúng trả về cho từng câu con sau khi nộp.
        ActivityScorer.Result half = score(content, "{\"answers\":{\"q1\":{\"optionIds\":[\"a\"]},\"q2\":{\"optionIds\":[\"a\"]},\"q3\":{\"value\":\"FALSE\"}}}");
        assertThat(half.fraction()).isEqualTo(0.5);
        assertThat(half.feedback().at("/results/q2").asBoolean()).isFalse();
        assertThat(half.feedback().at("/results/q4").asBoolean()).isFalse();
        assertThat(half.feedback().at("/correct/q3/value").asText()).isEqualTo("FALSE");
        assertThat(half.feedback().at("/correct/q4/answers/1").asText()).isEqualTo("highest");
        assertThat(half.feedback().get("explanation").asText()).isEqualTo("vì thế");

        assertThat(score(content, "{\"answers\":{}}").fraction()).isEqualTo(0);
    }

    @Test
    void fillIsCaseInsensitiveUnlessTheQuestionSaysOtherwise() throws Exception {
        ActivityContent strict = parse(passage("{\"id\":\"q1\",\"kind\":\"FILL\",\"prompt\":\"x\",\"answers\":[\"Paris\"],\"caseSensitive\":true}"));
        assertThat(score(strict, "{\"answers\":{\"q1\":{\"text\":\"paris\"}}}").fraction()).isEqualTo(0);
        assertThat(score(strict, "{\"answers\":{\"q1\":{\"text\":\"Paris\"}}}").fraction()).isEqualTo(1);
    }

    @Test
    void anAnswerThatBreaksTheFormatIsInvalidNotAZero() throws Exception {
        ActivityContent content = parse(passage(MCQ, TFNG, FILL));
        for (String answer : new String[] {"{}", "{\"answers\":{\"nope\":{\"text\":\"x\"}}}", "{\"answers\":{\"q1\":{\"optionIds\":[\"zzz\"]}}}", "{\"answers\":{\"q1\":{\"optionIds\":[\"a\",\"b\"]}}}",
                "{\"answers\":{\"q2\":{\"value\":\"MAYBE\"}}}", "{\"answers\":{\"q3\":{\"text\":\"" + "x".repeat(300) + "\"}}}"}) {
            assertThatThrownBy(() -> score(content, answer)).as(answer).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ANSWER_INVALID"));
        }
    }
}
