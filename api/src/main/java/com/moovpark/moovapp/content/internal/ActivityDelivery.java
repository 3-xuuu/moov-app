package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.internal.activity.Block;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * Dựng dữ liệu bài cho HỌC SINH (AGENTS.md, quy tắc 6: không lộ đáp án). Mỗi loại có một hàm riêng, viết rõ từng trường được
 * gửi đi: thêm trường mới vào nội dung bài không tự lộ ra học sinh, vì ở đây phải chủ động thêm.
 *
 * <p>Bỏ đáp án ({@code correct}, {@code answers}, {@code answer}, {@code tolerance}) và lời giải ({@code explanation}, chỉ trả
 * sau khi nộp). ORDER và vế phải của MATCH được xáo ở đây, mỗi lần phát một thứ tự khác. Ảnh và audio đổi từ id sang URL ký.</p>
 */
@Component
public class ActivityDelivery {

    /** Một bài tập lấy từ bản xuất bản (CÓ đáp án): đầu vào của {@link #deliver(UUID, List)}. */
    public record Source(UUID id, String type, String title, int points, ActivityContent content) {
    }

    /** Bài tập đã dựng cho học sinh: {@code content} đã bỏ đáp án. */
    public record Delivered(UUID id, String type, String title, int points, JsonNode content) {
    }

    private final ObjectMapper mapper;
    private final MediaUrls mediaUrls;

    ActivityDelivery(ObjectMapper mapper, MediaUrls mediaUrls) {
        this.mapper = mapper;
        this.mediaUrls = mediaUrls;
    }

    /** Cả bài học: một câu SELECT lấy URL ký của mọi media trong bài. */
    public List<Delivered> deliver(UUID centerId, List<Source> sources) {
        java.util.Set<UUID> mediaIds = new java.util.LinkedHashSet<>();
        sources.forEach(source -> source.content().mediaRefs().forEach(ref -> mediaIds.add(ref.id())));
        java.util.Map<UUID, String> urls = mediaUrls.signed(centerId, mediaIds);
        return sources.stream().map(source -> new Delivered(source.id(), source.type(), source.title(), source.points(), deliver(source.content(), urls::get))).toList();
    }

    /** @param urlOf URL ký theo id media; id không có thì {@code null} (media đã bị gỡ khỏi trung tâm) */
    JsonNode deliver(ActivityContent content, Function<UUID, String> urlOf) {
        ObjectNode out = mapper.createObjectNode();
        switch (content) {
            case ActivityContent.Page page -> out.set("blocks", blocks(page.blocks(), urlOf));
            case ActivityContent.Flashcards flashcards -> {
                ArrayNode cards = out.putArray("cards");
                for (ActivityContent.Flashcards.Card card : flashcards.cards()) {
                    ObjectNode node = cards.addObject();
                    node.put("front", card.front());
                    node.put("back", card.back());
                    putUrl(node, "imageUrl", card.imageMediaId(), urlOf);
                    putUrl(node, "audioUrl", card.audioMediaId(), urlOf);
                }
            }
            case ActivityContent.Mcq mcq -> {
                out.set("prompt", blocks(mcq.prompt(), urlOf));
                out.put("multiple", mcq.multiple());
                ArrayNode options = out.putArray("options");
                for (ActivityContent.Mcq.Option option : mcq.options()) {
                    options.addObject().put("id", option.id()).put("text", option.text());
                }
            }
            case ActivityContent.FillBlank fill -> {
                out.put("text", fill.text());
                out.put("blankCount", fill.blanks().size());
            }
            case ActivityContent.Match match -> {
                ArrayNode lefts = out.putArray("lefts");
                for (ActivityContent.Match.Pair pair : match.pairs()) {
                    ObjectNode node = lefts.addObject();
                    node.put("id", pair.id());
                    node.put("text", pair.left());
                    putUrl(node, "imageUrl", pair.leftImageMediaId(), urlOf);
                }
                // Vế phải mang id của cặp chứa nó và đã xáo: id không cho biết vế nào đi với vế trái nào.
                ArrayNode rights = out.putArray("rights");
                for (ActivityContent.Match.Pair pair : shuffled(match.pairs())) {
                    rights.addObject().put("id", pair.id()).put("text", pair.right());
                }
            }
            case ActivityContent.Order order -> {
                ArrayNode items = out.putArray("items");
                for (ActivityContent.Order.Item item : shuffledNotSame(order.items())) {
                    items.addObject().put("id", item.id()).put("text", item.text());
                }
            }
            case ActivityContent.Numeric numeric -> {
                out.set("prompt", blocks(numeric.prompt(), urlOf));
                if (numeric.unit() != null) {
                    out.put("unit", numeric.unit());
                }
            }
        }
        return out;
    }

    private ArrayNode blocks(List<Block> blocks, Function<UUID, String> urlOf) {
        ArrayNode array = mapper.createArrayNode();
        for (Block block : blocks) {
            ObjectNode node = array.addObject();
            switch (block) {
                case Block.Text text -> node.put("type", "TEXT").put("markdown", text.markdown());
                case Block.Image image -> {
                    node.put("type", "IMAGE");
                    putUrl(node, "url", image.mediaId(), urlOf);
                    if (image.alt() != null) {
                        node.put("alt", image.alt());
                    }
                }
                case Block.Audio audio -> {
                    node.put("type", "AUDIO");
                    putUrl(node, "url", audio.mediaId(), urlOf);
                }
                case Block.Video video -> node.put("type", "VIDEO").put("url", video.url());
                case Block.Graph graph -> {
                    node.put("type", "GRAPH");
                    ArrayNode expressions = node.putArray("expressions");
                    graph.expressions().forEach(expressions::add);
                    node.put("xMin", graph.xMin()).put("xMax", graph.xMax()).put("yMin", graph.yMin()).put("yMax", graph.yMax());
                }
            }
        }
        return array;
    }

    private static void putUrl(ObjectNode node, String field, UUID mediaId, Function<UUID, String> urlOf) {
        String url = mediaId == null ? null : urlOf.apply(mediaId);
        if (url != null) {
            node.put(field, url);
        }
    }

    private static <T> List<T> shuffled(List<T> list) {
        List<T> copy = new ArrayList<>(list);
        Collections.shuffle(copy, ThreadLocalRandom.current());
        return copy;
    }

    /** Xáo cho tới khi khác thứ tự đúng (với 2 mục trở lên): đề không được phát ra đã sẵn đúng thứ tự. */
    private static <T> List<T> shuffledNotSame(List<T> items) {
        List<T> copy = shuffled(items);
        for (int attempts = 0; copy.equals(items) && items.size() > 1 && attempts < 20; attempts++) {
            copy = shuffled(items);
        }
        return copy;
    }
}
