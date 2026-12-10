package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Set;

/**
 * Phần CHỮ dịch được của ba loại bài dự án ({@code BLOCK_STAGE}, {@code BLOCK_JR}, {@code APP_BUILDER}; Nhóm 11, K9b). Hàm thuần, dùng chung cho {@code ai} (gửi và nhận bản dịch)
 * và {@code content} (ghi bản dịch, giữ bản dịch theo bài gốc).
 *
 * <p>Phạm vi chỉ HƯỚNG DẪN: {@code prompt} (đề bài: chỉ khối chữ {@code TEXT}) và {@code explanation}. Mọi thứ khác của bài giữ nguyên bản gốc, KHÔNG BAO GIỜ đi qua AI: dự án mẫu
 * ({@code design}, {@code blocks}, {@code starterMediaId}), tiêu chí ({@code rubric}: tên sprite, opcode, loại thành phần là mã máy đọc, không phải chữ), id và media. Chữ trong dự án mẫu
 * (nhãn nút, tên nhân vật) dự án và rubric tham chiếu theo đúng chữ gốc, dịch thì chấm sai.</p>
 */
public final class ProjectTexts {

    /** Loại bài dự án. Đổi một nơi thì đổi cả {@code StudioJobService.TRANSLATE_TYPES} (đã gồm ba loại này) và web {@code aiGenerate.ts}. */
    public static final Set<String> TYPES = Set.of("BLOCK_STAGE", "BLOCK_JR", "APP_BUILDER");

    private static final int MAX_MARKDOWN = 4_000;
    private static final int MAX_EXPLANATION = 1_000;

    private ProjectTexts() {
    }

    public static boolean isProjectType(String type) {
        return type != null && TYPES.contains(type);
    }

    /**
     * Chỉ {@code prompt} và {@code explanation} của bài: thứ DUY NHẤT gửi cho ai-service khi dịch bài dự án. Khối ảnh, audio, video, đồ thị trong đề đi kèm nguyên vẹn (AI không có gì để dịch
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
            }
        }
        String explanation = translated.path("explanation").asText("");
        if (base.path("explanation").isTextual() && !explanation.isBlank() && explanation.length() <= MAX_EXPLANATION) {
            out.put("explanation", explanation);
        }
        return out;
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
