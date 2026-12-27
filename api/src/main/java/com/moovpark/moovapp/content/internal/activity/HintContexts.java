package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.AiaInspector;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Ngữ cảnh gợi ý AI (B18) dựng từ nội dung bài: đề bài dạng chữ thuần (đã bỏ định dạng), đáp án đúng, và các chuỗi mà gợi ý KHÔNG được chứa (quy tắc 6 của
 * AGENTS.md: không lộ đáp án, kể cả qua gợi ý AI). Đáp án chỉ đi tới dịch vụ AI ở server; học sinh không bao giờ nhận nó từ đây.
 *
 * <p>{@link #leaks} là lớp chặn của server khi AI vẫn lỡ nói ra đáp án: so theo từ nguyên vẹn (đã chuẩn hoá NFKC, bỏ dấu câu), đáp số thì so theo số đứng riêng.
 * Đáp án quá ngắn (dưới 3 ký tự, ví dụ "a", "is") không so theo từ được mà không chặn nhầm gợi ý bình thường, nên chỉ bị chặn khi gợi ý TRÍCH nó trong dấu nháy hay ngoặc.</p>
 */
public final class HintContexts {

    /**
     * @param leakTerms các chuỗi gợi ý không được chứa; @param studentAnswer câu trả lời sai của em dạng chữ (hoặc rỗng nếu không dựng được)
     * @param exactTerms như {@code leakTerms} nhưng so cả chữ hoa và dấu: đáp án có một lựa chọn sai đọc gần như nó (AaBb và aabb), nhắc tới lựa chọn sai không phải là lộ
     */
    public record Built(String question, String correctAnswer, List<String> leakTerms, String studentAnswer, List<String> exactTerms) {

        Built(String question, String correctAnswer, List<String> leakTerms, String studentAnswer) {
            this(question, correctAnswer, leakTerms, studentAnswer, List.of());
        }
    }

    /**
     * Ngữ cảnh gợi ý của bài dự án (Nhóm 10, H1). {@code content} chỉ có đề (chữ thuần) và rubric (công khai với em), KHÔNG có dự án mẫu hay lời giải thích;
     * {@code summary} là tóm tắt khối của lần nộp: số khối, số nhân vật, số trang, số lần dùng mỗi opcode hay loại thành phần và sự kiện của Xưởng App, và từng
     * tiêu chí đạt hay chưa. KHÔNG có file dự án, tên nhân vật hay chữ em gõ (có thể là tên, số điện thoại): chỉ id cố định của khối và thành phần.
     */
    public record Project(JsonNode content, JsonNode summary) {
    }

    /** Tối đa số opcode khác nhau gửi cho AI (dự án lớn vẫn gọn). */
    static final int MAX_OPCODES = 80;
    // Tiền tố là id extension của Scratch, có thể có chữ hoa và số (`videoSensing_`, `text2speech_`).
    private static final Pattern STAGE_OPCODE = Pattern.compile("[a-z][A-Za-z0-9]{0,19}_[A-Za-z0-9_]{1,60}");
    private static final Pattern JR_OPCODE = Pattern.compile("[a-z]{1,20}");
    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final Pattern MARKDOWN = Pattern.compile("[*_#>`~|]");
    private static final Pattern BLANK_MARK = Pattern.compile("\\{\\{\\d+}}");
    private static final int MIN_TERM = 3;
    private static final String QUOTE_OPEN = "[\"'`‘’“”«»(\\[]\\s*";
    private static final String QUOTE_CLOSE = "\\s*[\"'`‘’“”«»)\\]]";

    private HintContexts() {
    }

    public static Built build(ActivityContent content, JsonNode studentAnswer) {
        return switch (content) {
            case ActivityContent.Mcq mcq -> mcq(mcq, studentAnswer);
            case ActivityContent.FillBlank fill -> fillBlank(fill, studentAnswer);
            case ActivityContent.Numeric numeric -> numeric(numeric, studentAnswer);
            case ActivityContent.Match match -> match(match);
            case ActivityContent.Order order -> order(order);
            case ActivityContent.Passage passage -> passage(passage);
            case ActivityContent.Dialogue dialogue -> dialogue(dialogue);
            // Bài nghe không có gợi ý (ai-service chưa nhận): không đưa lời băng hay đáp án đi đâu.
            case ActivityContent.Listening listening -> new Built("", "", List.of(), "");
            // Nói tự do không có đáp án và không có gợi ý (ActivityType.hintable).
            case ActivityContent.Talk talk -> new Built("", "", List.of(), "");
            default -> new Built("", "", List.of(), "");
        };
    }

    /** Đề (chữ thuần) và rubric của bài dự án: phần {@code content} gửi AI. Rẻ (không đọc câu trả lời). @return null nếu không phải bài dự án */
    public static JsonNode projectContent(ActivityContent content) {
        ObjectNode out = F.objectNode();
        ObjectNode rubric = out.putObject("rubric");
        switch (content) {
            case ActivityContent.Stage stage -> {
                out.put("prompt", text(stage.prompt()));
                strings(rubric.putArray("requiredSprites"), stage.rubric().requiredSprites());
                strings(rubric.putArray("requiredOpcodes"), stage.rubric().requiredOpcodes());
                strings(rubric.putArray("requiredEvents"), stage.rubric().requiredEvents());
                rubric.put("minBlocks", stage.rubric().minBlocks());
                rubric.put("minSprites", stage.rubric().minSprites());
            }
            case ActivityContent.Jr jr -> {
                out.put("prompt", text(jr.prompt()));
                rubric.put("minSprites", jr.rubric().minSprites());
                rubric.put("minPages", jr.rubric().minPages());
                strings(rubric.putArray("requiredOpcodes"), jr.rubric().requiredOpcodes());
                rubric.put("minBlocks", jr.rubric().minBlocks());
            }
            case ActivityContent.AppBuilder app -> {
                out.put("prompt", text(app.prompt()));
                strings(rubric.putArray("requiredComponents"), app.rubric().requiredComponents());
                strings(rubric.putArray("requiredEvents"), app.rubric().requiredEvents());
                rubric.put("minBlocks", app.rubric().minBlocks());
            }
            default -> {
                return null;
            }
        }
        return out;
    }

    /**
     * {@link #projectContent} và tóm tắt khối của lần nộp. Đọc và kiểm câu trả lời (Xưởng App chạy {@code AppProjects.check} MỘT lần, rồi tự chấm tiêu chí từ kết quả đó): chỉ gọi khi
     * sắp gửi AI.
     *
     * @param answer câu trả lời đã nộp ({@code facts} của Sân khấu Khối và Sân khấu Bé, {@code {design, blocks}} của Xưởng App), null nếu chưa có
     * @param checks Sân khấu Khối và Sân khấu Bé: từng tiêu chí đạt hay chưa ({@code feedback.checks} của {@code ActivityScorer}), null nếu không chấm được; Xưởng App: bỏ qua
     * @return null nếu không phải bài dự án
     */
    public static Project project(ActivityContent content, JsonNode answer, ArrayNode checks) {
        JsonNode out = projectContent(content);
        if (out == null) {
            return null;
        }
        JsonNode value = answer == null ? F.objectNode() : answer;
        ObjectNode summary = F.objectNode();
        ArrayNode list = checks == null ? F.arrayNode() : checks.deepCopy();
        switch (content) {
            case ActivityContent.Stage stage -> {
                summary.put("blocks", value.path("blocks").asInt(0));
                summary.put("sprites", value.path("sprites").size());
                List<String> required = new ArrayList<>(stage.rubric().requiredOpcodes());
                required.addAll(stage.rubric().requiredEvents());
                opcodes(summary.putObject("opcodes"), value.path("opcodes"), STAGE_OPCODE, required);
                JsonNode tree = safeBlockTree(value.path("block_tree"));
                if (tree != null) {
                    summary.set("block_tree", tree);
                }
            }
            case ActivityContent.Jr jr -> {
                summary.put("blocks", value.path("blocks").asInt(0));
                summary.put("sprites", value.path("sprites").size());
                summary.put("pages", value.path("pages").asInt(0));
                opcodes(summary.putObject("opcodes"), value.path("opcodes"), JR_OPCODE, jr.rubric().requiredOpcodes());
            }
            case ActivityContent.AppBuilder app -> {
                list = F.arrayNode();
                try {
                    AppProjects.Checked checked = AppProjects.check(value.path("design"), value.path("blocks"),
                            app.imageMediaIds().stream().map(Object::toString).collect(Collectors.toSet()), app.audioMediaIds().stream().map(Object::toString).collect(Collectors.toSet()));
                    summary.put("blocks", checked.blockCount());
                    strings(summary.putArray("componentTypes"), sorted(checked.componentTypes()));
                    strings(summary.putArray("events"), sorted(checked.events()));
                    summary.set("block_tree", AiaInspector.blockTree(checked.blocks()));
                    for (AppProjects.RubricCheck check : AppProjects.rubric(checked, app.rubric().requiredComponents(), app.rubric().requiredEvents(), app.rubric().minBlocks())) {
                        list.addObject().put("kind", check.kind()).put("name", check.name()).put("ok", check.ok());
                    }
                } catch (AppProjects.Invalid e) {
                    // Luật mới chặt hơn lúc em nộp: không đọc được dự án. Báo rõ cho AI thay vì nói dự án trống (không gửi số khối 0 hay danh sách rỗng).
                    summary.put("unreadable", true);
                }
            }
            default -> throw new IllegalStateException("không phải bài dự án");
        }
        summary.set("checks", list);
        return new Project(out, summary);
    }

    /** Cây khối đã lọc của Sân khấu Khối (chỉ nhận đúng định dạng inspector sinh ra và có cỡ an toàn); dữ liệu cũ không có thì bỏ. */
    private static JsonNode safeBlockTree(JsonNode tree) {
        if (!tree.isObject() || !"moov-block-tree-v1".equals(tree.path("format").asText()) || tree.path("targets").size() > 100) {
            return null;
        }
        String text = tree.toString();
        return text.length() > 80_000 ? null : tree.deepCopy();
    }

    private static void strings(ArrayNode target, java.util.Collection<String> values) {
        values.forEach(target::add);
    }

    private static List<String> sorted(Set<String> values) {
        return values.stream().sorted().toList();
    }

    /**
     * Chỉ opcode đúng dạng id cố định (file dự án do em tạo nên không tin tên khoá) và số đếm dương, tối đa {@link #MAX_OPCODES}. Opcode rubric đòi luôn được giữ trước (dự án lớn
     * không làm mất số đếm của khối bắt buộc), rồi tới các opcode khác theo thứ tự chữ.
     */
    private static void opcodes(ObjectNode target, JsonNode source, Pattern allowed, List<String> required) {
        if (!source.isObject()) {
            return;
        }
        List<Map.Entry<String, JsonNode>> usable = StreamSupport.stream(java.util.Spliterators.spliteratorUnknownSize(source.fields(), 0), false)
                .filter(e -> allowed.matcher(e.getKey()).matches() && e.getValue().canConvertToInt() && e.getValue().asInt() > 0).toList();
        usable.stream().sorted(java.util.Comparator.comparing((Map.Entry<String, JsonNode> e) -> !required.contains(e.getKey())).thenComparing(Map.Entry::getKey))
                .limit(MAX_OPCODES).sorted(Map.Entry.comparingByKey()).forEach(e -> target.put(e.getKey(), e.getValue().asInt()));
    }

    private static Built mcq(ActivityContent.Mcq mcq, JsonNode answer) {
        List<String> correct = mcq.options().stream().filter(ActivityContent.Mcq.Option::correct).map(ActivityContent.Mcq.Option::text).toList();
        String options = mcq.options().stream().map(ActivityContent.Mcq.Option::text).collect(Collectors.joining(" | "));
        List<String> chosen = new ArrayList<>();
        for (JsonNode id : answer == null ? List.<JsonNode>of() : answer.path("optionIds")) {
            mcq.options().stream().filter(o -> o.id().equals(id.asText())).findFirst().ifPresent(o -> chosen.add(o.text()));
        }
        List<String> wrong = mcq.options().stream().filter(o -> !o.correct()).map(ActivityContent.Mcq.Option::text).toList();
        return new Built(text(mcq.prompt()) + "\nLựa chọn: " + options, String.join("; ", correct), correct.stream().filter(term -> !hasTwin(term, wrong)).toList(),
                String.join("; ", chosen), correct.stream().filter(term -> hasTwin(term, wrong)).toList());
    }

    private static Built fillBlank(ActivityContent.FillBlank fill, JsonNode answer) {
        List<String> terms = new ArrayList<>();
        List<String> firsts = new ArrayList<>();
        for (ActivityContent.FillBlank.Blank blank : fill.blanks()) {
            terms.addAll(blank.answers());
            firsts.add(blank.answers().getFirst());
        }
        List<String> given = new ArrayList<>();
        for (JsonNode value : answer == null ? List.<JsonNode>of() : answer.path("answers")) {
            given.add(value.asText());
        }
        return new Built(BLANK_MARK.matcher(fill.text()).replaceAll("___"), String.join("; ", firsts), terms, String.join("; ", given));
    }

    private static Built numeric(ActivityContent.Numeric numeric, JsonNode answer) {
        String correct = number(numeric.answer());
        String given = answer != null && answer.path("value").isNumber() ? number(answer.path("value").doubleValue()) : "";
        // Đáp số có dấu phẩy thập phân kiểu Việt ("42,5") lộ y như "42.5".
        List<String> forms = correct.contains(".") ? List.of(correct, correct.replace('.', ',')) : List.of(correct);
        return new Built(text(numeric.prompt()), correct + (numeric.unit() == null ? "" : " " + numeric.unit()), forms, given);
    }

    private static Built match(ActivityContent.Match match) {
        String lefts = match.pairs().stream().map(ActivityContent.Match.Pair::left).collect(Collectors.joining(" | "));
        // Học sinh thấy sẵn cột bên trái; cột phải xáo. Gợi ý không được nói vế phải nào đi với vế trái nào.
        String pairs = match.pairs().stream().map(p -> p.left() + " → " + p.right()).collect(Collectors.joining("; "));
        return new Built("Nối các cặp. Cột trái: " + lefts, pairs, match.pairs().stream().map(ActivityContent.Match.Pair::right).toList(), "");
    }

    private static Built order(ActivityContent.Order order) {
        String sequence = order.items().stream().map(ActivityContent.Order.Item::text).collect(Collectors.joining(" "));
        // Từng mục có sẵn trong đề; chỉ nguyên chuỗi đúng thứ tự là đáp án.
        return new Built("Sắp xếp các mục: " + order.items().stream().map(ActivityContent.Order.Item::text).sorted().collect(Collectors.joining(" | ")), sequence, List.of(sequence), "");
    }

    /**
     * Bài đọc kèm câu con: đề gồm bài đọc và câu hỏi; đáp án đúng là đáp án từng câu con. Chỉ đáp án chữ của câu điền và câu trắc nghiệm mới đưa vào
     * {@code leakTerms}; TRUE/FALSE/NOT_GIVEN là nhãn chung, chặn sẽ chặn nhầm gợi ý bình thường.
     */
    private static Built passage(ActivityContent.Passage passage) {
        StringBuilder question = new StringBuilder(text(passage.blocks()));
        List<String> correct = new ArrayList<>();
        List<String> terms = new ArrayList<>();
        List<String> exact = new ArrayList<>();
        for (ActivityContent.Passage.Question q : passage.questions()) {
            if (!question.isEmpty()) {
                question.append('\n');
            }
            question.append(q.prompt());
            switch (q.kind()) {
                case MCQ -> {
                    List<String> wrong = q.options().stream().filter(o -> !o.correct()).map(ActivityContent.Passage.Option::text).toList();
                    q.options().stream().filter(ActivityContent.Passage.Option::correct).forEach(o -> {
                        correct.add(o.text());
                        (hasTwin(o.text(), wrong) ? exact : terms).add(o.text());
                    });
                }
                case TFNG -> {
                    if (q.answer() != null) {
                        correct.add(q.answer().name());
                    }
                }
                case FILL -> {
                    List<String> answers = q.answers() == null ? List.of() : q.answers();
                    if (!answers.isEmpty()) {
                        correct.add(answers.get(0));
                        terms.addAll(answers);
                    }
                }
            }
        }
        return new Built(question.toString().strip(), String.join("; ", correct), terms, "", exact);
    }

    /** Hội thoại: lời nhân vật là đề; đáp án là câu trả lời đúng ở các lượt của em. */
    private static Built dialogue(ActivityContent.Dialogue dialogue) {
        List<String> lines = new ArrayList<>();
        List<String> correct = new ArrayList<>();
        List<String> terms = new ArrayList<>();
        for (ActivityContent.Dialogue.Turn turn : dialogue.turns()) {
            if (turn.speaker() == ActivityContent.Dialogue.Speaker.PARTNER) {
                if (turn.text() != null && !turn.text().isBlank()) {
                    lines.add(turn.text().trim());
                }
            } else if (turn.options() != null) {
                turn.options().stream().filter(ActivityContent.Dialogue.Option::correct).forEach(o -> {
                    correct.add(o.text());
                    terms.add(o.text());
                });
            }
        }
        return new Built(String.join("\n", lines), String.join("; ", correct), terms, "");
    }

    /** Chữ thuần của các khối văn bản (bỏ định dạng markdown, giữ công thức); ảnh, âm thanh, video, đồ thị bị bỏ. */
    static String text(List<Block> blocks) {
        return blocks.stream().filter(b -> b instanceof Block.Text).map(b -> MARKDOWN.matcher(((Block.Text) b).markdown()).replaceAll("").strip())
                .filter(s -> !s.isEmpty()).collect(Collectors.joining("\n"));
    }

    private static String number(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e15 ? String.valueOf((long) value) : String.valueOf(value);
    }

    /**
     * Gợi ý có chứa đáp án không. {@code numeric}: so số đứng riêng (không phải một phần của số dài hơn); còn lại so theo từ nguyên vẹn. Đáp án dưới
     * {@value #MIN_TERM} ký tự bị bỏ qua (xem Javadoc lớp).
     */
    public static boolean leaks(boolean numeric, String hint, List<String> terms) {
        if (hint == null || hint.isBlank()) {
            return false;
        }
        String folded = fold(hint);
        for (String term : terms) {
            if (numeric) {
                if (Pattern.compile("(?<![\\d.,])" + Pattern.quote(term.strip()) + "(?![\\d]|[.,]\\d)").matcher(hint).find()) {
                    return true;
                }
                continue;
            }
            String normalized = fold(term);
            if (normalized.length() >= MIN_TERM) {
                if ((" " + folded + " ").contains(" " + normalized + " ")) {
                    return true;
                }
            } else if (!normalized.isEmpty() && Pattern.compile(QUOTE_OPEN + Pattern.quote(term.strip()) + QUOTE_CLOSE, Pattern.CASE_INSENSITIVE).matcher(hint).find()) {
                // Đáp án ngắn ("is", "an") không so được theo từ (câu bình thường nào cũng có), nhưng gợi ý TRÍCH nó trong ngoặc hay dấu nháy là đang nói ra đáp án.
                return true;
            }
        }
        return false;
    }

    /** Như {@link #leaks} cho {@code exactTerms}: so nguyên chữ hoa và dấu, đứng riêng thành từ. Đáp án ngắn vẫn chỉ tính khi được trích trong ngoặc hay dấu nháy. */
    public static boolean leaksExactly(String hint, List<String> terms) {
        if (hint == null || hint.isBlank()) {
            return false;
        }
        String text = plain(hint);
        for (String term : terms) {
            String wanted = Pattern.quote(plain(term));
            String pattern = fold(term).length() >= MIN_TERM ? "(?<![\\p{L}\\p{N}])" + wanted + "(?![\\p{L}\\p{N}])" : QUOTE_OPEN + wanted + QUOTE_CLOSE;
            if (!term.isBlank() && Pattern.compile(pattern).matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    /** Có lựa chọn sai nào chỉ khác {@code term} ở chữ hoa, dấu câu hay khoảng trắng không: khi đó {@link #leaks} không phân biệt được hai lựa chọn. */
    private static boolean hasTwin(String term, List<String> wrong) {
        String folded = fold(term);
        return wrong.stream().anyMatch(other -> fold(other).equals(folded));
    }

    private static String plain(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).replaceAll("\\s+", " ").strip();
    }

    /** NFKC, chữ thường, mọi ký tự không phải chữ hay số thành một khoảng trắng. */
    private static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
