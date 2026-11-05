package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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

    record FillAnswer(List<String> answers) {
    }

    record MatchAnswer(Map<String, String> pairs) {
    }

    record OrderAnswer(List<String> itemIds) {
    }

    record NumericAnswer(Double value) {
    }

    private static final int MAX_TEXT = 200;
    // Sai số cho phép khi so số thực: 1e-9 tương đối, để 0.1 + 0.2 so với 0.3 không bị chấm sai vì làm tròn nhị phân.
    private static final double EPSILON = 1e-9;

    private final ObjectMapper mapper;

    ActivityScorer(ObjectMapper base) {
        // Trường lạ trong câu trả lời bị từ chối, như với nội dung bài: client gõ sai tên trường thì phải biết.
        this.mapper = base.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    /** @throws ApiException 400 {@code ANSWER_INVALID} */
    public Result score(ActivityContent content, JsonNode answer) {
        return switch (content) {
            case ActivityContent.Page page -> done(null);
            case ActivityContent.Flashcards cards -> done(null);
            case ActivityContent.Mcq mcq -> scoreMcq(mcq, read(answer, McqAnswer.class));
            case ActivityContent.FillBlank fill -> scoreFill(fill, read(answer, FillAnswer.class));
            case ActivityContent.Match match -> scoreMatch(match, read(answer, MatchAnswer.class));
            case ActivityContent.Order order -> scoreOrder(order, read(answer, OrderAnswer.class));
            case ActivityContent.Numeric numeric -> scoreNumeric(numeric, read(answer, NumericAnswer.class));
        };
    }

    // ── Từng loại ─────────────────────────────────────────────────────────────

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

    private Result scoreMatch(ActivityContent.Match match, MatchAnswer answer) {
        Map<String, String> given = require(answer.pairs(), "pairs");
        Set<String> ids = match.pairs().stream().map(ActivityContent.Match.Pair::id).collect(Collectors.toSet());
        // Vế phải được gọi bằng id của cặp chứa nó. Mỗi vế phải chỉ dùng một lần.
        if (!ids.containsAll(given.keySet()) || !ids.containsAll(given.values()) || new HashSet<>(given.values()).size() != given.size()) {
            throw invalid("cặp nối không có trong câu hỏi hoặc dùng một vế hai lần");
        }
        ObjectNode results = mapper.createObjectNode();
        ObjectNode correct = mapper.createObjectNode();
        int right = 0;
        for (ActivityContent.Match.Pair pair : match.pairs()) {
            boolean ok = pair.id().equals(given.get(pair.id()));
            results.put(pair.id(), ok);
            correct.put(pair.id(), pair.id());
            if (ok) {
                right++;
            }
        }
        ObjectNode feedback = feedback(match.explanation());
        feedback.putObject("correct").set("pairs", correct);
        feedback.set("results", results);
        return new Result((double) right / match.pairs().size(), feedback);
    }

    private Result scoreOrder(ActivityContent.Order order, OrderAnswer answer) {
        List<String> given = require(answer.itemIds(), "itemIds");
        List<String> correct = order.items().stream().map(ActivityContent.Order.Item::id).toList();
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

    private Result scoreNumeric(ActivityContent.Numeric numeric, NumericAnswer answer) {
        Double value = answer.value();
        if (value == null || !Double.isFinite(value)) {
            throw invalid("đáp số phải là một số");
        }
        double allowed = numeric.tolerance() + EPSILON * Math.max(1, Math.abs(numeric.answer()));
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
        return Normalizer.normalize(text, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ");
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Câu trả lời không hợp lệ: " + detail + ".");
    }
}
