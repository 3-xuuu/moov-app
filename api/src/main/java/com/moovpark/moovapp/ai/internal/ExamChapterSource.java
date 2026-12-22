package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.StudioDrafts;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Chữ của một chương khoá, làm nguồn cho AI soạn đề: chỉ lấy trường CHỮ của bài tập (không id, media, URL, mã hay dự án mẫu), bỏ đề thi có sẵn và bài dự án.
 * Đáp án đúng được đánh dấu, để AI không hiểu phương án nhiễu hay mệnh đề sai là kiến thức của bài.
 */
final class ExamChapterSource {

    private static final Set<String> TEXT_KEYS = Set.of("markdown", "text", "prompt", "front", "back", "left", "right", "answers", "explanation", "partnerName");
    private static final Set<String> PROJECT_TYPES = Set.of("APP_BUILDER", "BLOCK_STAGE", "BLOCK_JR", "CODE_GRID");
    private static final Pattern LINKS = Pattern.compile("(?i)\\bhttps?://\\S+");

    private ExamChapterSource() {
    }

    /** @return chữ của chương trong {@code maxChars}, chia đều cho các bài học ({@link StudioJobService#fitAll}); chuỗi rỗng khi chương không có bài nào dùng được */
    static String of(StudioDrafts.SourceModule module, int maxChars) {
        List<String> lessons = new ArrayList<>();
        for (StudioDrafts.SourceLesson lesson : module.lessons()) {
            if ("EXAM".equals(lesson.kind())) {
                continue;
            }
            List<String> texts = new ArrayList<>();
            for (StudioDrafts.SourceActivity activity : lesson.activities()) {
                if (!PROJECT_TYPES.contains(activity.type())) {
                    collect(activity.content(), "", texts);
                }
            }
            if (!texts.isEmpty()) {
                lessons.add("## " + lesson.title() + "\n" + LINKS.matcher(String.join("\n", texts)).replaceAll(""));
            }
        }
        if (lessons.isEmpty()) {
            return "";
        }
        String head = "# " + module.title() + "\n";
        return head + StudioJobService.fitAll(lessons, Math.max(0, maxChars - head.length()));
    }

    private static void collect(JsonNode node, String key, List<String> out) {
        if (node.isTextual()) {
            if (TEXT_KEYS.contains(key) && !node.asText().isBlank()) {
                out.add(node.asText().strip());
            }
        } else if (node.isArray()) {
            node.forEach(child -> collect(child, key, out));
        } else if (node.isObject()) {
            boolean correct = node.path("correct").asBoolean(false);
            // Câu đúng/sai của bài đọc: {prompt, answer: "FALSE"}.
            String verdict = node.path("answer").isTextual() ? node.path("answer").asText() : null;
            node.properties().forEach(entry -> {
                JsonNode value = entry.getValue();
                if (correct && "text".equals(entry.getKey()) && value.isTextual()) {
                    out.add(value.asText().strip() + " (correct answer)");
                } else if (verdict != null && "prompt".equals(entry.getKey()) && value.isTextual()) {
                    out.add(value.asText().strip() + " (" + verdict + ")");
                } else {
                    collect(value, entry.getKey(), out);
                }
            });
            // Câu nhập số: đáp án là số, không phải chữ.
            if (node.path("answer").isNumber()) {
                String unit = node.path("unit").asText("");
                out.add("(correct answer: " + node.path("answer").decimalValue().stripTrailingZeros().toPlainString() + (unit.isBlank() ? "" : " " + unit.strip()) + ")");
            }
        }
    }
}
