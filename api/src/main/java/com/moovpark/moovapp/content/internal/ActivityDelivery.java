package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.internal.activity.ActivityTokens;
import com.moovpark.moovapp.content.internal.activity.Block;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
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
    public record Source(UUID versionId, UUID id, String type, String title, int points, ActivityContent content) {
    }

    /** Bài tập đã dựng cho học sinh: {@code content} đã bỏ đáp án. */
    public record Delivered(UUID id, String type, String title, int points, JsonNode content) {
    }

    private final ObjectMapper mapper;
    private final MediaUrls mediaUrls;
    private final ActivityTokens tokens;

    ActivityDelivery(ObjectMapper mapper, MediaUrls mediaUrls, ActivityTokens tokens) {
        this.mapper = mapper;
        this.mediaUrls = mediaUrls;
        this.tokens = tokens;
    }

    /** Cả bài học: một câu SELECT lấy URL ký của mọi media trong bài. */
    public List<Delivered> deliver(UUID centerId, List<Source> sources) {
        java.util.Set<UUID> mediaIds = new java.util.LinkedHashSet<>();
        sources.forEach(source -> source.content().mediaRefs().forEach(ref -> mediaIds.add(ref.id())));
        java.util.Map<UUID, String> urls = mediaUrls.signed(centerId, mediaIds);
        return sources.stream().map(source -> new Delivered(source.id(), source.type(), source.title(), source.points(),
                deliver(source.content(), urls::get, (purpose, itemId) -> tokens.token(purpose, source.versionId(), source.id(), itemId)))).toList();
    }

    /** URL ký của các media thuộc {@code centerId}; id không có thì vắng (sổ tay từ vựng, B14). */
    public java.util.Map<UUID, String> signedUrls(UUID centerId, java.util.Collection<UUID> mediaIds) {
        return mediaUrls.signed(centerId, mediaIds);
    }

    /** @param urlOf URL ký theo id media; id không có thì {@code null} (media đã bị gỡ khỏi trung tâm) */
    JsonNode deliver(ActivityContent content, Function<UUID, String> urlOf, BiFunction<String, String, String> tokenOf) {
        ObjectNode out = mapper.createObjectNode();
        switch (content) {
            case ActivityContent.Page page -> out.set("blocks", blocks(page.blocks(), urlOf));
            // Bài đọc kèm câu con (B25): phần đề và câu hỏi công khai; đáp án đúng (correct, answer, answers), caseSensitive và lời giải thích KHÔNG đi.
            case ActivityContent.Passage passage -> {
                out.set("blocks", blocks(passage.blocks(), urlOf));
                ArrayNode questions = out.putArray("questions");
                for (ActivityContent.Passage.Question q : passage.questions()) {
                    ObjectNode node = questions.addObject();
                    node.put("id", q.id());
                    node.put("kind", q.kind().name());
                    node.put("prompt", q.prompt());
                    if (q.kind() == ActivityContent.Passage.Kind.MCQ) {
                        node.put("multiple", q.multiple());
                        ArrayNode options = node.putArray("options");
                        for (ActivityContent.Passage.Option option : q.options()) {
                            options.addObject().put("id", option.id()).put("text", option.text());
                        }
                    }
                }
            }
            // Xưởng App (B28): đề, dự án mẫu (điểm xuất phát của em), rubric (tiêu chí, công khai) và ảnh, âm thanh của bài. Lời giải thích KHÔNG đi.
            case ActivityContent.AppBuilder app -> {
                out.set("prompt", blocks(app.prompt(), urlOf));
                out.set("design", app.design());
                out.set("blocks", app.blocks());
                ObjectNode rubric = out.putObject("rubric");
                ArrayNode components = rubric.putArray("requiredComponents");
                app.rubric().requiredComponents().forEach(components::add);
                ArrayNode events = rubric.putArray("requiredEvents");
                app.rubric().requiredEvents().forEach(events::add);
                rubric.put("minBlocks", app.rubric().minBlocks());
                ArrayNode assets = out.putArray("assets");
                for (UUID id : app.imageMediaIds()) {
                    ObjectNode node = assets.addObject();
                    node.put("id", id.toString());
                    node.put("kind", "IMAGE");
                    putUrl(node, "url", id, urlOf);
                }
                for (UUID id : app.audioMediaIds()) {
                    ObjectNode node = assets.addObject();
                    node.put("id", id.toString());
                    node.put("kind", "AUDIO");
                    putUrl(node, "url", id, urlOf);
                }
            }
            // Sân khấu Khối (S1): đề, có dự án mẫu hay không (file mẫu do workshop phát qua endpoint riêng, không có URL ký ở đây) và rubric (công khai). Lời giải thích KHÔNG đi.
            case ActivityContent.Stage stage -> {
                out.set("prompt", blocks(stage.prompt(), urlOf));
                out.put("hasStarter", stage.starterMediaId() != null);
                ObjectNode rubric = out.putObject("rubric");
                ArrayNode sprites = rubric.putArray("requiredSprites");
                stage.rubric().requiredSprites().forEach(sprites::add);
                ArrayNode opcodes = rubric.putArray("requiredOpcodes");
                stage.rubric().requiredOpcodes().forEach(opcodes::add);
                ArrayNode events = rubric.putArray("requiredEvents");
                stage.rubric().requiredEvents().forEach(events::add);
                rubric.put("minBlocks", stage.rubric().minBlocks());
            }
            // Sân khấu Bé (J1): như Sân khấu Khối: đề, có dự án mẫu hay không và rubric (công khai). Lời giải thích và starterMediaId KHÔNG đi.
            case ActivityContent.Jr jr -> {
                out.set("prompt", blocks(jr.prompt(), urlOf));
                out.put("hasStarter", jr.starterMediaId() != null);
                ObjectNode rubric = out.putObject("rubric");
                rubric.put("minSprites", jr.rubric().minSprites());
                rubric.put("minPages", jr.rubric().minPages());
                ArrayNode opcodes = rubric.putArray("requiredOpcodes");
                jr.rubric().requiredOpcodes().forEach(opcodes::add);
                rubric.put("minBlocks", jr.rubric().minBlocks());
            }
            // Lập trình bằng chữ (B27): đề, ngôn ngữ, mã khởi đầu, giờ mỗi test và MỌI đầu vào; đầu ra mong đợi chỉ của test không ẩn. Lời giải mẫu và lời giải thích KHÔNG đi.
            case ActivityContent.CodeText code -> {
                out.set("prompt", blocks(code.prompt(), urlOf));
                out.put("language", code.language().name());
                out.put("starterCode", code.starterCode());
                out.put("timeLimitSeconds", code.timeLimitSeconds());
                ArrayNode tests = out.putArray("tests");
                for (ActivityContent.CodeText.TestCase test : code.tests()) {
                    ObjectNode node = tests.addObject();
                    node.put("id", test.id());
                    node.put("input", test.input());
                    node.put("hidden", test.hidden());
                    if (!test.hidden()) {
                        node.put("expected", test.expected());
                    }
                }
            }
            // Lập trình Robot (B24): lưới, khối cho phép và hai mốc là công khai; lời giải mẫu (sampleSolution) và lời giải thích KHÔNG đi.
            case ActivityContent.CodeGrid grid -> {
                out.set("prompt", blocks(grid.prompt(), urlOf));
                ArrayNode rows = out.putArray("rows");
                grid.rows().forEach(rows::add);
                ArrayNode allowed = out.putArray("allowedBlocks");
                grid.allowedBlocks().forEach(allowed::add);
                out.put("maxBlocks", grid.maxBlocks());
                out.put("starBlocks", grid.starBlocks());
            }
            case ActivityContent.Flashcards flashcards -> {
                ArrayNode cards = out.putArray("cards");
                for (ActivityContent.Flashcards.Card card : flashcards.cards()) {
                    ObjectNode node = cards.addObject();
                    node.put("id", card.id());
                    node.put("front", card.front());
                    node.put("back", card.back());
                    if (card.phonetic() != null) {
                        node.put("phonetic", card.phonetic());
                    }
                    if (card.example() != null) {
                        node.put("example", card.example());
                    }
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
                // Id gửi đi là token mờ, KHÔNG phải id của cặp: nếu hai vế của một cặp mang cùng id thì học sinh nối theo id là
                // đúng hết. Vế trái và vế phải dùng hai "mục đích" khác nhau nên hai token của một cặp không liên quan nhau.
                ArrayNode lefts = out.putArray("lefts");
                for (ActivityContent.Match.Pair pair : match.pairs()) {
                    ObjectNode node = lefts.addObject();
                    node.put("id", tokenOf.apply(ActivityTokens.MATCH_LEFT, pair.id()));
                    node.put("text", pair.left());
                    putUrl(node, "imageUrl", pair.leftImageMediaId(), urlOf);
                }
                ArrayNode rights = out.putArray("rights");
                for (ActivityContent.Match.Pair pair : shuffled(match.pairs())) {
                    rights.addObject().put("id", tokenOf.apply(ActivityTokens.MATCH_RIGHT, pair.id())).put("text", pair.right());
                }
            }
            case ActivityContent.Order order -> {
                // Xáo ĐỀU, kể cả có thể ra đúng thứ tự (xác suất 1/n!). Loại trừ thứ tự đúng sẽ lộ đáp án: với n = 2 thứ tự
                // phát ra luôn là đảo của đáp án, và với n lớn hơn, thứ tự không bao giờ xuất hiện qua nhiều lần tải lại là đáp án.
                ArrayNode items = out.putArray("items");
                for (ActivityContent.Order.Item item : shuffled(order.items())) {
                    items.addObject().put("id", tokenOf.apply(ActivityTokens.ORDER_ITEM, item.id())).put("text", item.text());
                }
            }
            case ActivityContent.Dialogue dialogue -> {
                // Lời của nhân vật công khai (kịch bản không rẽ nhánh); lượt của học sinh chỉ có id và chữ của từng câu, KHÔNG có
                // cờ correct. Câu chọn được xáo mỗi lần phát (giáo viên hay đặt câu đúng lên đầu); thứ tự lượt thì giữ nguyên.
                out.put("partnerName", dialogue.partnerName());
                ArrayNode turns = out.putArray("turns");
                for (ActivityContent.Dialogue.Turn turn : dialogue.turns()) {
                    ObjectNode node = turns.addObject();
                    node.put("id", turn.id());
                    node.put("speaker", turn.speaker().name());
                    if (turn.speaker() == ActivityContent.Dialogue.Speaker.PARTNER) {
                        node.put("text", turn.text());
                        putUrl(node, "audioUrl", turn.audioMediaId(), urlOf);
                    } else {
                        ArrayNode options = node.putArray("options");
                        for (ActivityContent.Dialogue.Option option : shuffled(turn.options())) {
                            options.addObject().put("id", option.id()).put("text", option.text());
                        }
                    }
                }
            }
            case ActivityContent.Speaking speaking -> {
                if (speaking.prompt() != null && !speaking.prompt().isEmpty()) {
                    out.set("prompt", blocks(speaking.prompt(), urlOf));
                }
                ArrayNode sentences = out.putArray("sentences");
                for (ActivityContent.Speaking.Sentence sentence : speaking.sentences()) {
                    ObjectNode node = sentences.addObject();
                    node.put("id", sentence.id());
                    node.put("text", sentence.text());
                    putUrl(node, "audioUrl", sentence.audioMediaId(), urlOf);
                }
            }
            case ActivityContent.Writing writing -> {
                out.set("prompt", blocks(writing.prompt(), urlOf));
                if (writing.maxWords() != null) {
                    out.put("maxWords", writing.maxWords());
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
}
