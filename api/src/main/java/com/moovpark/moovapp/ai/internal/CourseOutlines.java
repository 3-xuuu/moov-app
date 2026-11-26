package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Set;

/**
 * Luật của dàn bài cả khoá, dùng cho CẢ dàn bài AI trả về lẫn dàn bài giáo viên đã sửa (dữ liệu từ ngoài, không tin). Kết quả là bản đã làm sạch (cắt khoảng trắng, cắt độ dài) chỉ chứa trường biết; sai luật thì
 * {@link Invalid}. Trần số chương, bài học, bài tập theo {@code content.max_*} của nền tảng (30) và theo mỗi lượt soạn ({@value #MAX_LESSONS} bài học, tổng bài tập {@code ai.studio_course_max_activities}).
 */
final class CourseOutlines {

    static final int MAX_PER_LEVEL = 30;
    static final int MAX_LESSONS = 60;
    static final int MAX_TITLE = 200;

    /** Dàn bài sai luật; {@code code} cho {@code ApiException} hay mã lỗi của job. */
    static final class Invalid extends RuntimeException {
        private final String code;

        Invalid(String code, String message) {
            super(message);
            this.code = code;
        }

        String code() {
            return code;
        }
    }

    private CourseOutlines() {
    }

    /**
     * @param allowedTypes dạng bài được phép trong kế hoạch; @param maxActivities trần tổng số bài tập
     * @throws Invalid {@code OUTLINE_INVALID} (thiếu hay sai dữ liệu), {@code OUTLINE_TOO_LARGE} (vượt trần), {@code ACTIVITY_TYPE_NOT_SUPPORTED}
     */
    static ObjectNode normalize(ObjectMapper json, JsonNode raw, Set<String> allowedTypes, int maxActivities) {
        ObjectNode out = json.createObjectNode();
        out.put("title", title(raw.path("title"), "Khoá học"));
        String description = clip(raw.path("description"), 2_000);
        if (description.isEmpty()) {
            out.putNull("description");
        } else {
            out.put("description", description);
        }
        JsonNode modules = raw.path("modules");
        if (!modules.isArray() || modules.isEmpty() || modules.size() > MAX_PER_LEVEL) {
            throw new Invalid("OUTLINE_INVALID", "Dàn bài cần từ 1 đến " + MAX_PER_LEVEL + " chương.");
        }
        ArrayNode outModules = out.putArray("modules");
        int lessons = 0;
        int activities = 0;
        for (JsonNode module : modules) {
            ObjectNode m = outModules.addObject().put("title", title(module.path("title"), "Chương"));
            JsonNode moduleLessons = module.path("lessons");
            if (!moduleLessons.isArray() || moduleLessons.isEmpty() || moduleLessons.size() > MAX_PER_LEVEL) {
                throw new Invalid("OUTLINE_INVALID", "Mỗi chương cần từ 1 đến " + MAX_PER_LEVEL + " bài học.");
            }
            ArrayNode outLessons = m.putArray("lessons");
            for (JsonNode lesson : moduleLessons) {
                lessons++;
                ObjectNode l = outLessons.addObject().put("title", title(lesson.path("title"), "Bài học"));
                String objective = clip(lesson.path("objective"), 1_000);
                if (objective.isEmpty()) {
                    l.putNull("objective");
                } else {
                    l.put("objective", objective);
                }
                JsonNode plan = lesson.path("plan");
                if (!plan.isArray() || plan.size() > MAX_PER_LEVEL) {
                    throw new Invalid("OUTLINE_INVALID", "Mỗi bài học tối đa " + MAX_PER_LEVEL + " bài tập.");
                }
                ArrayNode outPlan = l.putArray("plan");
                for (JsonNode entry : plan) {
                    String type = entry.path("type").asText("");
                    if (!allowedTypes.contains(type)) {
                        throw new Invalid("ACTIVITY_TYPE_NOT_SUPPORTED", "Loại bài " + (type.isEmpty() ? "(trống)" : type) + " không được phép trong dàn bài.");
                    }
                    String topic = clip(entry.path("topic"), 300);
                    if (topic.isEmpty()) {
                        throw new Invalid("OUTLINE_INVALID", "Mỗi bài tập cần có chủ đề.");
                    }
                    outPlan.addObject().put("type", type).put("topic", topic);
                    activities++;
                }
            }
        }
        if (lessons > MAX_LESSONS || activities > maxActivities) {
            throw new Invalid("OUTLINE_TOO_LARGE", "Một lần tạo khoá tối đa " + MAX_LESSONS + " bài học và " + maxActivities + " bài tập (đang có " + lessons + " bài học, " + activities + " bài tập).");
        }
        if (activities == 0) {
            throw new Invalid("OUTLINE_INVALID", "Dàn bài cần ít nhất một bài tập.");
        }
        return out;
    }

    private static String title(JsonNode value, String fallback) {
        String text = clip(value, MAX_TITLE);
        if (text.isEmpty()) {
            throw new Invalid("OUTLINE_INVALID", "Thiếu tên " + fallback.toLowerCase(java.util.Locale.ROOT) + ".");
        }
        return text;
    }

    private static String clip(JsonNode value, int max) {
        String text = value.isTextual() ? value.asText().strip() : "";
        return text.length() > max ? text.substring(0, max).strip() : text;
    }
}
