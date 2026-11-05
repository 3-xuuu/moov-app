package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\d+)}}");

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
            content = strict.treeToValue(raw, type.contentClass());
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw invalid("không đúng định dạng của loại " + type + " (" + shortMessage(e) + ")");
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
            case ActivityContent.Page page -> new ActivityContent.Page(canonicalBlocks(page.blocks()));
            case ActivityContent.Mcq mcq -> checkMcq(mcq);
            case ActivityContent.Numeric numeric -> checkNumeric(numeric);
            case ActivityContent.FillBlank fill -> checkFillBlank(fill);
            case ActivityContent.Match match -> checkMatch(match);
            case ActivityContent.Order order -> checkOrder(order);
            case ActivityContent.Flashcards flashcards -> flashcards;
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

    private ActivityContent.Mcq checkMcq(ActivityContent.Mcq mcq) {
        requireDistinct("id đáp án", mcq.options().stream().map(ActivityContent.Mcq.Option::id).toList());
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
        return fill;
    }

    private ActivityContent.Match checkMatch(ActivityContent.Match match) {
        requireDistinct("id cặp", match.pairs().stream().map(ActivityContent.Match.Pair::id).toList());
        // Hai vế phải giống hệt nhau thì học sinh không phân biệt được: bắt nối "đúng" mà không có cách biết.
        requireDistinct("vế phải", match.pairs().stream().map(p -> p.right().trim().toLowerCase()).toList());
        return match;
    }

    private ActivityContent.Order checkOrder(ActivityContent.Order order) {
        requireDistinct("id mục", order.items().stream().map(ActivityContent.Order.Item::id).toList());
        requireDistinct("nội dung mục", order.items().stream().map(i -> i.text().trim().toLowerCase()).toList());
        return order;
    }

    private List<Block> canonicalBlocks(List<Block> blocks) {
        return blocks.stream().map(this::canonicalBlock).toList();
    }

    private Block canonicalBlock(Block block) {
        return switch (block) {
            case Block.Video video -> new Block.Video(VideoLinks.canonicalize(video.url())
                    .orElseThrow(() -> invalid("link video phải là YouTube hoặc Vimeo (https)")));
            case Block.Graph graph -> {
                boolean finite = Double.isFinite(graph.xMin()) && Double.isFinite(graph.xMax()) && Double.isFinite(graph.yMin()) && Double.isFinite(graph.yMax());
                if (!finite || graph.xMin() >= graph.xMax() || graph.yMin() >= graph.yMax()) {
                    throw invalid("đồ thị: khoảng giá trị phải hữu hạn và nhỏ đến lớn");
                }
                yield graph;
            }
            default -> block;
        };
    }

    private static void requireDistinct(String what, List<String> values) {
        Set<String> seen = new HashSet<>();
        for (String value : values) {
            if (!seen.add(value)) {
                throw invalid(what + " bị trùng: " + value);
            }
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String shortMessage(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        int cut = message.indexOf('\n');
        message = cut > 0 ? message.substring(0, cut) : message;
        return message.length() > 160 ? message.substring(0, 160) : message;
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Nội dung bài không hợp lệ: " + detail + ".");
    }
}
