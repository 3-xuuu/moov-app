package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActivityCodecTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());

    private JsonNode json(String text) throws Exception {
        return mapper.readTree(text);
    }

    private ActivityCodec.Parsed parse(ActivityType type, String text) throws Exception {
        return codec.parse(type, json(text));
    }

    private void assertInvalid(ActivityType type, String text, String expectedPart) {
        assertThatThrownBy(() -> parse(type, text)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("ACTIVITY_INVALID");
            assertThat(e.getMessage()).contains(expectedPart);
        });
    }

    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Chọn đáp án $x^2$\"}";

    /**
     * Hình hội thoại ai-service trả (activity-generate.ts, DIALOGUE): id lượt t1.., id câu chọn a.., audio và lời của lượt học sinh là null, lượt nhân vật có options rỗng,
     * ở đúng các trần của nó (20 lượt, 100, 300, 300, 1000 ký tự). Luật của codec không được chặt hơn luật bên AI, nếu không bài AI sinh bị từ chối lúc lưu.
     */
    @Test
    void aDialogueInTheShapeAndAtTheLimitsOfTheAiServiceIsAccepted() throws Exception {
        StringBuilder turns = new StringBuilder();
        for (int i = 1; i <= 20; i++) {
            if (i > 1) {
                turns.append(',');
            }
            if (i % 2 == 1) {
                turns.append("{\"id\":\"t").append(i).append("\",\"speaker\":\"PARTNER\",\"text\":\"").append("p".repeat(300)).append("\",\"audioMediaId\":null,\"options\":[]}");
            } else {
                turns.append("{\"id\":\"t").append(i).append("\",\"speaker\":\"STUDENT\",\"text\":null,\"audioMediaId\":null,\"options\":[")
                        .append("{\"id\":\"a\",\"text\":\"").append("a".repeat(300)).append("\",\"correct\":false},")
                        .append("{\"id\":\"b\",\"text\":\"b\",\"correct\":true},{\"id\":\"c\",\"text\":\"c\",\"correct\":false},{\"id\":\"d\",\"text\":\"d\",\"correct\":false}]}");
            }
        }
        ActivityCodec.Parsed parsed = parse(ActivityType.DIALOGUE, "{\"partnerName\":\"" + "n".repeat(100) + "\",\"turns\":[" + turns + "],\"explanation\":\"" + "e".repeat(1000) + "\"}");
        assertThat(parsed.json().path("turns")).hasSize(20);
        // Mở đầu bằng lượt học sinh và kết thúc bằng lượt học sinh cũng được (ai-service không đòi nhân vật nói trước hay sau).
        parse(ActivityType.DIALOGUE, "{\"partnerName\":\"Anna\",\"turns\":[{\"id\":\"t1\",\"speaker\":\"STUDENT\",\"text\":null,\"audioMediaId\":null,\"options\":["
                + "{\"id\":\"a\",\"text\":\"Hi\",\"correct\":true},{\"id\":\"b\",\"text\":\"Bye\",\"correct\":false}]},"
                + "{\"id\":\"t2\",\"speaker\":\"PARTNER\",\"text\":\"Hello!\",\"audioMediaId\":null,\"options\":[]}],\"explanation\":\"Chào hỏi.\"}");
    }

    // ── Hợp lệ: mỗi loại một ví dụ ────────────────────────────────────────────

    @Test
    void everyTypeAcceptsAWellFormedExample() throws Exception {
        UUID image = UUID.randomUUID();
        parse(ActivityType.CONTENT, "{\"blocks\":[" + TEXT + ",{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\",\"alt\":\"mèo\"},"
                + "{\"type\":\"GRAPH\",\"expressions\":[\"x^2\",\"sin(x)\"],\"xMin\":-5,\"xMax\":5,\"yMin\":-2,\"yMax\":10}]}");
        parse(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"},{\"front\":\"dog\",\"back\":\"chó\",\"audioMediaId\":\"" + UUID.randomUUID() + "\"}]}");
        parse(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\",\"correct\":false}]}");
        parse(ActivityType.FILL_BLANK, "{\"text\":\"I {{1}} to {{2}}.\",\"blanks\":[{\"answers\":[\"go\",\"went\"]},{\"answers\":[\"school\"],\"caseSensitive\":true}]}");
        parse(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"cat\",\"right\":\"mèo\"},{\"id\":\"p2\",\"left\":\"dog\",\"right\":\"chó\"}]}");
        parse(ActivityType.ORDER, "{\"items\":[{\"id\":\"i1\",\"text\":\"I\"},{\"id\":\"i2\",\"text\":\"like\"},{\"id\":\"i3\",\"text\":\"cats\"}]}");
        parse(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":3.14,\"tolerance\":0.01,\"unit\":\"cm\"}");
    }

    // ── Thẻ từ vựng (B14) ─────────────────────────────────────────────────────

    @Test
    void flashcardsGetAStableIdFromTheFrontAndKeepAnIdTheTeacherAlreadyHas() throws Exception {
        ActivityCodec.Parsed parsed = parse(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"  Giraffe \",\"back\":\"hươu cao cổ\",\"phonetic\":\" /dʒəˈrɑːf/ \",\"example\":\"  \"},"
                + "{\"id\":\"keepme\",\"front\":\"whale\",\"back\":\"cá voi\"}]}");
        JsonNode cards = parsed.json().get("cards");
        assertThat(cards.get(0).get("id").asText()).isEqualTo(ActivityCodec.cardId("giraffe")).hasSize(10);
        assertThat(cards.get(0).get("front").asText()).isEqualTo("Giraffe");
        assertThat(cards.get(0).get("phonetic").asText()).isEqualTo("/dʒəˈrɑːf/");
        assertThat(cards.get(0).get("example").isNull()).isTrue(); // chỉ khoảng trắng: coi như không có
        assertThat(cards.get(1).get("id").asText()).isEqualTo("keepme");
        // Lưu lại bản đã chuẩn hoá cho đúng id cũ, kể cả khi mặt trước đổi: id ổn định, không suy lại.
        ActivityCodec.Parsed edited = codec.parse(ActivityType.FLASHCARD, json("{\"cards\":[{\"id\":\"keepme\",\"front\":\"whales\",\"back\":\"cá voi\"}]}"));
        assertThat(edited.json().at("/cards/0/id").asText()).isEqualTo("keepme");
    }

    @Test
    void aFlashcardSavedBeforeB14WithoutAnIdStillReadsWithTheSameDerivedId() throws Exception {
        JsonNode stored = json("{\"cards\":[{\"front\":\"Cat\",\"back\":\"mèo\"}]}");
        ActivityContent.Flashcards a = (ActivityContent.Flashcards) codec.read(ActivityType.FLASHCARD, stored);
        ActivityContent.Flashcards b = (ActivityContent.Flashcards) codec.read(ActivityType.FLASHCARD, stored);
        assertThat(a.cards().get(0).id()).isEqualTo(b.cards().get(0).id()).isEqualTo(ActivityCodec.cardId("cat"));
    }

    @Test
    void aNewCardWhoseDerivedIdIsTakenGetsAFreeIdInsteadOfFailingTheWholeSave() throws Exception {
        // Thẻ A đổi tên "cat" thành "dog" nhưng giữ id cũ; thêm thẻ mới "cat" (id trống) không được nổ vì id suy ra trùng id cũ.
        String old = ActivityCodec.cardId("cat");
        ActivityCodec.Parsed parsed = parse(ActivityType.FLASHCARD, "{\"cards\":[{\"id\":\"" + old + "\",\"front\":\"dog\",\"back\":\"chó\"},{\"front\":\"cat\",\"back\":\"mèo\"}]}");
        assertThat(parsed.json().at("/cards/0/id").asText()).isEqualTo(old);
        assertThat(parsed.json().at("/cards/1/id").asText()).isNotEqualTo(old).matches("[a-z0-9]{1,12}");
        // Cùng từ hai lần (bài cũ trước B14, hay giáo viên cố tình): vẫn lưu được, hai id khác nhau.
        ActivityCodec.Parsed twice = parse(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"run\",\"back\":\"chạy\"},{\"front\":\" RUN \",\"back\":\"điều hành\"}]}");
        assertThat(twice.json().at("/cards/0/id").asText()).isNotEqualTo(twice.json().at("/cards/1/id").asText());
        // Lưu lại bản đã có id thì id giữ nguyên (ổn định).
        assertThat(codec.parse(ActivityType.FLASHCARD, twice.json()).json()).isEqualTo(twice.json());
    }

    @Test
    void aFrontThatNormalisesToNothingIsRefusedSoTheNotebookAlwaysHasAKey() throws Exception {
        assertInvalid(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"\u00A0\u2007\u202F\",\"back\":\"x\"}]}", "không có chữ nào");
    }

    @Test
    void flashcardsRejectATermThatIsTooLongOnceNormalisedAndMalformedIds() throws Exception {
        assertInvalid(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"" + "\uFDFA".repeat(20) + "\",\"back\":\"x\"}]}", "quá dài");
        assertInvalid(ActivityType.FLASHCARD, "{\"cards\":[{\"id\":\"a\",\"front\":\"cat\",\"back\":\"mèo\"},{\"id\":\"a\",\"front\":\"dog\",\"back\":\"chó\"}]}", "id thẻ bị trùng");
        assertInvalid(ActivityType.FLASHCARD, "{\"cards\":[{\"id\":\"Bad Id!\",\"front\":\"cat\",\"back\":\"mèo\"}]}", "id");
        assertInvalid(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\",\"phonetic\":\"" + "x".repeat(101) + "\"}]}", "phonetic");
    }

    @Test
    void theNormalisedJsonCanBeReadBackToTheSameContent() throws Exception {
        ActivityCodec.Parsed parsed = parse(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},"
                + "{\"id\":\"b\",\"text\":\"2\",\"correct\":false}],\"multiple\":false,\"explanation\":\"  vì 1 + 0  \"}");

        assertThat(codec.read(ActivityType.MCQ, parsed.json())).isEqualTo(parsed.content());
        assertThat(parsed.json().get("explanation").asText()).isEqualTo("vì 1 + 0");
        // Khối nhận diện loại bằng "type" khi đọc lại.
        assertThat(parsed.json().at("/prompt/0/type").asText()).isEqualTo("TEXT");
    }

    @Test
    void videoLinksAreStoredInCanonicalForm() throws Exception {
        ActivityCodec.Parsed parsed = parse(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"VIDEO\",\"url\":\"https://youtu.be/dQw4w9WgXcQ?si=zzz\"}]}");

        assertThat(parsed.json().at("/blocks/0/url").asText()).isEqualTo("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
    }

    // ── Không hợp lệ ──────────────────────────────────────────────────────────

    @Test
    void unknownFieldsAreRefusedInsteadOfSilentlyDropped() {
        // Gõ nhầm "correct" thành "corect": nếu bị bỏ lặng lẽ, đáp án đúng sẽ mất mà không ai biết.
        assertInvalid(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"corect\":true},{\"id\":\"b\",\"text\":\"2\"}]}", "định dạng");
        assertInvalid(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"anwser\":3,\"tolerance\":0}", "định dạng");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"SCRIPT\",\"code\":\"x\"}]}", "định dạng");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"markdown\":\"thiếu type\"}]}", "định dạng");
    }

    @Test
    void mcqNeedsExactlyTheRightNumberOfCorrectOptions() {
        String prompt = "\"prompt\":[" + TEXT + "]";
        assertInvalid(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"1\"},{\"id\":\"b\",\"text\":\"2\"}]}", "ít nhất một đáp án đúng");
        assertInvalid(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\",\"correct\":true}]}", "chỉ được có đúng một");
        assertInvalid(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"a\",\"text\":\"2\"}]}", "id đáp án bị trùng");
        assertInvalid(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true}]}", "options");
    }

    @Test
    void fillBlankPlaceholdersMustMatchTheAnswers() {
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I {{1}} to {{3}}.\",\"blanks\":[{\"answers\":[\"go\"]},{\"answers\":[\"x\"]}]}", "chỗ trống");
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I {{1}} to {{1}}.\",\"blanks\":[{\"answers\":[\"go\"]},{\"answers\":[\"x\"]}]}", "chỗ trống");
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I go to school.\",\"blanks\":[{\"answers\":[\"go\"]}]}", "chỗ trống");
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I {{1}} to {{2}}.\",\"blanks\":[{\"answers\":[\"go\"]}]}", "chỗ trống");
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I {{1}}.\",\"blanks\":[{\"answers\":[]}]}", "answers");
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I {{1}}.\",\"blanks\":[{\"answers\":[\"  \"]}]}", "answers");
    }

    @Test
    void matchAndOrderRefuseAmbiguousOrDuplicateItems() {
        assertInvalid(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"a\",\"right\":\"X\"},{\"id\":\"p2\",\"left\":\"b\",\"right\":\"x\"}]}", "vế phải bị trùng");
        assertInvalid(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"a\",\"right\":\"X\"},{\"id\":\"p1\",\"left\":\"b\",\"right\":\"Y\"}]}", "id cặp bị trùng");
        assertInvalid(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"a\",\"right\":\"X\"}]}", "pairs");
        assertInvalid(ActivityType.ORDER, "{\"items\":[{\"id\":\"i1\",\"text\":\"the\"},{\"id\":\"i2\",\"text\":\"The\"}]}", "nội dung mục bị trùng");
        assertInvalid(ActivityType.ORDER, "{\"items\":[{\"id\":\"i1\",\"text\":\"a\"},{\"id\":\"i1\",\"text\":\"b\"}]}", "id mục bị trùng");
        assertInvalid(ActivityType.ORDER, "{\"items\":[{\"id\":\"BAD ID\",\"text\":\"a\"},{\"id\":\"i2\",\"text\":\"b\"}]}", "id");
    }

    @Test
    void numericToleranceCannotBeNegative() {
        assertInvalid(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":3,\"tolerance\":-0.1}", "tolerance");
        assertInvalid(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"tolerance\":0}", "answer");
        assertInvalid(ActivityType.NUMERIC, "{\"prompt\":[" + TEXT + "],\"answer\":\"ba\",\"tolerance\":0}", "định dạng");
    }

    @Test
    void blocksAreChecked() {
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[]}", "blocks");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"  \"}]}", "markdown");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"VIDEO\",\"url\":\"https://evil.com/x\"}]}", "YouTube hoặc Vimeo");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"VIDEO\",\"url\":\"javascript:alert(1)\"}]}", "YouTube hoặc Vimeo");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"IMAGE\"}]}", "mediaId");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"GRAPH\",\"expressions\":[\"x; alert(1)\"],\"xMin\":-1,\"xMax\":1,\"yMin\":-1,\"yMax\":1}]}", "expressions");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"GRAPH\",\"expressions\":[\"x\"],\"xMin\":5,\"xMax\":1,\"yMin\":-1,\"yMax\":1}]}", "khoảng giá trị");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"" + "x".repeat(4001) + "\"}]}", "markdown");
    }

    @Test
    void mediaReferencesAreCollectedWithTheirExpectedKind() throws Exception {
        UUID image = UUID.randomUUID();
        UUID audio = UUID.randomUUID();
        UUID cardImage = UUID.randomUUID();
        UUID leftImage = UUID.randomUUID();

        assertThat(parse(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\"},{\"type\":\"AUDIO\",\"mediaId\":\"" + audio + "\"}]}").content().mediaRefs())
                .containsExactly(new ActivityContent.MediaRef(image, "IMAGE"), new ActivityContent.MediaRef(audio, "AUDIO"));
        assertThat(parse(ActivityType.FLASHCARD, "{\"cards\":[{\"front\":\"a\",\"back\":\"b\",\"imageMediaId\":\"" + cardImage + "\"}]}").content().mediaRefs())
                .containsExactly(new ActivityContent.MediaRef(cardImage, "IMAGE"));
        assertThat(parse(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"a\",\"leftImageMediaId\":\"" + leftImage + "\",\"right\":\"X\"},{\"id\":\"p2\",\"left\":\"b\",\"right\":\"Y\"}]}").content().mediaRefs())
                .containsExactly(new ActivityContent.MediaRef(leftImage, "IMAGE"));
    }

    @Test
    void aHugePlaceholderNumberIsA400NotA500() {
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I {{99999999999}}\",\"blanks\":[{\"answers\":[\"go\"]}]}", "chỗ trống");
        assertInvalid(ActivityType.FILL_BLANK, "{\"text\":\"I {{1000}}\",\"blanks\":[{\"answers\":[\"go\"]}]}", "chỗ trống");
    }

    @Test
    void graphExpressionsMustFollowTheSmallGrammar() throws Exception {
        for (String ok : new String[]{"x^2", "sin(x) + cos(2*x)", "sqrt(abs(x))", "2.5*x - 1", "pi*x", "e^x", "log(x, 10)", "atan(x)/2"}) {
            parse(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"GRAPH\",\"expressions\":[\"" + ok + "\"],\"xMin\":-5,\"xMax\":5,\"yMin\":-5,\"yMax\":5}]}");
        }
        for (String bad : new String[]{"x.constructor", "alert(1)", "window", "x y z", "((", "x)", "()", "constructor(x)", "1.", ".5", "x;1"}) {
            assertThat(ActivityCodec.validExpression(bad)).as(bad).isFalse();
        }
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"GRAPH\",\"expressions\":[\"alert(1)\"],\"xMin\":-5,\"xMax\":5,\"yMin\":-5,\"yMax\":5}]}", "biểu thức");
    }

    @Test
    void graphRangesAreCappedSoTheBrowserCannotOverflow() {
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"GRAPH\",\"expressions\":[\"x\"],\"xMin\":-1e308,\"xMax\":1e308,\"yMin\":-1,\"yMax\":1}]}", "khoảng giá trị");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"GRAPH\",\"expressions\":[\"x\"],\"xMin\":-1,\"xMax\":1,\"yMin\":0,\"yMax\":2000000}]}", "khoảng giá trị");
    }

    @Test
    void lookAlikeTextsCountAsDuplicatesIncludingUnicodeForms() {
        String prompt = "\"prompt\":[" + TEXT + "]";
        // "Hà" dựng sẵn và "Ha" + dấu huyền rời nhìn y hệt nhau.
        assertInvalid(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"H\u00e0\",\"correct\":true},{\"id\":\"b\",\"text\":\"Ha\u0300 \"}]}", "nội dung đáp án bị trùng");
        assertInvalid(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"cat\",\"right\":\"X\"},{\"id\":\"p2\",\"left\":\" CAT\",\"right\":\"Y\"}]}", "vế trái bị trùng");
        assertInvalid(ActivityType.MATCH, "{\"pairs\":[{\"id\":\"p1\",\"left\":\"a\",\"right\":\"H\u00e0\"},{\"id\":\"p2\",\"left\":\"b\",\"right\":\"Ha\u0300\"}]}", "vế phải bị trùng");
        assertInvalid(ActivityType.ORDER, "{\"items\":[{\"id\":\"i1\",\"text\":\"\uff21\"},{\"id\":\"i2\",\"text\":\"a\"}]}", "nội dung mục bị trùng");
    }

    @Test
    void errorMessagesNameTheFieldAndNeverLeakInternalClassNames() {
        assertThatThrownBy(() -> parse(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"corect\":true},{\"id\":\"b\",\"text\":\"2\"}]}"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getMessage()).doesNotContain("com.moovpark").doesNotContain("class ").doesNotContain("Unrecognized");
                    assertThat(e.getMessage()).contains("options");
                });
    }

    // ── DIALOGUE ──────────────────────────────────────────────────────────────

    private static final String DIALOGUE = """
            {"partnerName":" Cô Lily ","turns":[
              {"id":"t1","speaker":"PARTNER","text":" Good morning! "},
              {"id":"t2","speaker":"STUDENT","options":[{"id":"a","text":" I would like a cake. ","correct":true},{"id":"b","text":"Yes, I am."}]}]}""";

    @Test
    void dialogueIsNormalisedOnSave() throws Exception {
        ActivityCodec.Parsed parsed = parse(ActivityType.DIALOGUE, DIALOGUE);

        assertThat(parsed.json().get("partnerName").asText()).isEqualTo("Cô Lily");
        assertThat(parsed.json().at("/turns/0/text").asText()).isEqualTo("Good morning!");
        assertThat(parsed.json().at("/turns/1/options/0/text").asText()).isEqualTo("I would like a cake.");
        assertThat(ActivityType.DIALOGUE.scored()).isTrue();
    }

    @Test
    void dialogueRejectsAScriptThatCannotBePlayedOrScored() throws Exception {
        String partner = "{\"id\":\"t1\",\"speaker\":\"PARTNER\",\"text\":\"Hi\"}";
        String student = "{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true},{\"id\":\"b\",\"text\":\"Y\"}]}";
        String head = "{\"partnerName\":\"Lily\",\"turns\":[";

        assertInvalid(ActivityType.DIALOGUE, head + partner + "," + partner + "]}", "id lượt bị trùng");
        assertInvalid(ActivityType.DIALOGUE, head + partner + ",{\"id\":\"t3\",\"speaker\":\"PARTNER\",\"text\":\"Bye\"}]}", "ít nhất một lượt của học sinh");
        assertInvalid(ActivityType.DIALOGUE, head + "{\"id\":\"t1\",\"speaker\":\"PARTNER\"}," + student + "]}", "phải có lời");
        assertInvalid(ActivityType.DIALOGUE, head + "{\"id\":\"t1\",\"speaker\":\"PARTNER\",\"text\":\"Hi\",\"options\":[{\"id\":\"a\",\"text\":\"X\"}]}," + student + "]}", "không có đáp án để chọn");
        assertInvalid(ActivityType.DIALOGUE, head + partner + ",{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"text\":\"Tôi nói trước\",\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true},{\"id\":\"b\",\"text\":\"Y\"}]}]}", "không có lời hay audio sẵn");
        assertInvalid(ActivityType.DIALOGUE, head + partner + ",{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true}]}]}", "2 đến 4 câu");
        assertInvalid(ActivityType.DIALOGUE, head + partner + ",{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"X\"},{\"id\":\"b\",\"text\":\"Y\"}]}]}", "đúng một câu đúng");
        assertInvalid(ActivityType.DIALOGUE, head + partner + ",{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true},{\"id\":\"b\",\"text\":\"Y\",\"correct\":true}]}]}", "đúng một câu đúng");
        assertInvalid(ActivityType.DIALOGUE, head + partner + ",{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true},{\"id\":\"b\",\"text\":\" x \"}]}]}", "nội dung câu chọn của lượt t2 bị trùng");
        assertInvalid(ActivityType.DIALOGUE, head + partner + ",{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true},{\"id\":\"a\",\"text\":\"Y\"}]}]}", "id câu chọn của lượt t2 bị trùng");
        assertInvalid(ActivityType.DIALOGUE, head + partner + "," + student + "," + student.replace("t2", "t5") + "]}", "cần một lời của nhân vật ở giữa");
        assertInvalid(ActivityType.DIALOGUE, head + partner + "," + student + "],\"nhanVat\":\"x\"}", "định dạng");
        assertInvalid(ActivityType.DIALOGUE, head + "{\"id\":\"t1\",\"speaker\":\"ROBOT\",\"text\":\"Hi\"}," + student + "]}", "định dạng");
    }

    @Test
    void optionsThatDifferOnlyByCaseAreDifferentAnswersToChooseFrom() throws Exception {
        String prompt = "\"prompt\":[" + TEXT + "]";
        parse(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"AABB\"},{\"id\":\"b\",\"text\":\"AaBb\",\"correct\":true},{\"id\":\"c\",\"text\":\"aabb\"}]}");
        parse(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"hà nội\"},{\"id\":\"b\",\"text\":\"Hà Nội\",\"correct\":true}]}");
        assertInvalid(ActivityType.MCQ, "{" + prompt + ",\"options\":[{\"id\":\"a\",\"text\":\"Co  2\"},{\"id\":\"b\",\"text\":\" Co 2\",\"correct\":true}]}", "nội dung đáp án bị trùng");
    }

    // ── WRITING ───────────────────────────────────────────────────────────────

    @Test
    void writingAcceptsAPromptAndAnOptionalWordHint() throws Exception {
        ActivityCodec.Parsed parsed = parse(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "],\"maxWords\":50}");

        assertThat(parsed.json().get("maxWords").asInt()).isEqualTo(50);
        assertThat(ActivityType.WRITING.scored()).isFalse();
        parse(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "]}");
        assertInvalid(ActivityType.WRITING, "{\"prompt\":[]}", "prompt");
        assertInvalid(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "],\"maxWords\":0}", "maxWords");
        assertInvalid(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "],\"maxWord\":5}", "định dạng");
    }

    @Test
    void writingMayAskForAMinimumNumberOfWordsUpToTheMaximum() throws Exception {
        assertThat(parse(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "],\"minWords\":100}").json().get("minWords").asInt()).isEqualTo(100);
        parse(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "],\"minWords\":50,\"maxWords\":50}");
        // Bài cũ không có trường này: JSON lưu lại phải y như trước, không thì khoá đã xuất bản hiện "có thay đổi".
        assertThat(parse(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "]}").json().has("minWords")).isFalse();
        assertInvalid(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "],\"minWords\":51,\"maxWords\":50}", "số từ tối thiểu");
        assertInvalid(ActivityType.WRITING, "{\"prompt\":[" + TEXT + "],\"minWords\":2001}", "minWords");
    }

    // ── SPEAKING (B18) ────────────────────────────────────────────────────────

    @Test
    void speakingNeedsDistinctSentencesAndKeepsThemTrimmed() throws Exception {
        UUID voice = UUID.randomUUID();
        ActivityCodec.Parsed parsed = parse(ActivityType.SPEAKING, "{\"prompt\":[" + TEXT + "],\"sentences\":[{\"id\":\"s1\",\"text\":\"  I like cats  \",\"audioMediaId\":\"" + voice
                + "\"},{\"id\":\"s2\",\"text\":\"She goes to school\"}]}");
        assertThat(parsed.json().at("/sentences/0/text").asText()).isEqualTo("I like cats");
        assertThat(ActivityType.SPEAKING.scored()).isTrue();
        assertThat(parsed.content().mediaRefs()).extracting(ActivityContent.MediaRef::kind).contains("AUDIO");
        parse(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"Hello\"}]}"); // prompt tuỳ chọn
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[]}", "sentences");
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"Hi\"},{\"id\":\"s1\",\"text\":\"Bye\"}]}", "id");
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"Hi there\"},{\"id\":\"s2\",\"text\":\"hi  THERE\"}]}", "câu");
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"   \"}]}", "text");
        // Câu có chữ số không chấm được: cả bài đều vậy thì chặn, còn một câu chấm được thì cho lưu.
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"I have 3 cats\"}]}", "chữ số");
        parse(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"I have 3 cats\"},{\"id\":\"s2\",\"text\":\"I like cats\"}]}");
        // Đoạn dài: tới 1000 ký tự và 150 từ (trần của máy chấm).
        parse(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"" + "x".repeat(1000) + "\"}]}");
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"" + "x".repeat(1001) + "\"}]}", "text");
        parse(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"" + "cat ".repeat(150) + "\"}]}");
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"" + "cat ".repeat(151) + "\"}]}", "150 từ");
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"S 1\",\"text\":\"Hi\"}]}", "id");
        StringBuilder many = new StringBuilder("{\"sentences\":[");
        for (int i = 0; i < 21; i++) {
            many.append(i == 0 ? "" : ",").append("{\"id\":\"s").append(i).append("\",\"text\":\"Sentence ").append(i).append("\"}");
        }
        assertInvalid(ActivityType.SPEAKING, many.append("]}").toString(), "sentences");
        assertInvalid(ActivityType.SPEAKING, "{\"sentences\":[{\"id\":\"s1\",\"text\":\"Hi\",\"correct\":true}]}", "định dạng");
    }

    @Test
    void optionsAndItemsMayCarryAPictureAndASoundAndAVideoBlockIsALinkOrAFile() throws Exception {
        String image = "11111111-1111-1111-1111-111111111111";
        String sound = "22222222-2222-2222-2222-222222222222";
        String video = "33333333-3333-3333-3333-333333333333";
        ActivityCodec.Parsed mcq = parse(ActivityType.MCQ, "{\"prompt\":[{\"type\":\"VIDEO\",\"mediaId\":\"" + video + "\"}],\"options\":[{\"id\":\"a\",\"text\":\"A\",\"correct\":true,\"imageMediaId\":\""
                + image + "\",\"audioMediaId\":\"" + sound + "\"},{\"id\":\"b\",\"text\":\"B\",\"correct\":false}]}");
        assertThat(mcq.content().mediaRefs()).extracting(ActivityContent.MediaRef::kind).containsExactly("VIDEO", "IMAGE", "AUDIO");
        assertThat(mcq.json().at("/options/0/audioMediaId").asText()).isEqualTo(sound);
        assertThat(mcq.json().at("/options/1").has("imageMediaId")).isFalse();
        ActivityCodec.Parsed passage = parse(ActivityType.PASSAGE, "{\"blocks\":[" + TEXT + "],\"questions\":[{\"id\":\"q1\",\"kind\":\"TFNG\",\"prompt\":\"P\",\"answer\":\"TRUE\",\"imageMediaId\":\"" + image + "\"}]}");
        assertThat(passage.content().mediaRefs()).extracting(ActivityContent.MediaRef::kind).containsExactly("IMAGE");

        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"VIDEO\",\"url\":\"https://youtu.be/dQw4w9WgXcQ\",\"mediaId\":\"" + video + "\"}]}", "đúng một trong hai");
        assertInvalid(ActivityType.CONTENT, "{\"blocks\":[{\"type\":\"VIDEO\"}]}", "đúng một trong hai");
    }

    @Test
    void fillBlankMatchAndOrderMayCarryAPictureInTheirPromptAndTheMediaIsLinked() throws Exception {
        String image = "{\"type\":\"IMAGE\",\"mediaId\":\"11111111-1111-1111-1111-111111111111\",\"alt\":\"hình\"}";
        ActivityCodec.Parsed fill = parse(ActivityType.FILL_BLANK, "{\"prompt\":[" + image + "],\"text\":\"Cần số {{1}}.\",\"blanks\":[{\"answers\":[\"4\"]}]}");
        assertThat(fill.json().at("/prompt/0/type").asText()).isEqualTo("IMAGE");
        assertThat(fill.content().mediaRefs()).extracting(ActivityContent.MediaRef::id).containsExactly(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        ActivityCodec.Parsed match = parse(ActivityType.MATCH, "{\"prompt\":[" + image + "],\"pairs\":[{\"id\":\"p1\",\"left\":\"A\",\"right\":\"1\"},{\"id\":\"p2\",\"left\":\"B\",\"right\":\"2\"}]}");
        assertThat(match.content().mediaRefs()).hasSize(1);
        ActivityCodec.Parsed order = parse(ActivityType.ORDER, "{\"prompt\":[" + image + "],\"items\":[{\"id\":\"a\",\"text\":\"một\"},{\"id\":\"b\",\"text\":\"hai\"}]}");
        assertThat(order.content().mediaRefs()).hasSize(1);
        // Không có đề bài thì không sinh trường prompt (nội dung cũ giữ nguyên dạng).
        ActivityCodec.Parsed plain = parse(ActivityType.ORDER, "{\"items\":[{\"id\":\"a\",\"text\":\"một\"},{\"id\":\"b\",\"text\":\"hai\"}]}");
        assertThat(plain.json().has("prompt")).isFalse();
        assertThat(parse(ActivityType.ORDER, "{\"prompt\":[],\"items\":[{\"id\":\"a\",\"text\":\"một\"},{\"id\":\"b\",\"text\":\"hai\"}]}").json().has("prompt")).isFalse();
    }
}
