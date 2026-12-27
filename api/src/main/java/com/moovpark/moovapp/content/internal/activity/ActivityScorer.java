package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.JrInspector;
import com.moovpark.moovapp.content.Sb3Inspector;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Chấm điểm phía server (AGENTS.md, quy tắc 6: học sinh không bao giờ thấy đáp án trước khi nộp, và điểm không bao giờ do
 * client tính). Nhận nội dung có đáp án và câu trả lời của học sinh, trả điểm từ 0 đến 1 kèm "phản hồi": đáp án đúng và lời
 * giải, chỉ trả về SAU khi nộp.
 *
 * <p>Điểm của từng loại: MCQ và NUMERIC là đúng hoặc sai; FILL_BLANK và MATCH tính theo tỉ lệ chỗ đúng; ORDER theo tỉ lệ mục
 * đứng đúng vị trí. Loại không chấm (CONTENT, FLASHCARD) luôn là 1: nộp nghĩa là đã xem xong.</p>
 *
 * <p>Câu trả lời sai định dạng (id lạ, thiếu chỗ trống, trùng) là 400 {@code ANSWER_INVALID}, không phải điểm 0: nó cho thấy
 * client lỗi hoặc bị can thiệp, và không nên bị tính là một lần làm bài.</p>
 */
@Component
public class ActivityScorer {

    /** @param feedback {@code correct} (đáp án đúng), {@code results} (đúng sai từng chỗ, nếu có) và {@code explanation} */
    public record Result(double fraction, ObjectNode feedback) {
    }

    record McqAnswer(List<String> optionIds) {
    }

    /** Thẻ em bấm "Ôn lại" (B14). Vắng hoặc rỗng là em nhớ hết. */
    record FlashcardAnswer(List<String> again) {
    }

    record FillAnswer(List<String> answers) {
    }

    record MatchAnswer(Map<String, String> pairs) {
    }

    record OrderAnswer(List<String> itemIds) {
    }

    record NumericAnswer(Double value) {
    }

    record WritingAnswer(String text) {
    }

    /** Nói tự do (Nhóm 15): em đã nói xong sau {@code seconds} giây. Giữ JsonNode để không nhận "5", 5.5 hay 1 thay cho true (Jackson mặc định tự ép kiểu). */
    record TalkAnswer(JsonNode done, JsonNode seconds) {
    }

    /** Đồng hồ của trình duyệt dừng trễ vài nhịp so với giờ nói: cho dư chừng này giây. */
    private static final int TALK_GRACE_SECONDS = 5;

    record TfngAnswer(String value) {
    }

    /** Bài đọc kèm câu con (B25): id câu con sang câu trả lời của câu đó ({@code {optionIds}}, {@code {value}} hay {@code {text}}); câu vắng là chưa trả lời. */
    record PassageAnswer(Map<String, JsonNode> answers) {
    }

    /** Dự án em nộp cho Xưởng App (B28): thiết kế và khối, cùng hình với dự án mẫu. */
    record AppAnswer(JsonNode design, JsonNode blocks) {
    }

    /** Mã và đầu ra từng test của bài lập trình bằng chữ (B27): {@code outputs[i]} là đầu ra của test thứ i (null khi mã lỗi hay quá giờ). */
    record CodeTextAnswer(String code, List<String> outputs) {
    }

    /** Chương trình học sinh nộp cho bài lập trình Robot (B24): cây khối, cùng hình với lời giải mẫu. */
    record CodeGridAnswer(List<GridRunner.Node> program) {
    }

    /** @param choices id lượt của học sinh sang id câu đã chọn */
    record DialogueAnswer(Map<String, String> choices) {
    }

    private static final int MAX_TEXT = 200;
    private static final int MAX_WRITING = 6_000;
    // Số đơn vị ulp được bù khi so số thực, để 0.1 + 0.2 so với 0.3 không bị chấm sai vì làm tròn nhị phân.
    private static final int NOISE_ULPS = 8;
    // Khoảng trắng thật sự của người dùng: Unicode Z (kể cả NBSP mà bàn phím iOS hay chèn), khoảng trắng ASCII và ký tự rộng bằng 0.
    private static final Pattern SPACES = Pattern.compile("[\\p{Z}\\s\\u200B-\\u200D\\u2060\\uFEFF]+");

    private final ObjectMapper mapper;

    ActivityScorer(ObjectMapper base) {
        // Trường lạ trong câu trả lời bị từ chối, như với nội dung bài: client gõ sai tên trường thì phải biết.
        this.mapper = base.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    /**
     * @param tokenOf id mờ của mục MATCH và ORDER theo (mục đích, id mục): xem {@link ActivityTokens}. Học sinh gửi và nhận
     *                token, không bao giờ là id của giáo viên
     * @throws ApiException 400 {@code ANSWER_INVALID}
     */
    public Result score(ActivityContent content, JsonNode answer, BiFunction<String, String, String> tokenOf) {
        return switch (content) {
            case ActivityContent.Page page -> done(requireEmpty(answer));
            case ActivityContent.Flashcards cards -> {
                flashcardAgain(cards, answer);
                yield done(null);
            }
            case ActivityContent.Mcq mcq -> scoreMcq(mcq, read(answer, McqAnswer.class));
            case ActivityContent.FillBlank fill -> scoreFill(fill, read(answer, FillAnswer.class));
            case ActivityContent.Match match -> scoreMatch(match, read(answer, MatchAnswer.class), tokenOf);
            case ActivityContent.Order order -> scoreOrder(order, read(answer, OrderAnswer.class), tokenOf);
            case ActivityContent.Numeric numeric -> scoreNumeric(numeric, read(answer, NumericAnswer.class));
            case ActivityContent.Dialogue dialogue -> scoreDialogue(dialogue, read(answer, DialogueAnswer.class));
            case ActivityContent.Writing writing -> acceptWriting(read(answer, WritingAnswer.class));
            case ActivityContent.Talk talk -> acceptTalk(talk, read(answer, TalkAnswer.class));
            case ActivityContent.CodeGrid grid -> scoreCodeGrid(grid, read(answer, CodeGridAnswer.class));
            case ActivityContent.Passage passage -> scoreQuestions(passage.questions(), passage.explanation(), read(answer, PassageAnswer.class));
            case ActivityContent.Listening listening -> scoreListening(listening, read(answer, PassageAnswer.class));
            case ActivityContent.CodeText code -> scoreCodeText(code, read(answer, CodeTextAnswer.class));
            case ActivityContent.AppBuilder app -> scoreAppBuilder(app, read(answer, AppAnswer.class));
            case ActivityContent.Stage stage -> scoreStage(stage, read(answer, Sb3Inspector.Facts.class));
            case ActivityContent.Jr jr -> scoreJr(jr, read(answer, JrInspector.Facts.class));
            // Luyện nói (B18): điểm do AI chấm TỪNG CÂU và lưu ở speaking_scores; nộp bài chỉ gửi {}. Điểm thật do learning đọc từ bảng đó (không tin client).
            case ActivityContent.Speaking speaking -> {
                requireEmpty(answer);
                yield new Result(0.0, mapper.createObjectNode());
            }
        };
    }

    /**
     * Bài chưa trả lời lúc hết giờ hay nộp đề thi: loại chấm điểm được 0 điểm, loại không chấm (CONTENT, FLASHCARD, WRITING) tính
     * là đã qua (như khi nộp bình thường). Không có đáp án đúng trong phản hồi: học sinh chưa làm thì không có gì để so.
     */
    public Result unanswered(ActivityType type) {
        ObjectNode feedback = mapper.createObjectNode();
        feedback.put("unanswered", true);
        return new Result(type.scored() ? 0 : 1, feedback);
    }

    /** Bài nghe chưa trả lời: như {@link #unanswered}, kèm lời băng và file để em nghe lại khi đề cho xem đáp án (không có đáp án câu nào). */
    public Result unansweredListening(ActivityContent.Listening listening) {
        Result result = unanswered(ActivityType.LISTENING);
        putListening(result.feedback(), listening);
        return result;
    }

    /** Lời băng và id file. Id được đổi thành URL ký mỗi lần ĐỌC kết quả ({@code PublishedCourses.signListeningAudio}): URL ký có hạn nên không lưu. */
    private static void putListening(JsonNode feedback, ActivityContent.Listening listening) {
        ObjectNode out = (ObjectNode) feedback;
        var script = out.putArray("script");
        listening.script().forEach(line -> script.addObject().put("speaker", line.speaker()).put("text", line.text()));
        if (listening.audioMediaId() != null) {
            out.put("audioMediaId", listening.audioMediaId().toString());
        }
    }

    // ── Từng loại ─────────────────────────────────────────────────────────────

    /**
     * Chấm bài đọc kèm câu con (B25): mỗi câu con đúng hoặc sai, điểm theo tỉ lệ câu con đúng. Câu vắng trong câu trả lời là chưa trả lời (tính sai): đề thi nộp
     * từng phần là bình thường. Id câu con lạ hay câu trả lời sai định dạng của dạng câu đó là 400 {@code ANSWER_INVALID}. Phản hồi có đúng sai từng câu con và
     * đáp án đúng, chỉ trả sau khi nộp.
     */
    private Result scoreQuestions(List<ActivityContent.Passage.Question> questions, String explanation, PassageAnswer answer) {
        Map<String, JsonNode> given = require(answer.answers(), "answers");
        Set<String> ids = questions.stream().map(ActivityContent.Passage.Question::id).collect(Collectors.toSet());
        if (!ids.containsAll(given.keySet())) {
            throw invalid("có câu con không tồn tại");
        }
        ObjectNode results = mapper.createObjectNode();
        ObjectNode correct = mapper.createObjectNode();
        int right = 0;
        for (ActivityContent.Passage.Question q : questions) {
            JsonNode value = given.get(q.id());
            boolean ok = false;
            ObjectNode expected = correct.putObject(q.id());
            switch (q.kind()) {
                case MCQ -> {
                    List<String> correctIds = q.options().stream().filter(ActivityContent.Passage.Option::correct).map(ActivityContent.Passage.Option::id).toList();
                    expected.set("optionIds", strings(correctIds));
                    if (value != null) {
                        List<String> chosen = require(read(value, McqAnswer.class).optionIds(), "optionIds");
                        Set<String> chosenSet = new HashSet<>(chosen);
                        Set<String> valid = q.options().stream().map(ActivityContent.Passage.Option::id).collect(Collectors.toSet());
                        if (chosenSet.size() != chosen.size() || !valid.containsAll(chosenSet) || (!q.multiple() && chosen.size() > 1)) {
                            throw invalid("đáp án chọn của câu con " + q.id() + " không hợp lệ");
                        }
                        ok = !chosen.isEmpty() && chosenSet.equals(new HashSet<>(correctIds));
                    }
                }
                case TFNG -> {
                    expected.put("value", q.answer().name());
                    if (value != null) {
                        String picked = require(read(value, TfngAnswer.class).value(), "value");
                        if (java.util.Arrays.stream(ActivityContent.Passage.Tfng.values()).noneMatch(t -> t.name().equals(picked))) {
                            throw invalid("đáp án của câu con " + q.id() + " phải là TRUE, FALSE hoặc NOT_GIVEN");
                        }
                        ok = q.answer().name().equals(picked);
                    }
                }
                case FILL -> {
                    expected.set("answers", strings(q.answers()));
                    if (value != null) {
                        String text = require(read(value, WritingAnswer.class).text(), "text");
                        if (text.length() > MAX_TEXT || text.chars().anyMatch(c -> Character.isISOControl(c) && c != '\t')) {
                            throw invalid("câu trả lời của câu con " + q.id() + " quá dài hoặc có ký tự không hợp lệ");
                        }
                        ok = q.answers().stream().anyMatch(accepted -> same(accepted, text, q.caseSensitive()));
                    }
                }
            }
            results.put(q.id(), ok);
            if (ok) {
                right++;
            }
        }
        ObjectNode feedback = feedback(explanation);
        feedback.set("results", results);
        feedback.set("correct", correct);
        return new Result(questions.isEmpty() ? 0 : (double) right / questions.size(), feedback);
    }

    /** Bài nghe: câu con chấm như bài đọc; SAU KHI NỘP phản hồi kèm lời băng và file (trước đó máy chủ không gửi lời băng). Đề thi giấu cả phản hồi khi luật {@code showAnswers} chưa cho xem. */
    private Result scoreListening(ActivityContent.Listening listening, PassageAnswer answer) {
        Result result = scoreQuestions(listening.questions(), listening.explanation(), answer);
        putListening(result.feedback(), listening);
        return result;
    }

    /**
     * Chấm Xưởng App (B28), tất định: kiểm dự án em nộp bằng {@link AppProjects} (sai luật là 400, như câu trả lời sai định dạng) rồi chấm rubric. Điểm là tỉ lệ điều kiện đạt.
     * Phản hồi liệt kê từng điều kiện (rubric công khai với em) và số khối.
     */
    private Result scoreAppBuilder(ActivityContent.AppBuilder app, AppAnswer answer) {
        AppProjects.Checked project;
        try {
            project = AppProjects.check(answer.design(), answer.blocks(), app.imageMediaIds().stream().map(java.util.UUID::toString).collect(Collectors.toSet()),
                    app.audioMediaIds().stream().map(java.util.UUID::toString).collect(Collectors.toSet()));
        } catch (AppProjects.Invalid e) {
            throw invalid(e.getMessage());
        }
        List<AppProjects.RubricCheck> checks = AppProjects.rubric(project, app.rubric().requiredComponents(), app.rubric().requiredEvents(), app.rubric().minBlocks());
        ObjectNode feedback = feedback(app.explanation());
        ArrayNode list = feedback.putArray("checks");
        long ok = checks.stream().filter(AppProjects.RubricCheck::ok).count();
        for (AppProjects.RubricCheck check : checks) {
            ObjectNode node = list.addObject();
            node.put("kind", check.kind());
            node.put("name", check.name());
            node.put("ok", check.ok());
        }
        feedback.put("blocks", project.blockCount());
        return new Result(checks.isEmpty() ? 1.0 : (double) ok / checks.size(), feedback);
    }

    /**
     * Chấm Sân khấu Khối (S1), tất định: {@code facts} do server đọc từ file {@code .sb3} em đã lưu ({@code Sb3Inspector}), KHÔNG phải do client gửi: đường nộp chung {@code /attempts}
     * từ chối loại này, chỉ {@code learning.ProjectAttempts} (gọi từ {@code workshop}) chấm. Điểm là tỉ lệ điều kiện rubric đạt (mỗi sprite, mỗi khối, mỗi sự kiện bắt buộc và "đủ số khối"
     * nếu {@code minBlocks > 0}; không có điều kiện thì 1). Phản hồi liệt kê từng điều kiện (rubric công khai với em) và số khối.
     */
    /**
     * Khoá so tên nhân vật: không phân biệt hoa thường, dấu tiếng Việt, dấu gạch và khoảng trắng. Sân Khấu Khối đặt tên tiếng Việt cho nhân vật thư viện ("Robot" thành "Rô-bốt"),
     * nên em làm đúng đề mà tên không khớp từng chữ thì không được tính.
     */
    static String spriteKey(String name) {
        String plain = Normalizer.normalize(name.strip().toLowerCase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD);
        return plain.replaceAll("[^\\p{L}\\p{N}]|\\p{M}", "");
    }

    private Result scoreStage(ActivityContent.Stage stage, Sb3Inspector.Facts facts) {
        ActivityContent.Stage.Rubric rubric = stage.rubric();
        ObjectNode feedback = feedback(stage.explanation());
        ArrayNode list = feedback.putArray("checks");
        int total = 0;
        int ok = 0;
        java.util.Set<String> sprites = facts.sprites().stream().map(ActivityScorer::spriteKey).collect(Collectors.toSet());
        for (String sprite : rubric.requiredSprites()) {
            boolean passed = sprites.contains(spriteKey(sprite));
            ok += check(list, "SPRITE", sprite, passed);
            total++;
        }
        if (rubric.minSprites() > 0) {
            // Đếm nhân vật, không so tên: đúng cho mọi ngôn ngữ của khoá (em đặt tên theo ngôn ngữ của mình).
            ok += check(list, "SPRITES", String.valueOf(rubric.minSprites()), facts.sprites().size() >= rubric.minSprites());
            total++;
        }
        for (String opcode : rubric.requiredOpcodes()) {
            ok += check(list, "BLOCK", opcode, facts.opcodes().getOrDefault(opcode, 0) > 0);
            total++;
        }
        for (String event : rubric.requiredEvents()) {
            ok += check(list, "EVENT", event, facts.opcodes().getOrDefault(event, 0) > 0);
            total++;
        }
        if (rubric.minBlocks() > 0) {
            ok += check(list, "MIN_BLOCKS", String.valueOf(rubric.minBlocks()), facts.blocks() >= rubric.minBlocks());
            total++;
        }
        feedback.put("blocks", facts.blocks());
        return new Result(total == 0 ? 1.0 : (double) ok / total, feedback);
    }

    /**
     * Chấm Sân khấu Bé (J1), tất định: {@code facts} do server đọc từ file em đã lưu ({@code JrInspector}), KHÔNG phải do client gửi: đường nộp chung {@code /attempts} từ chối loại này,
     * chỉ {@code learning.ProjectAttempts} (gọi từ {@code workshop}) chấm. Điểm là tỉ lệ điều kiện rubric đạt (đủ số nhân vật nếu {@code minSprites > 0}, đủ số trang nếu {@code minPages > 0},
     * mỗi khối bắt buộc, đủ số khối nếu {@code minBlocks > 0}; không có điều kiện thì 1). Phản hồi liệt kê từng điều kiện (rubric công khai với em) và số khối.
     */
    private Result scoreJr(ActivityContent.Jr jr, JrInspector.Facts facts) {
        ActivityContent.Jr.Rubric rubric = jr.rubric();
        ObjectNode feedback = feedback(jr.explanation());
        ArrayNode list = feedback.putArray("checks");
        int total = 0;
        int ok = 0;
        if (rubric.minSprites() > 0) {
            ok += check(list, "SPRITES", String.valueOf(rubric.minSprites()), facts.sprites().size() >= rubric.minSprites());
            total++;
        }
        if (rubric.minPages() > 0) {
            ok += check(list, "PAGES", String.valueOf(rubric.minPages()), facts.pages() >= rubric.minPages());
            total++;
        }
        for (String opcode : rubric.requiredOpcodes()) {
            ok += check(list, "BLOCK", opcode, facts.opcodes().getOrDefault(opcode, 0) > 0);
            total++;
        }
        if (rubric.minBlocks() > 0) {
            ok += check(list, "MIN_BLOCKS", String.valueOf(rubric.minBlocks()), facts.blocks() >= rubric.minBlocks());
            total++;
        }
        feedback.put("blocks", facts.blocks());
        return new Result(total == 0 ? 1.0 : (double) ok / total, feedback);
    }

    private static int check(ArrayNode list, String kind, String name, boolean passed) {
        ObjectNode node = list.addObject();
        node.put("kind", kind);
        node.put("name", name);
        node.put("ok", passed);
        return passed ? 1 : 0;
    }

    /**
     * Chấm bài lập trình bằng chữ (B27): KHÔNG chạy mã. So đầu ra từng test em gửi với đầu ra mong đợi (chuẩn hoá: {@code \r\n} thành {@code \n}, bỏ khoảng trắng cuối mỗi dòng và cuối
     * đầu ra), điểm là tỉ lệ test đúng. Phản hồi: kết quả từng test; {@code expected} CHỈ có ở test không ẩn (đầu ra mong đợi của test ẩn là đáp án).
     */
    private Result scoreCodeText(ActivityContent.CodeText code, CodeTextAnswer answer) {
        if (answer.code() == null || answer.code().isBlank() || answer.code().length() > ActivityContent.CodeText.MAX_CODE) {
            throw invalid("mã bắt buộc và tối đa " + ActivityContent.CodeText.MAX_CODE + " ký tự");
        }
        List<String> outputs = answer.outputs();
        if (outputs == null || outputs.size() != code.tests().size()) {
            throw invalid("cần đúng " + code.tests().size() + " đầu ra, mỗi test một");
        }
        int max = ActivityContent.CodeText.MAX_IO * 5 / 2;
        ObjectNode feedback = feedback(code.explanation());
        ArrayNode results = feedback.putArray("tests");
        int passed = 0;
        for (int i = 0; i < outputs.size(); i++) {
            String output = outputs.get(i);
            if (output != null && output.length() > max) {
                throw invalid("đầu ra của test " + code.tests().get(i).id() + " quá dài");
            }
            ActivityContent.CodeText.TestCase test = code.tests().get(i);
            boolean ok = output != null && normalizeOutput(output).equals(normalizeOutput(test.expected()));
            if (ok) {
                passed++;
            }
            ObjectNode node = results.addObject();
            node.put("id", test.id());
            node.put("passed", ok);
            node.put("hidden", test.hidden());
            if (!test.hidden()) {
                node.put("expected", test.expected());
            }
        }
        feedback.put("passed", passed);
        feedback.put("total", outputs.size());
        return new Result((double) passed / outputs.size(), feedback);
    }

    /**
     * Chuẩn hoá đầu ra để so: không phân biệt kiểu xuống dòng và khoảng trắng thừa ở cuối dòng và cuối đầu ra. Tập ký tự bỏ là CỐ ĐỊNH (dấu cách, tab, VT, FF; thêm xuống
     * dòng ở cuối đầu ra), giống từng ký tự với {@code normalizeOutput} của web (`code-text/Player.tsx`): {@code stripTrailing} của Java và {@code trimEnd} của JS bỏ hai tập
     * khác nhau (dấu cách không ngắt NBSP), và chỗ này quyết định đúng sai.
     */
    static String normalizeOutput(String text) {
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            out.append(stripTrailingBlank(lines[i], false));
            if (i < lines.length - 1) {
                out.append('\n');
            }
        }
        return stripTrailingBlank(out.toString(), true);
    }

    private static String stripTrailingBlank(String text, boolean newlines) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\t' || text.charAt(end - 1) == '\u000B' || text.charAt(end - 1) == '\f'
                || (newlines && text.charAt(end - 1) == '\n'))) {
            end--;
        }
        return text.substring(0, end);
    }

    /**
     * Chấm bài lập trình Robot (B24): chạy chương trình em nộp bằng {@link GridRunner} (tất định, trần 1.000 bước), KHÔNG tin kết quả client. Về đích và nhặt
     * đủ xu: 1 điểm; về đích thiếu xu: 0,5; còn lại 0. Sao (1 đến 3) chỉ để hiển thị. Phản hồi có kết quả chạy (lỗi kèm khối gây lỗi) và lời giải thích; KHÔNG có
     * lời giải mẫu (học sinh chưa giải được thì đưa lời giải mẫu là lộ đáp án).
     */
    private Result scoreCodeGrid(ActivityContent.CodeGrid grid, CodeGridAnswer answer) {
        try {
            GridPrograms.checkProgram(answer.program(), new HashSet<>(grid.allowedBlocks()), grid.maxBlocks());
        } catch (GridPrograms.Invalid e) {
            throw invalid(e.getMessage());
        }
        GridRunner.Result run = GridRunner.run(grid.rows(), grid.starBlocks(), answer.program());
        double fraction = !run.reached() ? 0 : run.coins() < run.coinsTotal() ? 0.5 : 1;
        ObjectNode feedback = feedback(grid.explanation());
        feedback.set("result", mapper.valueToTree(run));
        return new Result(fraction, feedback);
    }

    private Result scoreMcq(ActivityContent.Mcq mcq, McqAnswer answer) {
        List<String> chosen = require(answer.optionIds(), "optionIds");
        Set<String> valid = mcq.options().stream().map(ActivityContent.Mcq.Option::id).collect(Collectors.toSet());
        Set<String> chosenSet = new HashSet<>(chosen);
        if (chosenSet.size() != chosen.size() || !valid.containsAll(chosenSet)) {
            throw invalid("đáp án chọn không có trong câu hỏi hoặc bị lặp");
        }
        if (chosen.isEmpty() || (!mcq.multiple() && chosen.size() != 1)) {
            throw invalid(mcq.multiple() ? "phải chọn ít nhất một đáp án" : "phải chọn đúng một đáp án");
        }
        List<String> correct = mcq.options().stream().filter(ActivityContent.Mcq.Option::correct).map(ActivityContent.Mcq.Option::id).toList();
        // Chọn nhiều đáp án: đúng và đủ mới được điểm, vì chọn hết mọi đáp án không được tính là biết bài.
        double fraction = chosenSet.equals(new HashSet<>(correct)) ? 1 : 0;
        ObjectNode feedback = feedback(mcq.explanation());
        feedback.putObject("correct").set("optionIds", strings(correct));
        return new Result(fraction, feedback);
    }

    private Result scoreFill(ActivityContent.FillBlank fill, FillAnswer answer) {
        List<String> given = require(answer.answers(), "answers");
        if (given.size() != fill.blanks().size()) {
            throw invalid("phải trả lời đủ " + fill.blanks().size() + " chỗ trống");
        }
        ArrayNode results = mapper.createArrayNode();
        ArrayNode correctAnswers = mapper.createArrayNode();
        int right = 0;
        for (int i = 0; i < given.size(); i++) {
            ActivityContent.FillBlank.Blank blank = fill.blanks().get(i);
            String text = given.get(i) == null ? "" : given.get(i);
            if (text.length() > MAX_TEXT) {
                throw invalid("câu trả lời quá dài");
            }
            // Ký tự điều khiển (kể cả NUL) không phải câu trả lời: và NUL còn làm Postgres từ chối lưu JSON.
            if (text.chars().anyMatch(c -> Character.isISOControl(c) && c != '\t')) {
                throw invalid("câu trả lời có ký tự không hợp lệ");
            }
            boolean ok = blank.answers().stream().anyMatch(accepted -> same(accepted, text, blank.caseSensitive()));
            results.add(ok);
            correctAnswers.add(blank.answers().get(0));
            if (ok) {
                right++;
            }
        }
        ObjectNode feedback = feedback(fill.explanation());
        feedback.putObject("correct").set("answers", correctAnswers);
        feedback.set("results", results);
        return new Result((double) right / given.size(), feedback);
    }

    private Result scoreMatch(ActivityContent.Match match, MatchAnswer answer, BiFunction<String, String, String> tokenOf) {
        Map<String, String> given = require(answer.pairs(), "pairs");
        // Học sinh nối bằng token: token vế trái và token vế phải của CÙNG một cặp không liên quan nhau (hai "mục đích").
        Set<String> lefts = match.pairs().stream().map(p -> tokenOf.apply(ActivityTokens.MATCH_LEFT, p.id())).collect(Collectors.toSet());
        Set<String> rights = match.pairs().stream().map(p -> tokenOf.apply(ActivityTokens.MATCH_RIGHT, p.id())).collect(Collectors.toSet());
        // Mỗi vế phải chỉ dùng một lần.
        if (!lefts.containsAll(given.keySet()) || !rights.containsAll(given.values()) || new HashSet<>(given.values()).size() != given.size()) {
            throw invalid("cặp nối không có trong câu hỏi hoặc dùng một vế hai lần");
        }
        ObjectNode results = mapper.createObjectNode();
        ObjectNode correct = mapper.createObjectNode();
        int right = 0;
        for (ActivityContent.Match.Pair pair : match.pairs()) {
            String leftToken = tokenOf.apply(ActivityTokens.MATCH_LEFT, pair.id());
            String rightToken = tokenOf.apply(ActivityTokens.MATCH_RIGHT, pair.id());
            boolean ok = rightToken.equals(given.get(leftToken));
            results.put(leftToken, ok);
            correct.put(leftToken, rightToken);
            if (ok) {
                right++;
            }
        }
        ObjectNode feedback = feedback(match.explanation());
        feedback.putObject("correct").set("pairs", correct);
        feedback.set("results", results);
        return new Result((double) right / match.pairs().size(), feedback);
    }

    private Result scoreOrder(ActivityContent.Order order, OrderAnswer answer, BiFunction<String, String, String> tokenOf) {
        List<String> given = require(answer.itemIds(), "itemIds");
        List<String> correct = order.items().stream().map(item -> tokenOf.apply(ActivityTokens.ORDER_ITEM, item.id())).toList();
        // Phải là một hoán vị đủ của các mục: thiếu hay thừa là client lỗi.
        if (given.size() != correct.size() || !new HashSet<>(given).equals(new HashSet<>(correct))) {
            throw invalid("thứ tự phải có đủ mọi mục, mỗi mục một lần");
        }
        ArrayNode results = mapper.createArrayNode();
        int right = 0;
        for (int i = 0; i < correct.size(); i++) {
            boolean ok = correct.get(i).equals(given.get(i));
            results.add(ok);
            if (ok) {
                right++;
            }
        }
        ObjectNode feedback = feedback(order.explanation());
        feedback.putObject("correct").set("itemIds", strings(correct));
        feedback.set("results", results);
        return new Result((double) right / correct.size(), feedback);
    }

    /**
     * Bài viết không chấm: nhận bài, kiểm tra cỡ và ký tự, trả điểm 1 ("đã nộp"). Điểm của đề thi chỉ tính từ bài chấm được, nên
     * bài viết không làm đổi điểm. Cỡ 6.000 ký tự (khoảng 1.000 từ) để cả câu trả lời nằm trong trần 8.000 ký tự của API nộp bài.
     */
    private Result acceptWriting(WritingAnswer answer) {
        String text = require(answer.text(), "text");
        if (text.length() > MAX_WRITING) {
            throw invalid("bài viết quá dài (tối đa " + MAX_WRITING + " ký tự)");
        }
        // Xuống dòng và tab là của người viết; ký tự điều khiển khác (kể cả NUL, làm Postgres từ chối lưu JSON) thì không.
        if (text.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) {
            throw invalid("bài viết có ký tự không hợp lệ");
        }
        if (text.isBlank()) {
            throw invalid("bài viết đang trống");
        }
        return new Result(1, mapper.createObjectNode());
    }

    /** Nói tự do không chấm: chỉ ghi "đã làm" (điểm 1, không có đáp án để trả). Server không nhận âm thanh nên {@code seconds} chỉ được kiểm là hợp lý. */
    private Result acceptTalk(ActivityContent.Talk talk, TalkAnswer answer) {
        JsonNode done = require(answer.done(), "done");
        if (!done.isBoolean() || !done.booleanValue()) {
            throw invalid("done phải là true");
        }
        JsonNode seconds = require(answer.seconds(), "seconds");
        int max = talk.talkSeconds() + TALK_GRACE_SECONDS;
        if (!seconds.isIntegralNumber() || !seconds.canConvertToInt() || seconds.intValue() < 1 || seconds.intValue() > max) {
            throw invalid("seconds phải là số nguyên từ 1 đến " + max);
        }
        return new Result(1, mapper.createObjectNode());
    }

    private Result scoreDialogue(ActivityContent.Dialogue dialogue, DialogueAnswer answer) {
        Map<String, String> given = require(answer.choices(), "choices");
        List<ActivityContent.Dialogue.Turn> studentTurns = dialogue.turns().stream()
                .filter(turn -> turn.speaker() == ActivityContent.Dialogue.Speaker.STUDENT).toList();
        // Phải trả lời đủ MỌI lượt của học sinh, không thừa lượt nào: thiếu hay lạ là client lỗi.
        if (!given.keySet().equals(studentTurns.stream().map(ActivityContent.Dialogue.Turn::id).collect(Collectors.toSet()))) {
            throw invalid("phải chọn câu trả lời cho đủ " + studentTurns.size() + " lượt của em, không thừa lượt nào");
        }
        ObjectNode results = mapper.createObjectNode();
        ObjectNode correct = mapper.createObjectNode();
        int right = 0;
        for (ActivityContent.Dialogue.Turn turn : studentTurns) {
            String chosen = given.get(turn.id());
            if (turn.options().stream().noneMatch(option -> option.id().equals(chosen))) {
                throw invalid("câu chọn của lượt " + turn.id() + " không có trong lượt đó");
            }
            String rightId = turn.options().stream().filter(ActivityContent.Dialogue.Option::correct).findFirst().orElseThrow().id();
            boolean ok = rightId.equals(chosen);
            results.put(turn.id(), ok);
            correct.put(turn.id(), rightId);
            if (ok) {
                right++;
            }
        }
        ObjectNode feedback = feedback(dialogue.explanation());
        feedback.putObject("correct").set("choices", correct);
        feedback.set("results", results);
        return new Result((double) right / studentTurns.size(), feedback);
    }

    private Result scoreNumeric(ActivityContent.Numeric numeric, NumericAnswer answer) {
        Double value = answer.value();
        if (value == null || !Double.isFinite(value)) {
            throw invalid("đáp số phải là một số");
        }
        // Chỉ bù nhiễu làm tròn nhị phân (vài đơn vị ulp), KHÔNG co giãn theo độ lớn: đáp số 1e9 sai số 0 không được nhận 1e9 + 1.
        double allowed = numeric.tolerance() + NOISE_ULPS * Math.ulp(Math.max(Math.abs(value), Math.abs(numeric.answer())));
        double fraction = Math.abs(value - numeric.answer()) <= allowed ? 1 : 0;
        ObjectNode feedback = feedback(numeric.explanation());
        ObjectNode correct = feedback.putObject("correct");
        correct.put("value", numeric.answer());
        correct.put("tolerance", numeric.tolerance());
        if (numeric.unit() != null) {
            correct.put("unit", numeric.unit());
        }
        return new Result(fraction, feedback);
    }

    // ── Dùng chung ────────────────────────────────────────────────────────────

    private Result done(String explanation) {
        return new Result(1, feedback(explanation));
    }

    private ObjectNode feedback(String explanation) {
        ObjectNode node = mapper.createObjectNode();
        if (explanation != null) {
            node.put("explanation", explanation);
        }
        return node;
    }

    private ArrayNode strings(List<String> values) {
        ArrayNode array = mapper.createArrayNode();
        values.forEach(array::add);
        return array;
    }

    private <T> T read(JsonNode answer, Class<T> type) {
        if (answer == null || answer.isNull()) {
            throw invalid("thiếu câu trả lời");
        }
        try {
            return mapper.treeToValue(answer, type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw invalid("không đúng định dạng");
        }
    }

    private static <T> T require(T value, String field) {
        if (value == null) {
            throw invalid("thiếu " + field);
        }
        return value;
    }

    /** So chữ: cắt khoảng trắng hai đầu, gộp khoảng trắng giữa, chuẩn hoá Unicode (chữ Việt gõ dạng tổ hợp hay dựng sẵn). */
    private static boolean same(String accepted, String given, boolean caseSensitive) {
        String a = normalize(accepted);
        String b = normalize(given);
        return caseSensitive ? a.equals(b) : a.toLowerCase(Locale.ROOT).equals(b.toLowerCase(Locale.ROOT));
    }

    private static String normalize(String text) {
        return SPACES.matcher(straightQuotes(Normalizer.normalize(text, Normalizer.Form.NFC))).replaceAll(" ").strip();
    }

    /** Bàn phím iPhone, iPad tự đổi ' và " thành dấu cong (Smart Punctuation), Word cũng vậy: {@code doesn’t} và {@code doesn't} là một câu trả lời. */
    private static String straightQuotes(String text) {
        return text.replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201C', '"').replace('\u201D', '"');
    }

    /**
     * Id các thẻ em bấm "Ôn lại" trong câu trả lời của bài thẻ: {@code {}} (nhớ hết) hoặc {@code {"again":[id...]}}. Id không còn trong bản
     * xuất bản mới nhất (giáo viên vừa xoá thẻ rồi xuất bản lại, hoặc lần nộp xếp hàng lúc offline) bị BỎ QUA, không phải lỗi: một lần nộp
     * bị từ chối vĩnh viễn thì tiến độ, XP và streak của buổi học mất theo. Sai định dạng (không phải chuỗi, không phải danh sách) vẫn là 400.
     * Vẫn không chấm điểm.
     *
     * @throws ApiException 400 {@code ANSWER_INVALID}
     */
    public java.util.Set<String> flashcardAgain(ActivityContent.Flashcards cards, JsonNode answer) {
        if (answer != null && answer.isObject() && answer.isEmpty()) {
            return java.util.Set.of();
        }
        List<String> ids = read(answer, FlashcardAnswer.class).again();
        if (ids == null) {
            throw invalid("thiếu danh sách thẻ cần ôn lại");
        }
        java.util.Set<String> valid = cards.cards().stream().map(ActivityContent.Flashcards.Card::id).collect(java.util.stream.Collectors.toSet());
        java.util.Set<String> again = new java.util.LinkedHashSet<>();
        for (String id : ids) {
            if (id == null) {
                throw invalid("id thẻ rỗng");
            }
            if (valid.contains(id)) {
                again.add(id);
            }
        }
        return again;
    }

    /** Bài không chấm điểm (CONTENT, FLASHCARD) không có câu trả lời: nhận đúng {@code {}}, không cho lưu JSON tuỳ ý. */
    private static String requireEmpty(JsonNode answer) {
        if (answer == null || !answer.isObject() || !answer.isEmpty()) {
            throw invalid("bài này không có câu trả lời, chỉ gửi {}");
        }
        return null;
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Câu trả lời không hợp lệ: " + detail + ".");
    }
}
