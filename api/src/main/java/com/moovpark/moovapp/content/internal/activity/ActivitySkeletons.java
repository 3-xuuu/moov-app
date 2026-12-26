package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * "Khung" của một bài tập (khoá nhiều ngôn ngữ, V83): mọi thứ KHÔNG phải chữ người học đọc. Hai bản của cùng một bài (gốc và bản dịch) phải cùng khung: cùng id, cùng cờ đúng, cùng số lựa
 * chọn, chỗ trống, cặp, lượt; cùng đáp số, sai số, lưới, khối, test và lời giải của bài lập trình; cùng audio và dự án mẫu; ảnh của khối {@code IMAGE} thì chỉ cần có ở cả hai bản (bản dịch được thay bằng ảnh theo ngôn ngữ). Chỉ chữ và ảnh được khác. So sánh bằng cách che chữ ở hai bản rồi so cây JSON.
 *
 * <p>Chữ được che theo TÊN TRƯỜNG (không theo loại bài), nên thêm loại bài mới có trường chữ mới thì thêm tên trường vào {@link #TEXT} hay {@link #OPTIONAL}; quên thì bản dịch bị coi là
 * lệch khung (an toàn: bị từ chối, không lọt đáp án sai).</p>
 */
public final class ActivitySkeletons {

    /** Trường chữ bắt buộc: giá trị chữ bị che (số lượng giữ nguyên). Trường là mảng khối ({@code prompt}, {@code passage}) thì che các chữ bên trong. */
    private static final Set<String> TEXT = Set.of("markdown", "text", "front", "back", "left", "right", "partnerName", "prompt", "say");

    /** Trường chữ tuỳ chọn: có hay không, dài ngắn thế nào cũng không tính. */
    private static final Set<String> OPTIONAL = Set.of("explanation", "phonetic", "example", "alt", "unit", "aiGuide", "visualFacts");

    /** Danh sách chữ chấp nhận được (đáp án điền từ): số lượng đáp án đổi theo ngôn ngữ nên chỉ còn "có đáp án". */
    private static final Set<String> ANSWER_LISTS = Set.of("answers");

    /** Danh sách chữ cùng số phần tử ở hai bản (gợi ý của Bí kíp, Nhóm 13; ý gợi của thẻ đề nói, Nhóm 15): từng phần tử bị che. */
    private static final Set<String> TEXT_LISTS = Set.of("hints", "cues");

    /** Thuộc tính thành phần App Inventor là chữ hiện cho người học. */
    private static final Set<String> APP_PROPS = Set.of("Text", "Hint");

    private ActivitySkeletons() {
    }

    /** {@code true} nếu hai nội dung (đã qua {@code ActivityCodec}) cùng khung. */
    public static boolean sameAs(JsonNode base, JsonNode variant) {
        return same(withoutListeningAudio(mask(base, "")), withoutListeningAudio(mask(variant, "")));
    }

    /** Bài nghe: mỗi ngôn ngữ một file đọc đúng lời băng của nó, nên file và băm không thuộc khung ({@code ListeningScripts.alignAudio} lo phần khớp). */
    private static JsonNode withoutListeningAudio(JsonNode masked) {
        if (masked instanceof ObjectNode object && object.has("maxPlays")) {
            object.remove("audioMediaId");
            object.remove("audioScriptHash");
        }
        return masked;
    }

    private static JsonNode mask(JsonNode node, String parentKey) {
        if (node.isObject()) {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            boolean image = "IMAGE".equals(node.path("type").asText());
            // Dự án mẫu App Inventor: chữ nút, nhãn, gợi ý (props.Text, props.Hint) và khối chữ đổi theo ngôn ngữ; màu, ảnh, id, loại, cây khối giữ nguyên.
            boolean textBlock = "text".equals(node.path("type").asText());
            boolean props = parentKey.equals("props");
            for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> field = it.next();
                String key = field.getKey();
                JsonNode value = field.getValue();
                if (OPTIONAL.contains(key)) {
                    continue;
                }
                // Ảnh trong đề bài có thể có chữ (tên khối, lời thoại): bản dịch được dùng ảnh khác của chính trung tâm. Còn ảnh phải CÓ ở cả hai bản. Audio, dự án mẫu vẫn phải giống hệt.
                if (image && "mediaId".equals(key)) {
                    out.put(key, "");
                    continue;
                }
                if (props && APP_PROPS.contains(key) && value.isTextual()) {
                    out.put(key, "");
                    continue;
                }
                if (textBlock && "value".equals(key) && value.isTextual()) {
                    out.put(key, "");
                    continue;
                }
                if (ANSWER_LISTS.contains(key) && value.isArray()) {
                    ArrayNode masked = out.putArray(key);
                    masked.add("");
                } else if (TEXT_LISTS.contains(key) && value.isArray()) {
                    ArrayNode masked = out.putArray(key);
                    value.forEach(item -> masked.add(""));
                } else if (TEXT.contains(key) && value.isTextual()) {
                    out.put(key, "");
                } else {
                    out.set(key, mask(value, key));
                }
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            node.forEach(item -> out.add(mask(item, parentKey)));
            return out;
        }
        return node;
    }

    /** So cây JSON: số so theo giá trị (IntNode 1 và LongNode 1 là một), còn lại như {@code equals}. */
    private static boolean same(JsonNode a, JsonNode b) {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue()) == 0;
        }
        if (a.isObject() && b.isObject()) {
            if (a.size() != b.size()) {
                return false;
            }
            for (Iterator<Map.Entry<String, JsonNode>> it = a.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> field = it.next();
                JsonNode other = b.get(field.getKey());
                if (other == null || !same(field.getValue(), other)) {
                    return false;
                }
            }
            return true;
        }
        if (a.isArray() && b.isArray()) {
            if (a.size() != b.size()) {
                return false;
            }
            for (int i = 0; i < a.size(); i++) {
                if (!same(a.get(i), b.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return a.equals(b);
    }
}
