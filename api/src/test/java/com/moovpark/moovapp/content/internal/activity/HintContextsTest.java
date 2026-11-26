package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Ngữ cảnh gợi ý AI (B18): đề bài chữ thuần, đáp án đúng cho AI, và lớp chặn gợi ý lộ đáp án (quy tắc 6 của AGENTS.md). */
class HintContextsTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());

    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"**Chọn** đáp án đúng\"}";

    private ActivityContent content(ActivityType type, String json) throws Exception {
        return codec.parse(type, mapper.readTree(json)).content();
    }

    @Test
    void fillBlankHidesTheBlankInTheQuestionAndKeepsTheAnswerForTheAi() throws Exception {
        HintContexts.Built built = HintContexts.build(content(ActivityType.FILL_BLANK, "{\"text\":\"I {{1}} to school.\",\"blanks\":[{\"answers\":[\"go-secret\",\"walk\"]}]}"),
                mapper.readTree("{\"answers\":[\"went\"]}"));
        assertThat(built.question()).isEqualTo("I ___ to school.");
        assertThat(built.correctAnswer()).isEqualTo("go-secret");
        assertThat(built.leakTerms()).containsExactly("go-secret", "walk");
        assertThat(built.studentAnswer()).isEqualTo("went");
    }

    @Test
    void mcqSendsTheOptionsAndTheCorrectTextButTheStudentOnlySeesTheirOwnChoice() throws Exception {
        HintContexts.Built built = HintContexts.build(content(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Mèo\",\"correct\":true},{\"id\":\"b\",\"text\":\"Chó\"}]}"),
                mapper.readTree("{\"optionIds\":[\"b\"]}"));
        assertThat(built.question()).startsWith("Chọn đáp án đúng").contains("Mèo | Chó");
        assertThat(built.correctAnswer()).isEqualTo("Mèo");
        assertThat(built.studentAnswer()).isEqualTo("Chó");
        assertThat(built.question()).doesNotContain("*");
    }

    @Test
    void numericAnswerCountsWithItsUnitAndBothDecimalSeparators() throws Exception {
        HintContexts.Built built = HintContexts.build(content(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":42.5,\"tolerance\":0.5,\"unit\":\"kg\"}"),
                mapper.readTree("{\"value\":40}"));
        assertThat(built.correctAnswer()).isEqualTo("42.5 kg");
        assertThat(built.studentAnswer()).isEqualTo("40");
        assertThat(built.leakTerms()).containsExactly("42.5", "42,5");
        assertThat(HintContexts.leaks(true, "Kết quả khoảng 42.5 kg", built.leakTerms())).isTrue();
        assertThat(HintContexts.leaks(true, "Kết quả khoảng 42,5 kg", built.leakTerms())).isTrue();
        assertThat(HintContexts.leaks(true, "Đáp số là 42.5.", built.leakTerms())).isTrue();
        // Số khác chứa dãy chữ số của đáp số thì không phải lộ.
        assertThat(HintContexts.leaks(true, "Thử với 142.5 hoặc 42.55 hoặc 2042,5", built.leakTerms())).isFalse();
        assertThat(HintContexts.leaks(true, "Gần 42 rồi", built.leakTerms())).isFalse();
        HintContexts.Built whole = HintContexts.build(content(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":42,\"tolerance\":0}"), null);
        assertThat(HintContexts.leaks(true, "Đáp số: 42", whole.leakTerms())).isTrue();
        assertThat(HintContexts.leaks(true, "Đáp số: 42.5 hay 420", whole.leakTerms())).isFalse();
        assertThat(whole.studentAnswer()).isEmpty();
    }

    @Test
    void textLeaksAreMatchedByWholeWordsIgnoringCaseDiacriticsPunctuationAndHyphens() {
        List<String> terms = List.of("go-secret", "Mèo");
        assertThat(HintContexts.leaks(false, "Đáp án là GO-SECRET đó em!", terms)).isTrue();
        assertThat(HintContexts.leaks(false, "em thử: go secret?", terms)).isTrue();
        assertThat(HintContexts.leaks(false, "con mèo, nhé", terms)).isTrue();
        assertThat(HintContexts.leaks(false, "con MÈO", terms)).isTrue();
        assertThat(HintContexts.leaks(false, "Chia động từ go theo chủ ngữ nhé", terms)).isFalse();
        assertThat(HintContexts.leaks(false, "đừng quên secrets", terms)).isFalse();
        assertThat(HintContexts.leaks(false, "", terms)).isFalse();
        assertThat(HintContexts.leaks(false, null, terms)).isFalse();
    }

    @Test
    void answersShorterThanThreeCharactersOnlyLeakWhenTheHintQuotesThem() {
        assertThat(HintContexts.leaks(false, "This is a normal hint about the verb", List.of("is", "a"))).isFalse();
        assertThat(HintContexts.leaks(false, "Use 'is' for he, she, it", List.of("is"))).isTrue();
        assertThat(HintContexts.leaks(false, "Dùng “is” cho ngôi thứ ba", List.of("is"))).isTrue();
        assertThat(HintContexts.leaks(false, "Điền (is) vào chỗ trống", List.of("is"))).isTrue();
        assertThat(HintContexts.leaks(false, "Chọn \"IS\" nhé", List.of("is"))).isTrue();
        assertThat(HintContexts.leaks(false, "Nhớ đây là his và this nhé", List.of("is"))).isFalse();
    }

    @Test
    void matchAndOrderOnlyTreatTheFullSolutionAsTheAnswer() throws Exception {
        HintContexts.Built match = HintContexts.build(content(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"cat\",\"right\":\"mèo\"},{\"id\":\"p2\",\"left\":\"dog\",\"right\":\"chó\"}]}"), null);
        assertThat(match.question()).contains("cat | dog").doesNotContain("mèo");
        assertThat(match.correctAnswer()).isEqualTo("cat → mèo; dog → chó");
        HintContexts.Built ord = HintContexts.build(content(ActivityType.ORDER, "{\"items\":[{\"id\":\"i1\",\"text\":\"one\"},{\"id\":\"i2\",\"text\":\"two\"},{\"id\":\"i3\",\"text\":\"three\"}]}"), null);
        assertThat(ord.correctAnswer()).isEqualTo("one two three");
        assertThat(ord.question()).contains("one | three | two");
        assertThat(HintContexts.leaks(false, "Bắt đầu từ one nhé", ord.leakTerms())).isFalse();
        assertThat(HintContexts.leaks(false, "Thứ tự là one two three", ord.leakTerms())).isTrue();
    }

    @Test
    void typesWithoutAMachineAnswerHaveNoContext() throws Exception {
        HintContexts.Built built = HintContexts.build(content(ActivityType.CONTENT, "{\"blocks\":[" + TEXT + "]}"), null);
        assertThat(built.question()).isEmpty();
        assertThat(built.leakTerms()).isEmpty();
        assertThat(ActivityType.CONTENT.hintable()).isFalse();
        assertThat(ActivityType.SPEAKING.hintable()).isFalse();
        assertThat(ActivityType.WRITING.hintable()).isFalse();
        assertThat(List.of(ActivityType.MCQ, ActivityType.FILL_BLANK, ActivityType.NUMERIC)).allMatch(ActivityType::hintable);
        // ai-service chưa gợi ý được nối cặp và sắp xếp (26/11).
        assertThat(List.of(ActivityType.MATCH, ActivityType.ORDER)).noneMatch(ActivityType::hintable);
    }

}
