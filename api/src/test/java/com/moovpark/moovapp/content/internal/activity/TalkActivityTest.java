package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.TalkTasks;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Loại bài TALK (nói tự do, Nhóm 15): mã hoá và kiểm từng dạng, chấm (chỉ ghi "đã làm"), khung bản dịch. */
class TalkActivityTest {

    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Describe your favourite place.\"}";
    private static final List<String> CAMBRIDGE = List.of("CAMBRIDGE_PRE_A1_STARTERS", "CAMBRIDGE_A1_MOVERS", "CAMBRIDGE_A2_FLYERS", "CAMBRIDGE_A2_KEY", "CAMBRIDGE_B1_PRELIMINARY");

    private final ObjectMapper mapper = new ObjectMapper();
    private final ActivityCodec codec = new ActivityCodec(mapper, Validation.buildDefaultValidatorFactory().getValidator());
    private final ActivityScorer scorer = new ActivityScorer(mapper);

    private static String talk(String rubric, String taskType, String extra) {
        return "{\"rubric\":\"" + rubric + "\",\"taskType\":\"" + taskType + "\",\"prompt\":[" + TEXT + "],\"prepSeconds\":30,\"talkSeconds\":60" + extra + "}";
    }

    private ActivityCodec.Parsed parse(String content) throws Exception {
        return codec.parse(ActivityType.TALK, mapper.readTree(content));
    }

    private void assertInvalid(String content, String part) {
        assertThatThrownBy(() -> parse(content)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("ACTIVITY_INVALID");
            assertThat(e.getMessage()).contains(part);
        });
    }

    private void assertAnswerInvalid(ActivityContent content, String answer) {
        assertThatThrownBy(() -> scorer.score(content, mapper.readTree(answer), (purpose, id) -> id))
                .as(answer).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ANSWER_INVALID"));
    }

    @Test
    void everyRubricAndTaskTypePairOfTheContractIsAccepted() throws Exception {
        for (String rubric : CAMBRIDGE) {
            for (String task : List.of("ANSWER_QUESTION", "DESCRIBE_PICTURE", "TELL_STORY", "DISCUSSION")) {
                parse(talk(rubric, task, ""));
            }
        }
        for (String task : List.of("IELTS_PART_1", "IELTS_PART_2", "IELTS_PART_3")) {
            parse(talk("IELTS_ACADEMIC", task, ""));
        }
        for (String task : List.of("TOEIC_S_DESCRIBE_PICTURE", "TOEIC_S_RESPOND", "TOEIC_S_RESPOND_WITH_INFO", "TOEIC_S_OPINION")) {
            parse(talk("TOEIC_SW", task, ""));
        }
        assertThat(TalkTasks.picture("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE")).isTrue();
        assertThat(TalkTasks.picture("CAMBRIDGE_A2_FLYERS", "TELL_STORY")).isTrue();
        assertThat(TalkTasks.picture("TOEIC_SW", "TOEIC_S_OPINION")).isFalse();
    }

    @Test
    void wrongPairsReadAloudAndTheOtherIeltsNameAreRefused() {
        assertInvalid(talk("TOEIC_SW", "IELTS_PART_1", ""), "dạng đề nói");
        assertInvalid(talk("IELTS_GENERAL", "IELTS_PART_1", ""), "dạng đề nói");
        assertInvalid(talk("IELTS", "IELTS_PART_1", ""), "dạng đề nói");
        assertInvalid(talk("TOEIC_SW", "TOEIC_S_READ_ALOUD", ""), "dạng đề nói");
        assertInvalid(talk("CAMBRIDGE_A2_KEY", "EMAIL", ""), "dạng đề nói");
    }

    @Test
    void fieldLimitsAreEnforced() throws Exception {
        String ok = talk("IELTS_ACADEMIC", "IELTS_PART_2", "");
        parse(ok.replace("\"prepSeconds\":30", "\"prepSeconds\":0").replace("\"talkSeconds\":60", "\"talkSeconds\":5"));
        parse(ok.replace("\"prepSeconds\":30", "\"prepSeconds\":180").replace("\"talkSeconds\":60", "\"talkSeconds\":180"));
        assertInvalid(ok.replace("\"prepSeconds\":30", "\"prepSeconds\":-1"), "prepSeconds");
        assertInvalid(ok.replace("\"prepSeconds\":30", "\"prepSeconds\":181"), "prepSeconds");
        assertInvalid(ok.replace("\"prepSeconds\":30,", ""), "prepSeconds");
        assertInvalid(ok.replace("\"talkSeconds\":60", "\"talkSeconds\":4"), "talkSeconds");
        assertInvalid(ok.replace("\"talkSeconds\":60", "\"talkSeconds\":181"), "talkSeconds");
        assertInvalid(ok.replace("[" + TEXT + "]", "[]"), "prompt");
        assertInvalid(ok.replace("[" + TEXT + "]", "[" + (TEXT + ",").repeat(10) + TEXT + "]"), "prompt");
        assertInvalid(ok.replace("[" + TEXT + "]", "[{\"type\":\"SAY\",\"text\":\"Hi\"}]"), "SAY");
        assertInvalid(talk("IELTS_ACADEMIC", "IELTS_PART_2", ",\"cues\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\",\"g\"]"), "cues");
        assertInvalid(talk("IELTS_ACADEMIC", "IELTS_PART_2", ",\"cues\":[\"" + "x".repeat(201) + "\"]"), "cues");
        assertInvalid(talk("TOEIC_SW", "TOEIC_S_RESPOND", ",\"info\":[" + (TEXT + ",").repeat(10) + TEXT + "]"), "info");
        assertInvalid(talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", ",\"visualFacts\":\"" + "x".repeat(2001) + "\""), "visualFacts");
        assertInvalid(talk("TOEIC_SW", "TOEIC_S_RESPOND", ",\"answer\":\"x\""), "answer");
    }

    @Test
    void cuesBelongToTheIeltsPart2CardOnlyAndEmptyOptionalsAreDropped() throws Exception {
        assertInvalid(talk("IELTS_ACADEMIC", "IELTS_PART_1", ",\"cues\":[\"where it is\"]"), "IELTS phần 2");
        JsonNode card = parse(talk("IELTS_ACADEMIC", "IELTS_PART_2", ",\"cues\":[\"  where it is  \",\" \",\"why\"]")).json();
        assertThat(card.path("cues")).extracting(JsonNode::asText).containsExactly("where it is", "why");
        JsonNode bare = parse(talk("IELTS_ACADEMIC", "IELTS_PART_1", ",\"cues\":[],\"info\":[],\"visualFacts\":\"  \"")).json();
        assertThat(bare.has("cues") || bare.has("info") || bare.has("visualFacts")).isFalse();
    }

    @Test
    void aPictureTaskMayBeSavedBeforeThePictureAndMediaRefsCoverPromptAndInfo() throws Exception {
        parse(talk("TOEIC_SW", "TOEIC_S_DESCRIBE_PICTURE", ""));
        UUID image = UUID.randomUUID();
        UUID audio = UUID.randomUUID();
        ActivityContent content = parse(talk("TOEIC_SW", "TOEIC_S_RESPOND_WITH_INFO", ",\"info\":[{\"type\":\"AUDIO\",\"mediaId\":\"" + audio + "\"}]")
                .replace("[" + TEXT + "]", "[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\"}]")).content();
        assertThat(content.mediaRefs()).containsExactly(new ActivityContent.MediaRef(image, "IMAGE"), new ActivityContent.MediaRef(audio, "AUDIO"));
    }

    @Test
    void theAnswerOnlySaysHowLongTheStudentSpoke() throws Exception {
        ActivityContent content = parse(talk("IELTS_ACADEMIC", "IELTS_PART_1", "")).content();
        for (String good : new String[] {"{\"done\":true,\"seconds\":1}", "{\"done\":true,\"seconds\":60}", "{\"done\":true,\"seconds\":65}"}) {
            ActivityScorer.Result result = scorer.score(content, mapper.readTree(good), (purpose, id) -> id);
            assertThat(result.fraction()).isEqualTo(1);
            assertThat(result.feedback()).isEmpty();
        }
        for (String bad : new String[] {"{}", "null", "{\"done\":true}", "{\"seconds\":5}", "{\"done\":false,\"seconds\":5}", "{\"done\":\"true\",\"seconds\":5}", "{\"done\":1,\"seconds\":5}",
                "{\"done\":true,\"seconds\":0}", "{\"done\":true,\"seconds\":-3}", "{\"done\":true,\"seconds\":66}", "{\"done\":true,\"seconds\":5.5}", "{\"done\":true,\"seconds\":\"5\"}",
                "{\"done\":true,\"seconds\":null}", "{\"done\":true,\"seconds\":99999999999}", "{\"done\":true,\"seconds\":5,\"audio\":\"x\"}", "{\"text\":\"hello\"}"}) {
            assertAnswerInvalid(content, bad);
        }
    }

    @Test
    void talkIsNeitherScoredNorHintedAndATranslationKeepsItsShape() throws Exception {
        assertThat(ActivityType.TALK.scored()).isFalse();
        assertThat(ActivityType.TALK.hintable()).isFalse();
        JsonNode base = parse(talk("IELTS_ACADEMIC", "IELTS_PART_2", ",\"cues\":[\"where\",\"why\"],\"visualFacts\":\"A park\"")).json();
        assertThat(HintContexts.build(codec.read(ActivityType.TALK, base), null).correctAnswer()).isEmpty();
        String vi = talk("IELTS_ACADEMIC", "IELTS_PART_2", ",\"cues\":[\"ở đâu\",\"vì sao\"]").replace("Describe your favourite place.", "Tả nơi em thích nhất.");
        assertThat(ActivitySkeletons.sameAs(base, parse(vi).json())).isTrue();
        // Đổi giờ nói, bớt ý gợi hay đổi dạng đề là lệch khung.
        assertThat(ActivitySkeletons.sameAs(base, parse(vi.replace("\"talkSeconds\":60", "\"talkSeconds\":90")).json())).isFalse();
        assertThat(ActivitySkeletons.sameAs(base, parse(vi.replace("\"ở đâu\",", "")).json())).isFalse();
        assertThat(ActivitySkeletons.sameAs(base, parse(vi.replace("IELTS_PART_2", "IELTS_PART_3").replace(",\"cues\":[\"ở đâu\",\"vì sao\"]", "")).json())).isFalse();
    }
}
