package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class ActivityScorerTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());
    private final ActivityScorer scorer = new ActivityScorer(mapper);

    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";

    private ActivityContent content(ActivityType type, String json) throws Exception {
        return codec.parse(type, mapper.readTree(json)).content();
    }

    // Token giả, đọc được: "mục đích:id". Token thật là HMAC (ActivityTokensTest); ở đây chỉ cần ánh xạ ổn định hai chiều.
    private static String token(String purpose, String id) {
        return purpose + ":" + id;
    }

    private ActivityScorer.Result score(ActivityContent content, String answer) throws Exception {
        return scorer.score(content, mapper.readTree(answer), ActivityScorerTest::token);
    }

    private void assertInvalid(ActivityContent content, String answer) {
        assertThatThrownBy(() -> score(content, answer)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ANSWER_INVALID"));
    }

    // ── Sân khấu Khối: số nhân vật không phụ thuộc ngôn ngữ ────────────────────

    @Test
    void stageMinSpritesCountsSpritesWhateverTheyAreCalled() throws Exception {
        // Khoá nhiều ngôn ngữ: em đặt tên nhân vật theo ngôn ngữ của mình, nên rubric đếm nhân vật thay vì buộc tên ("Mèo", "Cat", "猫").
        ActivityContent stage = content(ActivityType.BLOCK_STAGE, "{\"prompt\":[" + TEXT + "],\"rubric\":{\"requiredSprites\":[],\"requiredOpcodes\":[\"motion_movesteps\"],\"requiredEvents\":[],\"minBlocks\":0,\"minSprites\":2}}");

        ActivityScorer.Result one = score(stage, "{\"sprites\":[\"Cat\"],\"opcodes\":{\"motion_movesteps\":1},\"blocks\":1}");
        assertThat(one.fraction()).isEqualTo(0.5);
        assertThat(one.feedback().at("/checks").toString()).contains("\"kind\":\"SPRITES\"").contains("\"name\":\"2\"");

        assertThat(score(stage, "{\"sprites\":[\"Cat\",\"猫\"],\"opcodes\":{\"motion_movesteps\":1},\"blocks\":1}").fraction()).isEqualTo(1);
        assertThat(score(stage, "{\"sprites\":[\"Mèo\",\"Robot\"],\"opcodes\":{\"motion_movesteps\":1},\"blocks\":1}").fraction()).isEqualTo(1);
    }

    @Test
    void stageRubricWithoutMinSpritesStaysAsItWasAndTheLimitIsChecked() throws Exception {
        // Bài đã lưu trước khi có trường này đọc ra 0 (không đòi): chấm như cũ.
        ActivityContent old = content(ActivityType.BLOCK_STAGE, "{\"prompt\":[" + TEXT + "],\"rubric\":{\"requiredSprites\":[\"mèo\"],\"requiredOpcodes\":[],\"requiredEvents\":[],\"minBlocks\":0}}");
        assertThat(score(old, "{\"sprites\":[\"Mèo\"],\"opcodes\":{},\"blocks\":0}").fraction()).isEqualTo(1);
        assertThatThrownBy(() -> content(ActivityType.BLOCK_STAGE, "{\"prompt\":[" + TEXT + "],\"rubric\":{\"requiredSprites\":[],\"requiredOpcodes\":[],\"requiredEvents\":[],\"minBlocks\":0,\"minSprites\":11}}"))
                .isInstanceOf(ApiException.class);
    }

    // ── MCQ ───────────────────────────────────────────────────────────────────

    @Test
    void singleChoiceIsRightOrWrongAndRevealsTheAnswerAndExplanation() throws Exception {
        ActivityContent mcq = content(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"},{\"id\":\"c\",\"text\":\"3\"}],\"explanation\":\"vì 1\"}");

        assertThat(score(mcq, "{\"optionIds\":[\"a\"]}").fraction()).isEqualTo(1);
        ActivityScorer.Result wrong = score(mcq, "{\"optionIds\":[\"b\"]}");
        assertThat(wrong.fraction()).isEqualTo(0);
        assertThat(wrong.feedback().at("/correct/optionIds/0").asText()).isEqualTo("a");
        assertThat(wrong.feedback().get("explanation").asText()).isEqualTo("vì 1");
    }

    @Test
    void multipleChoiceNeedsExactlyTheCorrectSet() throws Exception {
        ActivityContent mcq = content(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"multiple\":true,\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\",\"correct\":true},{\"id\":\"c\",\"text\":\"3\"}]}");

        assertThat(score(mcq, "{\"optionIds\":[\"b\",\"a\"]}").fraction()).isEqualTo(1);
        assertThat(score(mcq, "{\"optionIds\":[\"a\"]}").fraction()).as("thiếu").isEqualTo(0);
        assertThat(score(mcq, "{\"optionIds\":[\"a\",\"b\",\"c\"]}").fraction()).as("chọn hết không được điểm").isEqualTo(0);
    }

    @Test
    void mcqRefusesMalformedAnswers() throws Exception {
        ActivityContent single = content(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}]}");

        assertInvalid(single, "{\"optionIds\":[\"zzz\"]}");
        assertInvalid(single, "{\"optionIds\":[\"a\",\"b\"]}");
        assertInvalid(single, "{\"optionIds\":[]}");
        assertInvalid(single, "{\"optionIds\":[\"a\",\"a\"]}");
        assertInvalid(single, "{}");
        assertInvalid(single, "{\"optionIds\":\"a\"}");
        assertInvalid(single, "{\"optionIds\":[\"a\"],\"extra\":1}");
        assertInvalid(single, "null");
    }

    // ── FILL_BLANK ────────────────────────────────────────────────────────────

    @Test
    void fillBlankScoresTheShareOfRightBlanksAndIgnoresCaseSpacesAndUnicodeForm() throws Exception {
        ActivityContent fill = content(ActivityType.FILL_BLANK, "{\"text\":\"{{1}} và {{2}} và {{3}}\",\"blanks\":[{\"answers\":[\"go\",\"went\"]},{\"answers\":[\"Hà Nội\"]},{\"answers\":[\"Paris\"],\"caseSensitive\":true}]}");

        assertThat(score(fill, "{\"answers\":[\"went\",\"hà  nội\",\"Paris\"]}").fraction()).isEqualTo(1);
        // "Hà Nội" gõ dạng tổ hợp (a + dấu huyền rời) vẫn khớp dạng dựng sẵn.
        assertThat(score(fill, "{\"answers\":[\"go\",\"Hà Nội\",\"Paris\"]}").fraction()).isEqualTo(1);
        ActivityScorer.Result partial = score(fill, "{\"answers\":[\"go\",\"Huế\",\"paris\"]}");
        assertThat(partial.fraction()).isCloseTo(1.0 / 3, within(1e-9));
        assertThat(partial.feedback().get("results").toString()).isEqualTo("[true,false,false]");
        assertThat(partial.feedback().at("/correct/answers/0").asText()).isEqualTo("go");
    }

    /** iPhone, iPad gõ ’ và “ ” thay cho ' và ". */
    @Test
    void curlyAndStraightQuotesAreTheSameAnswerBothWays() throws Exception {
        ActivityContent straight = content(ActivityType.FILL_BLANK, "{\"text\":\"He {{1}} tea. {{2}}\",\"blanks\":[{\"answers\":[\"doesn't like\"]},{\"answers\":[\"\\\"Hi\\\"\"],\"caseSensitive\":true}]}");
        assertThat(score(straight, "{\"answers\":[\"doesn\u2019t like\",\"\u201CHi\u201D\"]}").fraction()).isEqualTo(1);
        assertThat(score(straight, "{\"answers\":[\"doesn\u2018t like\",\"\u201Chi\u201D\"]}").fraction()).isEqualTo(0.5);
        ActivityContent curly = content(ActivityType.FILL_BLANK, "{\"text\":\"{{1}} hot.\",\"blanks\":[{\"answers\":[\"It\u2019s\"]}]}");
        assertThat(score(curly, "{\"answers\":[\"it's\"]}").fraction()).isEqualTo(1);
        assertThat(score(curly, "{\"answers\":[\"its\"]}").fraction()).isZero();
    }

    @Test
    void fillBlankRefusesTheWrongNumberOfAnswers() throws Exception {
        ActivityContent fill = content(ActivityType.FILL_BLANK, "{\"text\":\"{{1}} {{2}}\",\"blanks\":[{\"answers\":[\"a\"]},{\"answers\":[\"b\"]}]}");

        assertInvalid(fill, "{\"answers\":[\"a\"]}");
        assertInvalid(fill, "{\"answers\":[\"a\",\"b\",\"c\"]}");
        assertInvalid(fill, "{\"answers\":[\"a\",\"" + "x".repeat(201) + "\"]}");
    }

    // ── MATCH và ORDER ────────────────────────────────────────────────────────

    @Test
    void matchScoresTheShareOfRightPairs() throws Exception {
        ActivityContent match = content(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"cat\",\"right\":\"mèo\"},{\"id\":\"p2\",\"left\":\"dog\",\"right\":\"chó\"},{\"id\":\"p3\",\"left\":\"cow\",\"right\":\"bò\"},{\"id\":\"p4\",\"left\":\"pig\",\"right\":\"lợn\"}]}");

        assertThat(score(match, "{\"pairs\":{\"ML:p1\":\"MR:p1\",\"ML:p2\":\"MR:p2\",\"ML:p3\":\"MR:p3\",\"ML:p4\":\"MR:p4\"}}").fraction()).isEqualTo(1);
        ActivityScorer.Result half = score(match, "{\"pairs\":{\"ML:p1\":\"MR:p1\",\"ML:p2\":\"MR:p2\",\"ML:p3\":\"MR:p4\",\"ML:p4\":\"MR:p3\"}}");
        assertThat(half.fraction()).isEqualTo(0.5);
        assertThat(half.feedback().get("results").get("ML:p3").asBoolean()).isFalse();
        // Nối thiếu: các cặp chưa nối tính là sai, không phải lỗi.
        assertThat(score(match, "{\"pairs\":{\"ML:p1\":\"MR:p1\"}}").fraction()).isEqualTo(0.25);
        assertThat(score(match, "{\"pairs\":{}}").fraction()).isEqualTo(0);
    }

    @Test
    void matchRefusesUnknownIdsAndAReusedRightSide() throws Exception {
        ActivityContent match = content(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"a\",\"right\":\"X\"},{\"id\":\"p2\",\"left\":\"b\",\"right\":\"Y\"}]}");

        assertInvalid(match, "{\"pairs\":{\"zz\":\"MR:p1\"}}");
        assertInvalid(match, "{\"pairs\":{\"ML:p1\":\"zz\"}}");
        assertInvalid(match, "{\"pairs\":{\"ML:p1\":\"MR:p2\",\"ML:p2\":\"MR:p2\"}}");
    }

    @Test
    void orderScoresTheShareOfItemsInTheRightPlace() throws Exception {
        ActivityContent order = content(ActivityType.ORDER, "{\"items\":[{\"id\":\"i1\",\"text\":\"I\"},{\"id\":\"i2\",\"text\":\"like\"},{\"id\":\"i3\",\"text\":\"cats\"},{\"id\":\"i4\",\"text\":\"a lot\"}]}");

        assertThat(score(order, "{\"itemIds\":[\"OI:i1\",\"OI:i2\",\"OI:i3\",\"OI:i4\"]}").fraction()).isEqualTo(1);
        assertThat(score(order, "{\"itemIds\":[\"OI:i1\",\"OI:i2\",\"OI:i4\",\"OI:i3\"]}").fraction()).isEqualTo(0.5);
        assertThat(score(order, "{\"itemIds\":[\"OI:i2\",\"OI:i1\",\"OI:i4\",\"OI:i3\"]}").fraction()).isEqualTo(0);
    }

    @Test
    void orderMustBeACompletePermutation() throws Exception {
        ActivityContent order = content(ActivityType.ORDER, "{\"items\":[{\"id\":\"i1\",\"text\":\"a\"},{\"id\":\"i2\",\"text\":\"b\"},{\"id\":\"i3\",\"text\":\"c\"}]}");

        assertInvalid(order, "{\"itemIds\":[\"OI:i1\",\"OI:i2\"]}");
        assertInvalid(order, "{\"itemIds\":[\"OI:i1\",\"OI:i2\",\"OI:i2\"]}");
        assertInvalid(order, "{\"itemIds\":[\"OI:i1\",\"OI:i2\",\"zz\"]}");
    }

    // ── NUMERIC ───────────────────────────────────────────────────────────────

    @Test
    void numericIsRightWithinTheToleranceIncludingTheEdgeAndFloatingPointNoise() throws Exception {
        ActivityContent numeric = content(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":0.3,\"tolerance\":0.05,\"unit\":\"m\"}");

        assertThat(score(numeric, "{\"value\":0.3}").fraction()).isEqualTo(1);
        assertThat(score(numeric, "{\"value\":0.35}").fraction()).as("đúng biên").isEqualTo(1);
        assertThat(score(numeric, "{\"value\":0.2499}").fraction()).isEqualTo(0);
        ActivityContent exact = content(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":0.3,\"tolerance\":0}");
        assertThat(score(exact, "{\"value\":" + (0.1 + 0.2) + "}").fraction()).as("0.1 + 0.2 so với 0.3").isEqualTo(1);
        ActivityScorer.Result wrong = score(numeric, "{\"value\":9}");
        assertThat(wrong.feedback().at("/correct/value").asDouble()).isEqualTo(0.3);
        assertThat(wrong.feedback().at("/correct/unit").asText()).isEqualTo("m");
    }

    @Test
    void numericRefusesNonNumbers() throws Exception {
        ActivityContent numeric = content(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":3,\"tolerance\":0}");

        assertInvalid(numeric, "{}");
        assertInvalid(numeric, "{\"value\":null}");
        assertInvalid(numeric, "{\"value\":\"ba\"}");
        assertInvalid(numeric, "{\"value\":[3]}");
    }

    // ── Không chấm ────────────────────────────────────────────────────────────

    @Test
    void contentAndFlashcardsAreDoneWhenSubmitted() throws Exception {
        JsonNode anything = mapper.readTree("{}");
        ActivityContent page = content(ActivityType.CONTENT, "{\"blocks\":[" + TEXT + "]}");
        ActivityContent cards = content(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"a\",\"back\":\"b\"}]}");

        assertThat(scorer.score(page, anything, ActivityScorerTest::token).fraction()).isEqualTo(1);
        assertThat(scorer.score(cards, anything, ActivityScorerTest::token).fraction()).isEqualTo(1);
    }

    @Test
    void flashcardsAcceptAgainWithRealCardIdsOnlyAndStillScoreFull() throws Exception {
        ActivityContent cards = content(ActivityType.FLASHCARD, "{\"cards\":[{\"id\":\"c1\",\"front\":\"a\",\"back\":\"b\"},{\"id\":\"c2\",\"front\":\"x\",\"back\":\"y\"}]}");
        ActivityContent.Flashcards flash = (ActivityContent.Flashcards) cards;

        assertThat(scorer.score(cards, mapper.readTree("{\"again\":[\"c2\"]}"), ActivityScorerTest::token).fraction()).isEqualTo(1);
        assertThat(scorer.flashcardAgain(flash, mapper.readTree("{}"))).isEmpty();
        assertThat(scorer.flashcardAgain(flash, mapper.readTree("{\"again\":[]}"))).isEmpty();
        assertThat(scorer.flashcardAgain(flash, mapper.readTree("{\"again\":[\"c2\",\"c2\",\"c1\"]}"))).containsExactlyInAnyOrder("c1", "c2");
        // Id không còn trong bản xuất bản (thẻ vừa bị xoá): bỏ qua, không làm hỏng cả lần nộp.
        assertThat(scorer.flashcardAgain(flash, mapper.readTree("{\"again\":[\"nope\",\"c1\"]}"))).containsExactly("c1");
        assertThat(scorer.score(cards, mapper.readTree("{\"again\":[\"nope\"]}"), ActivityScorerTest::token).fraction()).isEqualTo(1);
        assertInvalid(cards, "{\"again\":[null]}");
        assertInvalid(cards, "{\"again\":\"c1\"}");
        assertInvalid(cards, "{\"junk\":1}");
        assertInvalid(cards, "[]");
        assertInvalid(cards, "null");
    }

    @Test
    void nonScoredTypesAcceptOnlyAnEmptyObjectSoNoJunkIsStored() throws Exception {
        ActivityContent page = content(ActivityType.CONTENT, "{\"blocks\":[" + TEXT + "]}");

        assertInvalid(page, "{\"junk\":\"x\"}");
        assertInvalid(page, "[]");
        assertInvalid(page, "\"x\"");
        assertInvalid(page, "null");
    }

    @Test
    void whitespaceOfAnyKindAndZeroWidthCharactersDoNotMakeACorrectAnswerWrong() throws Exception {
        ActivityContent fill = content(ActivityType.FILL_BLANK, "{\"text\":\"{{1}}\",\"blanks\":[{\"answers\":[\"Hà Nội\"]}]}");

        // NBSP (bàn phím iOS hay chèn), khoảng trắng rộng U+3000, ký tự rộng bằng 0 giữa các chữ, tab.
        for (String typed : new String[]{"Hà\u00A0Nội", "\u3000Hà Nội\u3000", "Hà \u200BNội", "Hà\tNội", "Hà\u202FNội"}) {
            assertThat(score(fill, "{\"answers\":[" + mapper.writeValueAsString(typed) + "]}").fraction()).as(typed).isEqualTo(1);
        }
    }

    @Test
    void controlCharactersInAFillAnswerAreRefusedBecauseTheyCannotBeStored() throws Exception {
        ActivityContent fill = content(ActivityType.FILL_BLANK, "{\"text\":\"{{1}}\",\"blanks\":[{\"answers\":[\"go\"]}]}");

        assertInvalid(fill, "{\"answers\":[\"\\u0000\"]}");
        assertInvalid(fill, "{\"answers\":[\"a\\nb\"]}");
    }

    @Test
    void theNumericNoiseAllowanceDoesNotGrowWithTheMagnitude() throws Exception {
        ActivityContent big = content(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":1000000000,\"tolerance\":0}");

        assertThat(score(big, "{\"value\":1000000000}").fraction()).isEqualTo(1);
        assertThat(score(big, "{\"value\":1000000001}").fraction()).as("lệch 1 ở 1e9 với sai số 0 là sai").isEqualTo(0);
    }

    // ── DIALOGUE ──────────────────────────────────────────────────────────────

    private ActivityContent dialogue() throws Exception {
        return content(ActivityType.DIALOGUE, "{\"partnerName\":\"Lily\",\"turns\":["
                + "{\"id\":\"t1\",\"speaker\":\"PARTNER\",\"text\":\"Hi\"},"
                + "{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true},{\"id\":\"b\",\"text\":\"Y\"}]},"
                + "{\"id\":\"t3\",\"speaker\":\"PARTNER\",\"text\":\"Cake?\"},"
                + "{\"id\":\"t4\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"P\"},{\"id\":\"b\",\"text\":\"Q\",\"correct\":true}]}],"
                + "\"explanation\":\"vì X\"}");
    }

    @Test
    void dialogueScoresTheShareOfRightTurnsAndRevealsTheAnswersAfterwards() throws Exception {
        ActivityContent dialogue = dialogue();

        assertThat(score(dialogue, "{\"choices\":{\"t2\":\"a\",\"t4\":\"b\"}}").fraction()).isEqualTo(1);
        ActivityScorer.Result half = score(dialogue, "{\"choices\":{\"t2\":\"a\",\"t4\":\"a\"}}");
        assertThat(half.fraction()).isCloseTo(0.5, within(1e-9));
        assertThat(half.feedback().at("/results/t2").asBoolean()).isTrue();
        assertThat(half.feedback().at("/results/t4").asBoolean()).isFalse();
        assertThat(half.feedback().at("/correct/choices/t4").asText()).isEqualTo("b");
        assertThat(half.feedback().get("explanation").asText()).isEqualTo("vì X");
        assertThat(score(dialogue, "{\"choices\":{\"t2\":\"b\",\"t4\":\"a\"}}").fraction()).isEqualTo(0);
    }

    @Test
    void dialogueRejectsAnAnswerThatDoesNotMatchTheScript() throws Exception {
        ActivityContent dialogue = dialogue();

        assertInvalid(dialogue, "{}");
        assertInvalid(dialogue, "{\"choices\":null}");
        assertInvalid(dialogue, "{\"choices\":{\"t2\":\"a\"}}");
        assertInvalid(dialogue, "{\"choices\":{\"t2\":\"a\",\"t4\":\"b\",\"t1\":\"a\"}}");
        assertInvalid(dialogue, "{\"choices\":{\"t2\":\"a\",\"t3\":\"b\"}}");
        assertInvalid(dialogue, "{\"choices\":{\"t2\":\"a\",\"t4\":\"zz\"}}");
        assertInvalid(dialogue, "{\"choices\":{\"t2\":\"a\",\"t4\":null}}");
        assertInvalid(dialogue, "{\"choices\":{\"t2\":\"a\",\"t4\":\"b\"},\"extra\":1}");
    }

    // ── WRITING ───────────────────────────────────────────────────────────────

    @Test
    void writingIsAcceptedNotGradedAndRejectsBadText() throws Exception {
        ActivityContent writing = content(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "]}");

        ActivityScorer.Result ok = score(writing, "{\"text\":\"My name is An.\\nI am nine.\"}");
        assertThat(ok.fraction()).isEqualTo(1);
        assertThat(ok.feedback().isEmpty()).isTrue();
        assertInvalid(writing, "{}");
        assertInvalid(writing, "{\"text\":null}");
        assertInvalid(writing, "{\"text\":\"   \"}");
        assertInvalid(writing, "{\"text\":\"a\\u0000b\"}");
        assertInvalid(writing, "{\"text\":\"" + "x".repeat(6001) + "\"}");
        assertThat(score(writing, "{\"text\":\"" + "x".repeat(6000) + "\"}").fraction()).isEqualTo(1);
        assertInvalid(writing, "{\"text\":\"a\",\"extra\":1}");
    }

    // ── SPEAKING (B18) ────────────────────────────────────────────────────────

    @Test
    void speakingOnlyAcceptsAnEmptyAnswerBecauseTheRealScoreComesFromTheStoredScores() throws Exception {
        ActivityContent speaking = content(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"Hello\"}]}");
        ActivityScorer.Result result = score(speaking, "{}");
        assertThat(result.fraction()).isZero();
        assertThat(result.feedback().isEmpty()).isTrue();
        // Client không tự gửi điểm hay lời đọc được.
        assertInvalid(speaking, "{\"score\":100}");
        assertInvalid(speaking, "{\"text\":\"Hello\"}");
        assertInvalid(speaking, "[]");
        assertThat(scorer.unanswered(ActivityType.SPEAKING).fraction()).isZero();
    }

    @Test
    void spriteKeyBoQuaDauVaGachNoi() {
        assertThat(ActivityScorer.spriteKey("Rô-bốt")).isEqualTo(ActivityScorer.spriteKey("Robot"));
        assertThat(ActivityScorer.spriteKey(" Mèo ")).isEqualTo(ActivityScorer.spriteKey("mèo"));
        assertThat(ActivityScorer.spriteKey("Đạn")).isEqualTo("dan");
        assertThat(ActivityScorer.spriteKey("Cá mập")).isNotEqualTo(ActivityScorer.spriteKey("Cá heo"));
    }
}
