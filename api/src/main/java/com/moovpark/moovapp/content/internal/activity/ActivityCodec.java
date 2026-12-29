package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.JrInspector;
import com.moovpark.moovapp.content.TalkTasks;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.content.ListeningScripts;
import com.moovpark.moovapp.content.ReadingText;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Đọc và kiểm tra nội dung bài từ JSON của giáo viên. Chạy MỌI lần lưu: dữ liệu trong DB luôn là bản đã kiểm tra và đã
 * chuẩn hoá (trường lạ bị từ chối chứ không lặng lẽ giữ lại, link video về dạng chính tắc), nên bộ chấm điểm và bộ
 * phát cho học sinh không phải phòng thủ trước JSON lạ.
 */
@Component
public class ActivityCodec {

    // Tối đa 3 chữ số: số chỗ trống không quá 20, và một dãy số dài hơn sẽ làm Integer.parseInt ném lỗi (500 thay vì 400).
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\d{1,3})}}");
    // Biểu thức đồ thị chỉ gồm: số, biến x, hằng pi và e, vài hàm toán học, toán tử và ngoặc. Không có dấu chấm ngoài số thập phân
    // nên không có truy cập thuộc tính (x.constructor), và không có tên nào ngoài danh sách nên không gọi được gì khác.
    private static final Pattern GRAPH_TOKEN = Pattern.compile(
            "\\s+|\\d+(?:\\.\\d+)?|asin|acos|atan|sin|cos|tan|sqrt|abs|log|ln|exp|floor|ceil|pi|x|e|[-+*/^(),]");
    // Opcode Scratch trong Bí kíp: cùng dạng với opcode của rubric Sân khấu Khối.
    private static final Pattern STAGE_OPCODE = Pattern.compile("[a-z]{1,20}_[A-Za-z0-9_]{1,60}");
    // Trần khoảng giá trị: tràn số (xMax - xMin) ở trình duyệt khi cả hai gần 1e308.
    private static final double GRAPH_MAX_BOUND = 1e6;

    /** Kết quả: nội dung đã kiểm tra, và JSON chuẩn hoá để lưu. */
    public record Parsed(ActivityContent content, JsonNode json) {
    }

    private final ObjectMapper strict;
    private final Validator validator;

    ActivityCodec(ObjectMapper base, Validator validator) {
        // Spring Boot tắt FAIL_ON_UNKNOWN_PROPERTIES. Ở đây phải bật: tên trường gõ sai (anwser) không được lặng lẽ bị bỏ,
        // vì khi đó bài lưu thiếu đáp án mà không ai biết.
        // FAIL_ON_NULL_FOR_PRIMITIVES để TẮT: Jackson coi trường vắng mặt của record là null, nên bật nó thì giáo viên không thể
        // bỏ qua các cờ tuỳ chọn (multiple, correct, caseSensitive: mặc định false).
        this.strict = base.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
        this.validator = validator;
    }

    /** @throws ApiException 400 {@code ACTIVITY_INVALID} với câu nói rõ trường nào sai */
    public Parsed parse(ActivityType type, JsonNode raw) {
        ActivityContent content;
        try {
            content = strict.treeToValue(type == ActivityType.FLASHCARD ? withCardIds(raw) : raw, type.contentClass());
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw invalid("không đúng định dạng của loại " + type + " (" + where(e) + ")");
        }
        if (content == null) {
            throw invalid("thiếu nội dung");
        }
        String violations = validator.validate(content).stream()
                .map((ConstraintViolation<ActivityContent> v) -> v.getPropertyPath() + " " + v.getMessage())
                .sorted().limit(3).collect(Collectors.joining("; "));
        if (!violations.isEmpty()) {
            throw invalid(violations);
        }
        content = switch (content) {
            case ActivityContent.Page page -> new ActivityContent.Page(canonicalPageBlocks(page.blocks()), page.phase());
            case ActivityContent.Mcq mcq -> checkMcq(mcq);
            case ActivityContent.Numeric numeric -> checkNumeric(numeric);
            case ActivityContent.FillBlank fill -> checkFillBlank(fill);
            case ActivityContent.Match match -> checkMatch(match);
            case ActivityContent.Order order -> checkOrder(order);
            case ActivityContent.Dialogue dialogue -> checkDialogue(dialogue);
            case ActivityContent.Writing writing -> checkWriting(writing);
            case ActivityContent.Talk talk -> checkTalk(talk);
            case ActivityContent.Flashcards flashcards -> checkFlashcards(flashcards);
            case ActivityContent.Speaking speaking -> checkSpeaking(speaking);
            case ActivityContent.CodeGrid grid -> checkCodeGrid(grid);
            case ActivityContent.Passage passage -> checkPassage(passage);
            case ActivityContent.Listening listening -> checkListening(listening);
            case ActivityContent.CodeText code -> checkCodeText(code);
            case ActivityContent.AppBuilder app -> checkAppBuilder(app);
            case ActivityContent.Stage stage -> checkStage(stage);
            case ActivityContent.Jr jr -> checkJr(jr);
        };
        return new Parsed(content, strict.valueToTree(content));
    }

    /** Đọc lại nội dung đã lưu (đã qua {@link #parse}); lỗi ở đây là dữ liệu hỏng, không phải lỗi của người dùng. */
    public ActivityContent read(ActivityType type, JsonNode stored) {
        try {
            return strict.treeToValue(stored, type.contentClass());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Nội dung bài đã lưu không đọc được (" + type + ")", e);
        }
    }

    // ── Luật từng loại ────────────────────────────────────────────────────────

    private ActivityContent.Writing checkWriting(ActivityContent.Writing writing) {
        if (writing.minWords() != null && writing.maxWords() != null && writing.minWords() > writing.maxWords()) {
            throw invalid("số từ tối thiểu phải nhỏ hơn hoặc bằng số từ tối đa");
        }
        return new ActivityContent.Writing(canonicalBlocks(writing.prompt()), writing.minWords(), writing.maxWords(), checkGuide(writing.aiGuide()));
    }

    private ActivityContent.Mcq checkMcq(ActivityContent.Mcq mcq) {
        requireDistinct("id đáp án", mcq.options().stream().map(ActivityContent.Mcq.Option::id).toList());
        // Hai đáp án giống hệt nhau (một đúng một sai) thì không trả lời được.
        requireDistinct("nội dung đáp án", mcq.options().stream().map(o -> optionKey(o.text())).toList());
        long correct = mcq.options().stream().filter(ActivityContent.Mcq.Option::correct).count();
        if (correct == 0) {
            throw invalid("phải có ít nhất một đáp án đúng");
        }
        if (!mcq.multiple() && correct != 1) {
            throw invalid("câu chọn một đáp án chỉ được có đúng một đáp án đúng");
        }
        return new ActivityContent.Mcq(canonicalBlocks(mcq.prompt()), mcq.options(), mcq.multiple(), blankToNull(mcq.explanation()));
    }

    private ActivityContent.Numeric checkNumeric(ActivityContent.Numeric numeric) {
        if (!Double.isFinite(numeric.answer()) || !Double.isFinite(numeric.tolerance())) {
            throw invalid("đáp số và sai số phải là số hữu hạn");
        }
        return new ActivityContent.Numeric(canonicalBlocks(numeric.prompt()), numeric.answer(), numeric.tolerance(),
                blankToNull(numeric.unit()), blankToNull(numeric.explanation()));
    }

    private ActivityContent.FillBlank checkFillBlank(ActivityContent.FillBlank fill) {
        Matcher matcher = PLACEHOLDER.matcher(fill.text());
        List<Integer> found = new java.util.ArrayList<>();
        while (matcher.find()) {
            found.add(Integer.parseInt(matcher.group(1)));
        }
        // Chỗ trống phải là 1, 2, ..., n đúng một lần mỗi số và đúng bằng số đáp án: lệch thì có ô không có đáp án để chấm.
        List<Integer> expected = java.util.stream.IntStream.rangeClosed(1, fill.blanks().size()).boxed().toList();
        if (found.size() != expected.size() || !new HashSet<>(found).equals(new HashSet<>(expected))) {
            throw invalid("chỗ trống trong câu phải là {{1}} đến {{" + fill.blanks().size() + "}}, mỗi số đúng một lần, khớp số đáp án");
        }
        return new ActivityContent.FillBlank(fill.text(), fill.blanks(), fill.explanation(), optionalBlocks(fill.prompt()));
    }

    private ActivityContent.Match checkMatch(ActivityContent.Match match) {
        requireDistinct("id cặp", match.pairs().stream().map(ActivityContent.Match.Pair::id).toList());
        // Hai vế phải giống hệt nhau thì học sinh không phân biệt được: bắt nối "đúng" mà không có cách biết.
        requireDistinct("vế phải", match.pairs().stream().map(p -> key(p.right())).toList());
        requireDistinct("vế trái", match.pairs().stream().map(p -> key(p.left())).toList());
        return new ActivityContent.Match(match.pairs(), match.explanation(), optionalBlocks(match.prompt()));
    }

    private ActivityContent.Order checkOrder(ActivityContent.Order order) {
        requireDistinct("id mục", order.items().stream().map(ActivityContent.Order.Item::id).toList());
        requireDistinct("nội dung mục", order.items().stream().map(i -> key(i.text())).toList());
        return new ActivityContent.Order(order.items(), order.explanation(), optionalBlocks(order.prompt()));
    }

    /** Đề bài tuỳ chọn của Điền chỗ trống, Nối cặp, Sắp xếp (thường chỉ là một ảnh): không có hay rỗng thì bỏ hẳn trường. */
    private List<Block> optionalBlocks(List<Block> blocks) {
        return blocks == null || blocks.isEmpty() ? null : canonicalBlocks(blocks);
    }

    /** Nói tự do (Nhóm 15). Thiếu ảnh, mô tả tranh hay thông tin cho sẵn KHÔNG chặn ở đây (bản nháp còn soạn tiếp): {@code CoursePublishService} kiểm lúc xuất bản. */
    private ActivityContent.Talk checkTalk(ActivityContent.Talk talk) {
        if (TalkTasks.picture(talk.rubric(), talk.taskType()) == null) {
            throw invalid("dạng đề nói không hợp lệ");
        }
        List<String> cues = talk.cues() == null ? List.of() : talk.cues().stream().map(String::strip).filter(c -> !c.isEmpty()).toList();
        if (!cues.isEmpty() && !TalkTasks.IELTS_PART_2.equals(talk.taskType())) {
            throw invalid("ý gợi chỉ có ở thẻ đề IELTS phần 2");
        }
        return new ActivityContent.Talk(talk.rubric(), talk.taskType(), canonicalBlocks(talk.prompt()), cues.isEmpty() ? null : cues, optionalBlocks(talk.info()),
                talk.prepSeconds(), talk.talkSeconds(), blankToNull(talk.visualFacts()));
    }

    private ActivityContent.Dialogue checkDialogue(ActivityContent.Dialogue dialogue) {
        requireDistinct("id lượt", dialogue.turns().stream().map(ActivityContent.Dialogue.Turn::id).toList());
        List<ActivityContent.Dialogue.Turn> turns = new java.util.ArrayList<>();
        int studentTurns = 0;
        boolean previousWasStudent = false;
        for (ActivityContent.Dialogue.Turn turn : dialogue.turns()) {
            List<ActivityContent.Dialogue.Option> options = turn.options() == null ? List.of() : turn.options();
            boolean student = turn.speaker() == ActivityContent.Dialogue.Speaker.STUDENT;
            // Hai lượt chọn liền nhau là hai câu hỏi không có hội thoại ở giữa: xen một lời của nhân vật.
            if (student && previousWasStudent) {
                throw invalid("lượt " + turn.id() + " của học sinh đứng ngay sau một lượt của học sinh, cần một lời của nhân vật ở giữa");
            }
            previousWasStudent = student;
            if (!student) {
                if (blankToNull(turn.text()) == null) {
                    throw invalid("lượt " + turn.id() + " của nhân vật phải có lời");
                }
                if (!options.isEmpty()) {
                    throw invalid("lượt " + turn.id() + " của nhân vật không có đáp án để chọn");
                }
                turns.add(new ActivityContent.Dialogue.Turn(turn.id(), turn.speaker(), turn.text().trim(), turn.audioMediaId(), List.of()));
                continue;
            }
            studentTurns++;
            // Lượt của học sinh không có lời sẵn (lời là câu học sinh chọn) và không có audio: có thì client hiện cả hai.
            if (blankToNull(turn.text()) != null || turn.audioMediaId() != null) {
                throw invalid("lượt " + turn.id() + " của học sinh không có lời hay audio sẵn");
            }
            if (options.size() < 2) {
                throw invalid("lượt " + turn.id() + " của học sinh cần 2 đến 4 câu để chọn");
            }
            requireDistinct("id câu chọn của lượt " + turn.id(), options.stream().map(ActivityContent.Dialogue.Option::id).toList());
            requireDistinct("nội dung câu chọn của lượt " + turn.id(), options.stream().map(o -> key(o.text())).toList());
            if (options.stream().filter(ActivityContent.Dialogue.Option::correct).count() != 1) {
                throw invalid("lượt " + turn.id() + " của học sinh phải có đúng một câu đúng");
            }
            turns.add(new ActivityContent.Dialogue.Turn(turn.id(), turn.speaker(), null, null,
                    options.stream().map(o -> new ActivityContent.Dialogue.Option(o.id(), o.text().trim(), o.correct(), o.imageMediaId(), o.audioMediaId())).toList()));
        }
        if (studentTurns == 0) {
            throw invalid("hội thoại cần ít nhất một lượt của học sinh");
        }
        return new ActivityContent.Dialogue(dialogue.partnerName().trim(), turns, blankToNull(dialogue.explanation()), optionalBlocks(dialogue.prompt()));
    }

    /** Đề của mọi loại bài trừ CONTENT: không có khối dẫn chuyện (SAY, STEP chỉ có ở trang CONTENT, nơi app dựng cảnh từ chúng). */
    private List<Block> canonicalBlocks(List<Block> blocks) {
        for (Block block : blocks) {
            if (block instanceof Block.Say || block instanceof Block.Step) {
                throw invalid("khối SAY và STEP chỉ dùng trong trang CONTENT");
            }
        }
        return blocks.stream().map(this::canonicalBlock).toList();
    }

    /**
     * Trang CONTENT (Nhóm 13): thêm khối SAY, STEP. Lời robot và bước tay chỉ là chữ thuần: bỏ khoảng trắng hai đầu, không còn gì khác để chuẩn hoá. Một cảnh dẫn chuyện mở bằng SAY nên STEP
     * không đứng trước SAY đầu tiên của trang có dùng SAY (app dựng cảnh theo SAY; STEP mồ côi không có cảnh nào chứa nó).
     */
    private List<Block> canonicalPageBlocks(List<Block> blocks) {
        boolean usesSay = blocks.stream().anyMatch(b -> b instanceof Block.Say);
        boolean seenSay = false;
        List<Block> out = new java.util.ArrayList<>();
        for (Block block : blocks) {
            if (block instanceof Block.Say say) {
                seenSay = true;
                out.add(new Block.Say(say.text().strip(), say.mood()));
            } else if (block instanceof Block.Step step) {
                if (usesSay && !seenSay) {
                    throw invalid("khối STEP không được đứng trước khối SAY đầu tiên của trang");
                }
                out.add(new Block.Step(step.text().strip(), step.imageMediaId()));
            } else {
                out.add(canonicalBlock(block));
            }
        }
        return List.copyOf(out);
    }

    /**
     * Bí kíp (Nhóm 13): lời và gợi ý bỏ khoảng trắng hai đầu và không trống, khối không trùng nhau và đúng luật của loại bài ({@code blockOk}: ScratchJr, lưới Robot có danh sách cố định; Sân khấu Khối
     * và Xưởng App chỉ theo dạng tên vì tập opcode quá lớn để liệt kê). Danh sách vắng thì thành rỗng. Server không biết lời giải của bài dự án nên KHÔNG kiểm được gợi ý có lộ đáp án không: người soạn tự giữ.
     */
    private ActivityContent.Guide checkGuide(ActivityContent.Guide guide, java.util.function.Predicate<String> blockOk, String blockRule) {
        if (guide == null) {
            return null;
        }
        List<String> blocks = guide.blocks() == null ? List.of() : guide.blocks().stream().map(String::strip).toList();
        for (String block : blocks) {
            if (!blockOk.test(block)) {
                throw invalid("Bí kíp có khối không hợp lệ \"" + block + "\" (" + blockRule + ")");
            }
        }
        requireDistinct("khối của Bí kíp", blocks);
        List<String> hints = guide.hints() == null ? List.of() : guide.hints().stream().map(String::strip).toList();
        if (guide.say().isBlank() || hints.stream().anyMatch(String::isEmpty)) {
            throw invalid("lời và gợi ý của Bí kíp không được để trống");
        }
        return new ActivityContent.Guide(guide.say().strip(), blocks, guide.demoMediaId(), hints);
    }

    private Block canonicalBlock(Block block) {
        return switch (block) {
            case Block.Video video -> {
                boolean link = video.url() != null && !video.url().isBlank();
                if (link == (video.mediaId() != null)) {
                    throw invalid("khối video cần đúng một trong hai: link YouTube, Vimeo hoặc file video");
                }
                yield link ? new Block.Video(VideoLinks.canonicalize(video.url())
                        .orElseThrow(() -> invalid("link video phải là YouTube hoặc Vimeo (https)")))
                        : new Block.Video(null, video.mediaId());
            }
            case Block.Graph graph -> {
                double[] bounds = {graph.xMin(), graph.xMax(), graph.yMin(), graph.yMax()};
                boolean sane = java.util.Arrays.stream(bounds).allMatch(b -> Double.isFinite(b) && Math.abs(b) <= GRAPH_MAX_BOUND);
                if (!sane || graph.xMin() >= graph.xMax() || graph.yMin() >= graph.yMax()) {
                    throw invalid("đồ thị: khoảng giá trị phải hữu hạn, nhỏ đến lớn, và không vượt quá ±1.000.000");
                }
                graph.expressions().forEach(expression -> {
                    if (!validExpression(expression)) {
                        throw invalid("đồ thị: biểu thức \"" + expression + "\" không hợp lệ (chỉ gồm số, x, pi, e, sin, cos, tan, asin, acos, atan, sqrt, abs, log, ln, exp, floor, ceil và + - * / ^ ( ) ,)");
                    }
                });
                yield graph;
            }
            default -> block;
        };
    }

    /** Cú pháp: chỉ các token cho phép, ngoặc cân bằng. Không kiểm tra ngữ nghĩa (trình vẽ báo lỗi biểu thức cụt). */
    static boolean validExpression(String expression) {
        Matcher matcher = GRAPH_TOKEN.matcher(expression);
        int position = 0;
        int depth = 0;
        while (position < expression.length()) {
            if (!matcher.find(position) || matcher.start() != position) {
                return false;
            }
            String token = matcher.group();
            if (token.equals("(")) {
                depth++;
            } else if (token.equals(")") && --depth < 0) {
                return false;
            }
            position = matcher.end();
        }
        // Ngoặc rỗng "()" cân bằng nhưng vô nghĩa: trình vẽ sẽ báo lỗi, nên chặn ngay lúc soạn.
        return depth == 0 && !expression.isBlank() && !expression.replaceAll("\\s+", "").contains("()");
    }

    /**
     * Thẻ từ vựng (B14): chuẩn hoá phần tuỳ chọn, kiểm tra id không trùng và từ không dài quá khi chuẩn hoá. Hai thẻ cùng từ được phép (bài
     * lưu trước B14 có thể đã có; sổ tay của học sinh gộp chúng một mục, thẻ sau thắng).
     */
    private ActivityContent.Flashcards checkFlashcards(ActivityContent.Flashcards flashcards) {
        for (ActivityContent.Flashcards.Card card : flashcards.cards()) {
            // NFKC có thể nở một ký tự thành nhiều (U+FDFA ra 18): khoá của sổ tay có trần (ck_vocab_entries_key).
            String key = termKey(card.front());
            if (key.length() > MAX_TERM_KEY) {
                throw invalid("từ quá dài sau khi chuẩn hoá: " + card.front().strip());
            }
            // NBSP, U+2007, U+202F qua được @NotBlank nhưng NFKC đổi thành khoảng trắng nên khoá rỗng: sổ tay không có khoá nào để ghi.
            if (key.isEmpty()) {
                throw invalid("mặt trước của thẻ không có chữ nào");
            }
        }
        requireDistinct("id thẻ", flashcards.cards().stream().map(ActivityContent.Flashcards.Card::id).toList());
        return new ActivityContent.Flashcards(flashcards.cards().stream().map(c -> new ActivityContent.Flashcards.Card(
                c.id(), c.front().strip(), c.back().strip(), blankToNull(c.phonetic()), blankToNull(c.example()), c.imageMediaId(), c.audioMediaId(), c.videoMediaId())).toList());
    }

    /** Bài đọc kèm câu con (B25): id câu con không trùng, mỗi câu con chỉ có đúng các trường của dạng của nó và đủ để chấm. */
    private ActivityContent.Passage checkPassage(ActivityContent.Passage passage) {
        return new ActivityContent.Passage(canonicalBlocks(passage.blocks()), checkQuestions(passage.questions()), blankToNull(passage.explanation()));
    }

    /**
     * Bài nghe: lời băng tối đa hai người nói, mỗi người một giọng, hai người thì khác giọng (độc thoại: {@code speaker} null). Câu hỏi kiểm như bài đọc. Không có file thì không có băm.
     */
    private ActivityContent.Listening checkListening(ActivityContent.Listening listening) {
        List<ActivityContent.Listening.Line> script = listening.script() == null ? List.of() : listening.script().stream()
                .map(line -> new ActivityContent.Listening.Line(line.id(), blankToNull(line.speaker()), line.voice(), line.text().strip())).toList();
        requireDistinct("id dòng lời băng", script.stream().map(ActivityContent.Listening.Line::id).toList());
        if (ListeningScripts.chars(script.stream().map(line -> new ListeningScripts.Line(line.voice(), line.text())).toList()) > ListeningScripts.MAX_CHARS) {
            throw invalid("lời băng tối đa " + ListeningScripts.MAX_CHARS + " ký tự");
        }
        java.util.Map<String, String> voices = new java.util.LinkedHashMap<>();
        for (ActivityContent.Listening.Line line : script) {
            String before = voices.putIfAbsent(line.speaker(), line.voice());
            if (before != null && !before.equals(line.voice())) {
                throw invalid("mỗi người nói chỉ dùng một giọng");
            }
        }
        if (voices.size() > 2) {
            throw invalid("lời băng tối đa 2 người nói");
        }
        if (voices.size() == 2 && new java.util.HashSet<>(voices.values()).size() == 1) {
            throw invalid("hai người nói phải khác giọng");
        }
        return new ActivityContent.Listening(script, listening.audioMediaId(), listening.maxPlays() == null ? 2 : listening.maxPlays(), checkQuestions(listening.questions()),
                blankToNull(listening.explanation()), listening.audioMediaId() == null ? null : listening.audioScriptHash(), optionalBlocks(listening.prompt()));
    }

    /** Câu con của bài đọc và bài nghe: id không trùng, mỗi câu chỉ có đúng các trường của dạng của nó và đủ để chấm. */
    private List<ActivityContent.Passage.Question> checkQuestions(List<ActivityContent.Passage.Question> raw) {
        requireDistinct("id câu con", raw.stream().map(ActivityContent.Passage.Question::id).toList());
        List<ActivityContent.Passage.Question> questions = new java.util.ArrayList<>();
        for (ActivityContent.Passage.Question q : raw) {
            List<ActivityContent.Passage.Option> options = q.options() == null ? List.of() : q.options();
            List<String> answers = q.answers() == null ? List.of() : q.answers().stream().map(String::strip).toList();
            switch (q.kind()) {
                case MCQ -> {
                    if (options.size() < 2) {
                        throw invalid("câu con " + q.id() + " (trắc nghiệm) cần từ 2 đến 6 đáp án");
                    }
                    if (q.answer() != null || !answers.isEmpty()) {
                        throw invalid("câu con " + q.id() + " (trắc nghiệm) không có đáp án True/False hay đáp án điền từ");
                    }
                    requireDistinct("id đáp án của câu con " + q.id(), options.stream().map(ActivityContent.Passage.Option::id).toList());
                    requireDistinct("nội dung đáp án của câu con " + q.id(), options.stream().map(o -> optionKey(o.text())).toList());
                    long correct = options.stream().filter(ActivityContent.Passage.Option::correct).count();
                    if (correct == 0 || (!q.multiple() && correct != 1)) {
                        throw invalid("câu con " + q.id() + (correct == 0 ? " phải có ít nhất một đáp án đúng" : " chọn một đáp án chỉ được có đúng một đáp án đúng"));
                    }
                }
                case TFNG -> {
                    if (q.answer() == null) {
                        throw invalid("câu con " + q.id() + " (True/False/Not Given) cần đáp án đúng");
                    }
                    if (!options.isEmpty() || !answers.isEmpty() || q.multiple()) {
                        throw invalid("câu con " + q.id() + " (True/False/Not Given) không có đáp án trắc nghiệm hay đáp án điền từ");
                    }
                }
                case FILL -> {
                    if (answers.isEmpty() || answers.stream().anyMatch(String::isEmpty)) {
                        throw invalid("câu con " + q.id() + " (điền từ) cần ít nhất một đáp án chấp nhận được, không để trống");
                    }
                    if (!options.isEmpty() || q.answer() != null || q.multiple()) {
                        throw invalid("câu con " + q.id() + " (điền từ) không có đáp án trắc nghiệm hay True/False");
                    }
                }
            }
            questions.add(new ActivityContent.Passage.Question(q.id(), q.kind(), q.prompt().strip(), q.kind() == ActivityContent.Passage.Kind.MCQ ? options : null,
                    q.kind() == ActivityContent.Passage.Kind.MCQ && q.multiple(), q.answer(), q.kind() == ActivityContent.Passage.Kind.FILL ? answers : null,
                    q.kind() == ActivityContent.Passage.Kind.FILL && q.caseSensitive(), q.imageMediaId(), q.audioMediaId()));
        }
        return List.copyOf(questions);
    }

    /**
     * Xưởng App (B28): dự án mẫu qua {@link AppProjects} (kiểm chặt và chuẩn hoá), media chỉ của bài (id không trùng), rubric chỉ nói về loại thành phần và sự kiện có thật.
     * Server không chạy dự án nên không kiểm được "mẫu có đạt rubric không": giáo viên chạy thử ở Studio.
     */
    private ActivityContent.AppBuilder checkAppBuilder(ActivityContent.AppBuilder app) {
        List<java.util.UUID> images = app.imageMediaIds() == null ? List.of() : List.copyOf(app.imageMediaIds());
        List<java.util.UUID> audios = app.audioMediaIds() == null ? List.of() : List.copyOf(app.audioMediaIds());
        requireDistinct("ảnh của bài", images.stream().map(java.util.UUID::toString).toList());
        requireDistinct("âm thanh của bài", audios.stream().map(java.util.UUID::toString).toList());
        AppProjects.Checked checked;
        try {
            checked = AppProjects.check(app.design(), app.blocks(), images.stream().map(java.util.UUID::toString).collect(java.util.stream.Collectors.toSet()),
                    audios.stream().map(java.util.UUID::toString).collect(java.util.stream.Collectors.toSet()));
        } catch (AppProjects.Invalid e) {
            throw invalid("dự án mẫu: " + e.getMessage());
        }
        List<String> components = app.rubric().requiredComponents() == null ? List.of() : List.copyOf(app.rubric().requiredComponents());
        List<String> events = app.rubric().requiredEvents() == null ? List.of() : List.copyOf(app.rubric().requiredEvents());
        requireDistinct("thành phần bắt buộc", components);
        requireDistinct("sự kiện bắt buộc", events);
        if (!AppProjects.TYPES.containsAll(components)) {
            throw invalid("rubric có loại thành phần không tồn tại");
        }
        for (String event : events) {
            String[] parts = event.split("\\.", 2);
            boolean known = AppProjects.EVENTS.getOrDefault(parts[0], java.util.Set.of()).contains(parts[1]);
            if (!known) {
                throw invalid("rubric có sự kiện không tồn tại: " + event);
            }
        }
        return new ActivityContent.AppBuilder(canonicalBlocks(app.prompt()), checked.design(), checked.blocks(), new ActivityContent.AppBuilder.Rubric(components, events, app.rubric().minBlocks()),
                images, audios, blankToNull(app.explanation()),
                checkGuide(app.guide(), block -> AppProjects.TYPES.contains(block.split("\\.", 2)[0]), "thành phần của Xưởng App, hay Thành phần.Thuộc tính"));
    }

    /**
     * Sân khấu Khối (S1): rubric chỉ gồm điều kiện đọc được từ {@code Sb3Inspector.Facts} (tên sprite, opcode, số khối), không trùng nhau; tên sprite bỏ khoảng trắng hai đầu và so không phân
     * biệt hoa thường. Server không chạy dự án nên không kiểm được "mẫu có đạt rubric không": giáo viên chạy thử ở Studio. Media mẫu có đúng loại PROJECT do {@code ActivityService.checkMedia} kiểm.
     */
    private ActivityContent.Stage checkStage(ActivityContent.Stage stage) {
        List<String> sprites = stage.rubric().requiredSprites() == null ? List.of() : stage.rubric().requiredSprites().stream().map(String::strip).toList();
        if (sprites.stream().anyMatch(String::isEmpty)) {
            throw invalid("tên sprite bắt buộc không được trống");
        }
        List<String> opcodes = stage.rubric().requiredOpcodes() == null ? List.of() : List.copyOf(stage.rubric().requiredOpcodes());
        List<String> events = stage.rubric().requiredEvents() == null ? List.of() : List.copyOf(stage.rubric().requiredEvents());
        requireDistinct("sprite bắt buộc", sprites.stream().map(s -> s.toLowerCase(java.util.Locale.ROOT)).toList());
        requireDistinct("khối bắt buộc", opcodes);
        requireDistinct("sự kiện bắt buộc", events);
        return new ActivityContent.Stage(canonicalBlocks(stage.prompt()), stage.starterMediaId(), new ActivityContent.Stage.Rubric(sprites, opcodes, events, stage.rubric().minBlocks(), stage.rubric().minSprites()),
                blankToNull(stage.explanation()), checkGuide(stage.guide(), block -> STAGE_OPCODE.matcher(block).matches(), "opcode dạng motion_movesteps"));
    }

    /**
     * Sân khấu Bé (J1): rubric chỉ gồm điều kiện đọc được từ {@code JrInspector.Facts} (số nhân vật, số trang, opcode, số khối); opcode bắt buộc phải nằm trong danh sách cho phép của
     * ScratchJr ({@code JrInspector.OPCODES}: opcode ngoài danh sách không bao giờ có trong dự án nên bài không thể đạt) và không trùng nhau. Server không chạy dự án nên không kiểm được
     * "mẫu có đạt rubric không": giáo viên chạy thử ở Studio. Media mẫu có đúng loại JR_PROJECT do {@code ActivityService.checkMedia} kiểm.
     */
    private ActivityContent.Jr checkJr(ActivityContent.Jr jr) {
        List<String> opcodes = jr.rubric().requiredOpcodes() == null ? List.of() : List.copyOf(jr.rubric().requiredOpcodes());
        if (!JrInspector.OPCODES.containsAll(opcodes)) {
            throw invalid("rubric có khối không có trong Sân khấu Bé");
        }
        requireDistinct("khối bắt buộc", opcodes);
        return new ActivityContent.Jr(canonicalBlocks(jr.prompt()), jr.starterMediaId(),
                new ActivityContent.Jr.Rubric(jr.rubric().minSprites(), jr.rubric().minPages(), opcodes, jr.rubric().minBlocks()), blankToNull(jr.explanation()),
                checkGuide(jr.guide(), JrInspector.OPCODES::contains, "khối của Sân khấu Bé"));
    }

    /**
     * Bài lập trình bằng chữ (B27): id test không trùng, ít nhất một test không ẩn (ví dụ mẫu cho em), đầu ra mong đợi khác nhau không bắt buộc. Server KHÔNG chạy mã nên không kiểm
     * được lời giải mẫu giải đúng bộ test: Studio chạy nó trên trình duyệt trước khi lưu (A13).
     */
    private ActivityContent.CodeText checkCodeText(ActivityContent.CodeText code) {
        requireDistinct("id test", code.tests().stream().map(ActivityContent.CodeText.TestCase::id).toList());
        if (code.tests().stream().allMatch(ActivityContent.CodeText.TestCase::hidden)) {
            throw invalid("phải có ít nhất một test không ẩn để em xem ví dụ");
        }
        List<ActivityContent.CodeText.TestCase> tests = code.tests().stream()
                .map(t -> new ActivityContent.CodeText.TestCase(t.id(), t.input() == null ? "" : t.input(), t.expected(), t.hidden())).toList();
        return new ActivityContent.CodeText(canonicalBlocks(code.prompt()), code.language(), code.starterCode() == null ? "" : code.starterCode(), code.timeLimitSeconds(), tests,
                code.sampleSolution(), blankToNull(code.explanation()));
    }

    /**
     * Bài lập trình Robot (B24): lưới hợp lệ, khối cho phép không trùng, mốc 3 sao không quá số khối tối đa, và LỜI GIẢI MẪU phải đúng luật (chỉ dùng khối cho phép,
     * không quá số khối tối đa) và thật sự giải được: chạy bằng {@link GridRunner}, phải về đích và nhặt đủ xu, nếu không bài không có cách đạt điểm tối đa.
     */
    private ActivityContent.CodeGrid checkCodeGrid(ActivityContent.CodeGrid grid) {
        try {
            GridPrograms.checkRows(grid.rows());
            requireDistinct("khối cho phép", grid.allowedBlocks());
            if (!GridRunner.ALL_BLOCKS.containsAll(grid.allowedBlocks())) {
                throw invalid("có khối cho phép không tồn tại");
            }
            if (grid.starBlocks() > grid.maxBlocks()) {
                throw invalid("mốc 3 sao không được lớn hơn số khối tối đa");
            }
            GridPrograms.checkProgram(grid.sampleSolution(), new HashSet<>(grid.allowedBlocks()), grid.maxBlocks());
        } catch (GridPrograms.Invalid e) {
            throw invalid(e.getMessage());
        }
        GridRunner.Result run = GridRunner.run(grid.rows(), grid.starBlocks(), grid.sampleSolution());
        if (!run.reached() || run.coins() < run.coinsTotal()) {
            throw invalid("lời giải mẫu không giải được bài (phải về đích và nhặt đủ xu)");
        }
        return new ActivityContent.CodeGrid(canonicalBlocks(grid.prompt()), List.copyOf(grid.rows()), List.copyOf(grid.allowedBlocks()), grid.maxBlocks(), grid.starBlocks(),
                grid.sampleSolution(), blankToNull(grid.explanation()), checkGuide(grid.guide(), GridRunner.ALL_BLOCKS::contains, "khối của lập trình Robot"));
    }

    /** Luyện nói (B18): id câu và nội dung câu không trùng (hai câu giống hệt nhau thì chấm hai lần cùng một thứ). */
    private ActivityContent.Speaking checkSpeaking(ActivityContent.Speaking speaking) {
        requireDistinct("id câu", speaking.sentences().stream().map(ActivityContent.Speaking.Sentence::id).toList());
        requireDistinct("câu", speaking.sentences().stream().map(s -> key(s.text())).toList());
        if (speaking.sentences().stream().anyMatch(s -> ReadingText.words(s.text()) > ReadingText.MAX_WORDS)) {
            throw invalid("mỗi câu đọc to tối đa " + ReadingText.MAX_WORDS + " từ");
        }
        // Máy chấm phát âm luôn từ chối câu có chữ số. Lẫn vài câu thì chỉ nhắc giáo viên (câu đó không tính điểm); cả bài đều vậy thì em nào cũng 0 điểm nên không cho lưu.
        if (!speaking.sentences().isEmpty() && speaking.sentences().stream().allMatch(s -> s.text().chars().anyMatch(Character::isDigit))) {
            throw invalid("cần ít nhất một câu không có chữ số, hãy viết số bằng chữ (three thay cho 3)");
        }
        List<Block> prompt = speaking.prompt() == null || speaking.prompt().isEmpty() ? null : canonicalBlocks(speaking.prompt());
        return new ActivityContent.Speaking(prompt, speaking.sentences().stream()
                .map(s -> new ActivityContent.Speaking.Sentence(s.id(), s.text().strip(), s.audioMediaId())).toList());
    }

    /** Trần độ dài khoá từ đã chuẩn hoá; trùng với {@code ck_vocab_entries_key} (V43). */
    public static final int MAX_TERM_KEY = 300;

    /**
     * Gán id cho thẻ chưa có (thẻ mới): suy từ mặt trước, nhưng nếu id đó đã có chủ (thẻ cũ đổi tên mặt trước vẫn giữ id cũ, rồi thêm thẻ mới
     * trùng chữ với tên cũ) thì thêm hậu tố cho tới khi còn trống. Thẻ đã có id giữ nguyên: id ổn định. Không đổi {@code raw}.
     */
    private static JsonNode withCardIds(JsonNode raw) {
        JsonNode cards = raw == null ? null : raw.get("cards");
        if (!(raw instanceof com.fasterxml.jackson.databind.node.ObjectNode) || cards == null || !cards.isArray()) {
            return raw;
        }
        com.fasterxml.jackson.databind.node.ObjectNode copy = raw.deepCopy();
        Set<String> taken = new HashSet<>();
        for (JsonNode card : copy.get("cards")) {
            if (card.hasNonNull("id") && card.get("id").isTextual() && !card.get("id").asText().isBlank()) {
                taken.add(card.get("id").asText());
            }
        }
        for (JsonNode card : copy.get("cards")) {
            boolean hasId = card.hasNonNull("id") && !(card.get("id").isTextual() && card.get("id").asText().isBlank());
            if (!hasId && card instanceof com.fasterxml.jackson.databind.node.ObjectNode object && card.hasNonNull("front") && card.get("front").isTextual()
                    && !card.get("front").asText().isBlank()) {
                String front = card.get("front").asText();
                String id = cardId(front);
                for (int n = 1; !taken.add(id); n++) {
                    id = cardId(front + "#" + n);
                }
                object.put("id", id);
            }
        }
        return copy;
    }

    /** Id thẻ suy từ mặt trước: 10 ký tự đầu của SHA-256 trên khoá chuẩn hoá của từ. Ổn định giữa các lần đọc và các bản xuất bản. */
    public static String cardId(String front) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(termKey(front).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash, 0, 5);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 luôn có trong JVM", e);
        }
    }

    private static void requireDistinct(String what, List<String> values) {
        Set<String> seen = new HashSet<>();
        for (String value : values) {
            if (!seen.add(value)) {
                throw invalid(what + " bị trùng: " + value);
            }
        }
    }

    /**
     * Khoá so trùng: hai chữ nhìn giống nhau với người đọc phải trùng nhau. Chuẩn hoá NFKC (chữ Việt gõ dạng tổ hợp hay dựng sẵn,
     * chữ rộng nửa/cả ô), bỏ khoảng trắng thừa, không phân biệt hoa thường theo {@code Locale.ROOT} (không phụ thuộc máy chủ).
     */
    private static String key(String text) {
        return optionKey(text).toLowerCase(java.util.Locale.ROOT);
    }

    /** Như {@link #key} nhưng giữ hoa thường, cho đáp án trắc nghiệm: {@code AABB / AaBb / aabb} hay {@code CO / Co} là các đáp án khác nhau, và em chọn chứ không gõ. */
    private static String optionKey(String text) {
        return java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC).strip().replaceAll("\\s+", " ");
    }

    /** Khoá chuẩn hoá của một từ (cùng luật {@link #key}): sổ tay từ vựng gộp theo khoá này. */
    public static String termKey(String text) {
        return key(text);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Chỉ nói trường nào sai, không lặp lại thông báo của Jackson (có tên class nội bộ của server). */
    private static String where(Exception e) {
        if (e instanceof com.fasterxml.jackson.databind.JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            return "ở " + mapping.getPath().stream().map(ref -> ref.getFieldName() != null ? ref.getFieldName() : "[" + ref.getIndex() + "]")
                    .collect(Collectors.joining("."));
        }
        return "sai cấu trúc";
    }

    private static WritingGuide checkGuide(WritingGuide guide) {
        if (guide == null) {
            return null;
        }
        Boolean picture = WritingGuide.picture(guide.rubric(), guide.taskType());
        if (picture == null) {
            throw invalid("dạng đề cho AI chấm không hợp lệ");
        }
        List<String> points = guide.contentPoints() == null ? List.of() : guide.contentPoints().stream().map(String::strip).filter(p -> !p.isEmpty()).toList();
        String facts = blankToNull(guide.visualFacts());
        if (picture && facts == null) {
            throw invalid("đề có hình phải có mô tả tranh cho AI");
        }
        return new WritingGuide(guide.rubric(), guide.taskType(), points.isEmpty() ? null : points, picture ? facts : null);
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Nội dung bài không hợp lệ: " + detail + ".");
    }
}
