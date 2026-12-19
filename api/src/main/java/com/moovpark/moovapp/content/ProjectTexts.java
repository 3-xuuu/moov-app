package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Set;

/**
 * Phần CHỮ dịch được của ba loại bài dự án ({@code BLOCK_STAGE}, {@code BLOCK_JR}, {@code APP_BUILDER}; Nhóm 11, K9b). Hàm thuần, dùng chung cho {@code ai} (gửi và nhận bản dịch)
 * và {@code content} (ghi bản dịch, giữ bản dịch theo bài gốc).
 *
 * <p>Phạm vi chỉ HƯỚNG DẪN: {@code prompt} (đề bài: chỉ khối chữ {@code TEXT}), {@code explanation} và chữ của Bí kíp ({@code guide.say}, {@code guide.hints}; Nhóm 13: tên khối của Bí kíp là mã máy, KHÔNG gửi). Mọi thứ khác của bài giữ nguyên bản gốc, KHÔNG BAO GIỜ đi qua AI: dự án mẫu
 * ({@code design}, {@code blocks}, {@code starterMediaId}), tiêu chí ({@code rubric}: tên sprite, opcode, loại thành phần là mã máy đọc, không phải chữ), id và media. Chữ trong dự án mẫu
 * (nhãn nút, tên nhân vật) dự án và rubric tham chiếu theo đúng chữ gốc, dịch thì chấm sai.</p>
 */
public final class ProjectTexts {

    /** Loại bài dự án. Đổi một nơi thì đổi cả {@code StudioJobService.TRANSLATE_TYPES} (đã gồm ba loại này) và web {@code aiGenerate.ts}. */
    public static final Set<String> TYPES = Set.of("BLOCK_STAGE", "BLOCK_JR", "APP_BUILDER");

    private static final int MAX_MARKDOWN = 4_000;
    private static final int MAX_EXPLANATION = 1_000;
    private static final int MAX_SAY = 160;

    private ProjectTexts() {
    }

    public static boolean isProjectType(String type) {
        return type != null && TYPES.contains(type);
    }

    /**
     * Chỉ {@code prompt}, {@code explanation} và chữ của {@code guide} ({@code say}, {@code hints}) của bài: thứ DUY NHẤT gửi cho ai-service khi dịch bài dự án. Khối ảnh, audio, video, đồ thị trong đề đi kèm nguyên vẹn (AI không có gì để dịch
     * ở đó, nhưng giữ đúng vị trí để đối chiếu).
     */
    public static ObjectNode projection(JsonNode content) {
        ObjectNode out = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        if (content.path("prompt").isArray()) {
            out.set("prompt", content.path("prompt").deepCopy());
        }
        if (content.path("explanation").isTextual() && !content.path("explanation").asText().isBlank()) {
            out.put("explanation", content.path("explanation").asText());
        }
        JsonNode guide = content.path("guide");
        if (guide.isObject()) {
            ObjectNode copy = out.putObject("guide");
            copy.put("say", guide.path("say").asText(""));
            com.fasterxml.jackson.databind.node.ArrayNode hints = copy.putArray("hints");
            guide.path("hints").forEach(hint -> hints.add(hint.asText("")));
        }
        return out;
    }

    /**
     * Nội dung bài gốc với chữ hướng dẫn thay bằng bản dịch. Chỉ nhận: khối chữ {@code TEXT} của {@code prompt} (cùng số khối, cùng loại khối với bản gốc: lệch thì giữ đề gốc) và
     * {@code explanation} (chỉ khi bài gốc có). Mọi trường khác của {@code translated} bị BỎ: AI có đổi dự án mẫu, rubric hay id cũng không vào được.
     *
     * @param base nội dung bài gốc (đã qua {@code ActivityCodec}); @param translated nội dung AI (hay giáo viên) trả, chỉ cần có {@code prompt} và {@code explanation}
     */
    public static ObjectNode overlay(JsonNode base, JsonNode translated) {
        ObjectNode out = base.deepCopy();
        JsonNode basePrompt = base.path("prompt");
        JsonNode prompt = translated.path("prompt");
        if (sameShape(basePrompt, prompt)) {
            for (int i = 0; i < basePrompt.size(); i++) {
                String markdown = prompt.get(i).path("markdown").asText("");
                if ("TEXT".equals(basePrompt.get(i).path("type").asText()) && !markdown.isBlank() && markdown.length() <= MAX_MARKDOWN) {
                    ((ObjectNode) out.path("prompt").get(i)).put("markdown", markdown);
                }
                // Ảnh có chữ theo ngôn ngữ: bản dịch dùng ảnh khác (CourseTextService kiểm ảnh thuộc trung tâm sau khi ghép) và chú thích của nó.
                if ("IMAGE".equals(basePrompt.get(i).path("type").asText()) && prompt.get(i).path("mediaId").isTextual()) {
                    ObjectNode image = (ObjectNode) out.path("prompt").get(i);
                    image.put("mediaId", prompt.get(i).path("mediaId").asText());
                    if (prompt.get(i).path("alt").isTextual() && prompt.get(i).path("alt").asText().length() <= MAX_MARKDOWN) {
                        image.put("alt", prompt.get(i).path("alt").asText());
                    }
                }
            }
        }
        overlayStarterTexts(base, translated, out);
        String explanation = translated.path("explanation").asText("");
        if (base.path("explanation").isTextual() && !explanation.isBlank() && explanation.length() <= MAX_EXPLANATION) {
            out.put("explanation", explanation);
        }
        overlayGuide(base.path("guide"), translated.path("guide"), out);
        return out;
    }


    /** Thuộc tính thành phần là chữ hiện cho người học (App Inventor): bản dịch được đổi chữ ở đây, mọi thuộc tính khác (màu, ảnh, cỡ chữ) giữ như bản gốc. */
    private static final Set<String> APP_TEXT_PROPS = Set.of("Text", "Hint");
    private static final int MAX_STARTER_TEXT = 500;

    /**
     * Chữ trong dự án mẫu của bài App Inventor ({@code design.components[].props.Text/Hint} và khối chữ {@code {"type":"text","value"}}) theo ngôn ngữ người học. Chỉ ghép khi bản dịch CÙNG cấu trúc với bản gốc
     * (cùng thành phần, id, loại, màn, cùng cây khối): lệch thì giữ chữ gốc. Tiêu chí chấm của App Inventor đọc loại thành phần và sự kiện ({@code Button.Click}), không đọc chữ, nên đổi chữ không làm chấm sai.
     */
    private static void overlayStarterTexts(JsonNode base, JsonNode translated, ObjectNode out) {
        JsonNode baseComponents = base.path("design").path("components");
        JsonNode components = translated.path("design").path("components");
        if (baseComponents.isArray() && components.isArray() && baseComponents.size() == components.size() && out.path("design").path("components") instanceof com.fasterxml.jackson.databind.node.ArrayNode target) {
            boolean ok = true;
            for (int i = 0; ok && i < baseComponents.size(); i++) {
                JsonNode b = baseComponents.get(i);
                JsonNode t = components.get(i);
                ok = b.path("id").asText().equals(t.path("id").asText()) && b.path("type").asText().equals(t.path("type").asText())
                        && b.path("screen").asText().equals(t.path("screen").asText()) && b.path("parent").asText().equals(t.path("parent").asText());
            }
            for (int i = 0; ok && i < baseComponents.size(); i++) {
                JsonNode props = baseComponents.get(i).path("props");
                for (String key : APP_TEXT_PROPS) {
                    String value = components.get(i).path("props").path(key).asText("");
                    if (props.path(key).isTextual() && !value.isBlank() && value.length() <= MAX_STARTER_TEXT) {
                        ((ObjectNode) target.get(i).path("props")).put(key, value);
                    }
                }
            }
        }
        if (base.path("blocks").isArray() && translated.path("blocks").isArray() && out.path("blocks").isArray()) {
            JsonNode merged = mergeTextBlocks(base.path("blocks"), translated.path("blocks"));
            if (merged != null) {
                out.set("blocks", merged);
            }
        }
    }

    /** Bản gốc với giá trị của khối chữ lấy từ bản dịch; {@code null} nếu hai cây khối khác cấu trúc (khác khoá, loại hay số phần tử). */
    private static JsonNode mergeTextBlocks(JsonNode base, JsonNode variant) {
        if (base.isObject() && variant.isObject()) {
            if (base.size() != variant.size()) {
                return null;
            }
            ObjectNode copy = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            boolean textBlock = "text".equals(base.path("type").asText());
            for (java.util.Iterator<java.util.Map.Entry<String, JsonNode>> it = base.fields(); it.hasNext(); ) {
                java.util.Map.Entry<String, JsonNode> field = it.next();
                JsonNode other = variant.get(field.getKey());
                if (other == null) {
                    return null;
                }
                if (textBlock && "value".equals(field.getKey()) && field.getValue().isTextual() && other.isTextual()) {
                    String value = other.asText();
                    copy.put(field.getKey(), !value.isBlank() && value.length() <= MAX_STARTER_TEXT ? value : field.getValue().asText());
                    continue;
                }
                JsonNode merged = mergeTextBlocks(field.getValue(), other);
                if (merged == null) {
                    return null;
                }
                copy.set(field.getKey(), merged);
            }
            return copy;
        }
        if (base.isArray() && variant.isArray()) {
            if (base.size() != variant.size()) {
                return null;
            }
            com.fasterxml.jackson.databind.node.ArrayNode copy = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
            for (int i = 0; i < base.size(); i++) {
                JsonNode merged = mergeTextBlocks(base.get(i), variant.get(i));
                if (merged == null) {
                    return null;
                }
                copy.add(merged);
            }
            return copy;
        }
        boolean same = base.isNumber() && variant.isNumber() ? base.decimalValue().compareTo(variant.decimalValue()) == 0 : base.equals(variant);
        return same ? base : null;
    }

    /** Chữ Bí kíp dịch ghép vào bản gốc: {@code say} và từng gợi ý, chỉ khi cùng số gợi ý và chữ nào cũng không trống, không dài quá trần (lệch thì giữ chữ gốc của Bí kíp). Khối và media giữ nguyên bản gốc. */
    private static void overlayGuide(JsonNode base, JsonNode translated, ObjectNode out) {
        if (!base.isObject() || !translated.isObject() || !(out.path("guide") instanceof ObjectNode guide)) {
            return;
        }
        JsonNode baseHints = base.path("hints");
        JsonNode hints = translated.path("hints");
        String say = translated.path("say").asText("");
        boolean ok = !say.isBlank() && say.length() <= MAX_SAY && baseHints.isArray() && hints.isArray() && hints.size() == baseHints.size();
        for (int i = 0; ok && i < hints.size(); i++) {
            ok = hints.get(i).isTextual() && !hints.get(i).asText().isBlank() && hints.get(i).asText().length() <= MAX_SAY;
        }
        if (ok) {
            guide.put("say", say);
            guide.set("hints", hints.deepCopy());
        }
    }

    /** Cùng số khối và cùng loại từng khối (chữ có thể khác): chỉ khi đó chữ dịch của đề ghép được vào đề gốc từng khối một. */
    public static boolean sameShape(JsonNode basePrompt, JsonNode variantPrompt) {
        if (!basePrompt.isArray() || !variantPrompt.isArray() || basePrompt.size() != variantPrompt.size()) {
            return false;
        }
        for (int i = 0; i < basePrompt.size(); i++) {
            if (!basePrompt.get(i).path("type").asText().equals(variantPrompt.get(i).path("type").asText())) {
                return false;
            }
        }
        return true;
    }
}
