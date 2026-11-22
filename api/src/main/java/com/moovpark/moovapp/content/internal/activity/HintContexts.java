package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

    /** @param leakTerms các chuỗi gợi ý không được chứa; @param studentAnswer câu trả lời sai của em dạng chữ (hoặc rỗng nếu không dựng được) */
    public record Built(String question, String correctAnswer, List<String> leakTerms, String studentAnswer) {
    }

    private static final Pattern MARKDOWN = Pattern.compile("[*_#>`~|]");
    private static final Pattern BLANK_MARK = Pattern.compile("\\{\\{\\d+}}");
    private static final int MIN_TERM = 3;

    private HintContexts() {
    }

    public static Built build(ActivityContent content, JsonNode studentAnswer) {
        return switch (content) {
            case ActivityContent.Mcq mcq -> mcq(mcq, studentAnswer);
            case ActivityContent.FillBlank fill -> fillBlank(fill, studentAnswer);
            case ActivityContent.Numeric numeric -> numeric(numeric, studentAnswer);
            case ActivityContent.Match match -> match(match);
            case ActivityContent.Order order -> order(order);
            default -> new Built("", "", List.of(), "");
        };
    }

    private static Built mcq(ActivityContent.Mcq mcq, JsonNode answer) {
        List<String> correct = mcq.options().stream().filter(ActivityContent.Mcq.Option::correct).map(ActivityContent.Mcq.Option::text).toList();
        String options = mcq.options().stream().map(ActivityContent.Mcq.Option::text).collect(Collectors.joining(" | "));
        List<String> chosen = new ArrayList<>();
        for (JsonNode id : answer == null ? List.<JsonNode>of() : answer.path("optionIds")) {
            mcq.options().stream().filter(o -> o.id().equals(id.asText())).findFirst().ifPresent(o -> chosen.add(o.text()));
        }
        return new Built(text(mcq.prompt()) + "\nLựa chọn: " + options, String.join("; ", correct), correct, String.join("; ", chosen));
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
            } else if (!normalized.isEmpty() && Pattern.compile("[\"'`‘’“”«»(\\[]\\s*" + Pattern.quote(term.strip()) + "\\s*[\"'`‘’“”«»)\\]]", Pattern.CASE_INSENSITIVE).matcher(hint).find()) {
                // Đáp án ngắn ("is", "an") không so được theo từ (câu bình thường nào cũng có), nhưng gợi ý TRÍCH nó trong ngoặc hay dấu nháy là đang nói ra đáp án.
                return true;
            }
        }
        return false;
    }

    /** NFKC, chữ thường, mọi ký tự không phải chữ hay số thành một khoảng trắng. */
    private static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
