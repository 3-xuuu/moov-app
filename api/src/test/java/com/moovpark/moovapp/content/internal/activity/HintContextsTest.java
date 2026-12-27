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
    void anOptionThatDiffersOnlyByCaseMayBeNamedButTheAnswerItselfMayNot() throws Exception {
        HintContexts.Built mcq = HintContexts.build(content(ActivityType.MCQ, "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Kiểu gen dị hợp?\"}],\"multiple\":false,\"options\":["
                + "{\"id\":\"a\",\"text\":\"AABB\",\"correct\":false},{\"id\":\"b\",\"text\":\"AaBb\",\"correct\":true},{\"id\":\"c\",\"text\":\"aabb\",\"correct\":false}]}"), null);
        assertThat(mcq.leakTerms()).isEmpty();
        assertThat(mcq.exactTerms()).containsExactly("AaBb");
        assertThat(HintContexts.leaksExactly("aabb không có alen trội, em xem lại nhé", mcq.exactTerms())).isFalse();
        assertThat(HintContexts.leaksExactly("Đáp án là AaBb.", mcq.exactTerms())).isTrue();
        assertThat(HintContexts.leaksExactly("Kiểu AaBbCc thì khác", mcq.exactTerms())).isFalse();
        assertThat(HintContexts.leaksExactly("Khí (Co) hay (CO)?", List.of("CO"))).isTrue();
        assertThat(HintContexts.leaksExactly("Nhìn lại (Co) nhé", List.of("CO"))).isFalse();
        assertThat(HintContexts.leaksExactly(null, List.of("CO"))).isFalse();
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
        assertThat(List.of(ActivityType.MCQ, ActivityType.FILL_BLANK, ActivityType.NUMERIC, ActivityType.MATCH, ActivityType.ORDER, ActivityType.PASSAGE, ActivityType.DIALOGUE))
                .allMatch(ActivityType::hintable);
        // Bài dự án (H1) gợi ý theo tiêu chí còn thiếu.
        assertThat(List.of(ActivityType.APP_BUILDER, ActivityType.BLOCK_STAGE, ActivityType.BLOCK_JR)).allMatch(ActivityType::hintable).allMatch(ActivityType::project);
        assertThat(HintContexts.project(content(ActivityType.MCQ, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Mèo\",\"correct\":true},{\"id\":\"b\",\"text\":\"Chó\"}]}"), null, null)).isNull();
    }

    @Test
    void passageAndDialogueKeepThePassageAndPartnerLinesAsPromptAndTheCorrectRepliesAsLeakTerms() throws Exception {
        String passageJson = "{\"blocks\":[" + TEXT + "],\"questions\":["
                + "{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"Con gì kêu meo?\",\"options\":[{\"id\":\"a\",\"text\":\"Con mèo\",\"correct\":true},{\"id\":\"b\",\"text\":\"Con chó\",\"correct\":false}]},"
                + "{\"id\":\"q2\",\"kind\":\"TFNG\",\"prompt\":\"Bài nói về mèo.\",\"answer\":\"TRUE\"},"
                + "{\"id\":\"q3\",\"kind\":\"FILL\",\"prompt\":\"Con ___ kêu meo.\",\"answers\":[\"mèo\",\"miu\"]}]}";
        HintContexts.Built passage = HintContexts.build(content(ActivityType.PASSAGE, passageJson), null);
        assertThat(passage.question()).contains("Chọn đáp án đúng").contains("Con gì kêu meo?").contains("Con ___ kêu meo.");
        assertThat(passage.correctAnswer()).isEqualTo("Con mèo; TRUE; mèo");
        assertThat(passage.leakTerms()).containsExactly("Con mèo", "mèo", "miu");
        assertThat(HintContexts.leaks(false, "Đáp án là con mèo nhé", passage.leakTerms())).isTrue();

        String dialogueJson = "{\"partnerName\":\"Bin\",\"turns\":["
                + "{\"id\":\"t1\",\"speaker\":\"PARTNER\",\"text\":\"Xin chào, bạn tên gì?\"},"
                + "{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"Mình tên Na\",\"correct\":true},{\"id\":\"b\",\"text\":\"Tạm biệt\",\"correct\":false}]}]}";
        HintContexts.Built dialogue = HintContexts.build(content(ActivityType.DIALOGUE, dialogueJson), null);
        assertThat(dialogue.question()).isEqualTo("Xin chào, bạn tên gì?");
        assertThat(dialogue.correctAnswer()).isEqualTo("Mình tên Na");
        assertThat(dialogue.leakTerms()).containsExactly("Mình tên Na");
        assertThat(HintContexts.leaks(false, "Em hãy nói mình tên Na nhé", dialogue.leakTerms())).isTrue();
    }

    /** H1: tóm tắt Sân khấu Khối chỉ có số đếm và opcode đúng dạng; tên nhân vật em đặt (có thể là tên, số điện thoại) không đi tới AI. */
    @Test
    void aStageSummaryHasCountsAndOpcodesButNoSpriteNames() throws Exception {
        ActivityContent stage = content(ActivityType.BLOCK_STAGE, "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho **mèo** chạy\"}],"
                + "\"rubric\":{\"requiredSprites\":[\"Mèo\"],\"requiredOpcodes\":[\"motion_movesteps\"],\"requiredEvents\":[\"event_whenflagclicked\"],\"minBlocks\":3},"
                + "\"explanation\":\"EXPL-secret\"}");
        var facts = mapper.readTree("{\"sprites\":[\"Bé Na 0912345678\",\"Mèo\"],\"opcodes\":{\"motion_movesteps\":2,\"bad key<script>\":1,\"looks_say\":0},\"blocks\":5}");
        var checks = mapper.createArrayNode();
        checks.addObject().put("kind", "EVENT").put("name", "event_whenflagclicked").put("ok", false);
        HintContexts.Project project = HintContexts.project(stage, facts, checks);
        assertThat(project.content().path("prompt").asText()).isEqualTo("Cho mèo chạy");
        assertThat(project.content().path("rubric").path("requiredSprites").get(0).asText()).isEqualTo("Mèo");
        assertThat(project.summary().path("sprites").asInt()).isEqualTo(2);
        assertThat(project.summary().path("blocks").asInt()).isEqualTo(5);
        assertThat(project.summary().path("opcodes").toString()).isEqualTo("{\"motion_movesteps\":2}");
        assertThat(project.summary().path("checks").get(0).path("ok").asBoolean()).isFalse();
        assertThat(project.content().toString() + project.summary()).doesNotContain("0912345678").doesNotContain("Bé Na").doesNotContain("EXPL-secret");
    }

    @Test
    void aStageSummaryCarriesTheScrubbedBlockTreeWhenPresent() throws Exception {
        ActivityContent stage = content(ActivityType.BLOCK_STAGE, "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Cho mèo chạy\"}],"
                + "\"rubric\":{\"requiredSprites\":[\"Mèo\"],\"requiredOpcodes\":[\"motion_movesteps\"],\"requiredEvents\":[],\"minBlocks\":0}}");
        var facts = mapper.readTree("{\"sprites\":[\"Mèo\"],\"opcodes\":{\"motion_movesteps\":1},\"blocks\":1,\"block_tree\":{\"format\":\"moov-block-tree-v1\",\"truncated\":false,\"targets\":[{\"id\":\"sprite_1\",\"kind\":\"sprite\",\"scripts\":[{\"opcode\":\"motion_movesteps\"}]}]}}");
        HintContexts.Project project = HintContexts.project(stage, facts, null);
        assertThat(project.summary().path("block_tree").path("format").asText()).isEqualTo("moov-block-tree-v1");
        assertThat(project.summary().at("/block_tree/targets/0/scripts/0/opcode").asText()).isEqualTo("motion_movesteps");
    }

    @Test
    void aJrSummaryHasPagesSpritesAndOpcodes() throws Exception {
        ActivityContent jr = content(ActivityType.BLOCK_JR, "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Hai trang\"}],"
                + "\"rubric\":{\"minSprites\":2,\"minPages\":2,\"requiredOpcodes\":[\"hop\"],\"minBlocks\":4}}");
        var facts = mapper.readTree("{\"pages\":1,\"sprites\":[\"Na\"],\"opcodes\":{\"onflag\":1,\"forward\":3,\"Forward_X\":2},\"blocks\":4}");
        HintContexts.Project project = HintContexts.project(jr, facts, null);
        assertThat(project.content().path("rubric").path("minPages").asInt()).isEqualTo(2);
        assertThat(project.summary().path("pages").asInt()).isEqualTo(1);
        assertThat(project.summary().path("sprites").asInt()).isEqualTo(1);
        assertThat(project.summary().path("opcodes").toString()).isEqualTo("{\"forward\":3,\"onflag\":1}");
        assertThat(project.summary().path("checks").isArray()).isTrue();
        assertThat(project.summary().toString()).doesNotContain("\"Na\"");
    }

}
