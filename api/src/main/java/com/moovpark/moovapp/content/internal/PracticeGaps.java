package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.TalkTasks;
import com.moovpark.moovapp.content.WritingGuide;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Chỗ còn chưa soạn của một bài tập trong đề tạo từ mẫu. Một bộ kiểm dùng chung cho nút xuất bản và danh sách cạnh từng câu ở Studio. */
final class PracticeGaps {

    static final String PROMPT = "PROMPT";
    static final String IMAGE = "IMAGE";
    static final String INFO = "INFO";

    record Gap(UUID activityId, int position, String missing) {
    }

    private PracticeGaps() {
    }

    /**
     * {@code PROMPT}: đề (hay câu đọc to) còn chữ {@link PracticeTemplates#PLACEHOLDER}. {@code IMAGE}: mô tả tranh còn là chữ đó, hoặc bài viết cần hình mà chưa có khối ảnh
     * (chỉ bài học có đặt hệ thi: có khoá đã xuất bản để tranh ở chỗ khác), hoặc bài nói theo tranh thiếu ảnh hay mô tả tranh. {@code INFO}: đề trả lời theo thông tin chưa có
     * thông tin thật. Bài nói tự do đòi đủ kể cả ngoài đề luyện: em không nói được khi thiếu. Mỗi mã nhiều nhất một lần.
     */
    static List<String> missing(String type, JsonNode content, boolean practiceLesson) {
        List<String> out = new ArrayList<>(3);
        boolean talk = "TALK".equals(type);
        String taskType = content.path("taskType").asText();
        boolean talkPicture = talk && Boolean.TRUE.equals(TalkTasks.picture(content.path("rubric").asText(), taskType));
        boolean needsInfo = talk && TalkTasks.TOEIC_RESPOND_WITH_INFO.equals(taskType);
        JsonNode body = content;
        if (content instanceof ObjectNode object) {
            ObjectNode copy = object.deepCopy();
            copy.remove("aiGuide");
            // Hai trường này có mã riêng, không tính là đề chưa soạn.
            if (talkPicture) {
                copy.remove("visualFacts");
            }
            if (needsInfo) {
                copy.remove("info");
            }
            body = copy;
        }
        if (unwritten(body)) {
            out.add(PROMPT);
        }
        JsonNode guide = content.path("aiGuide");
        boolean image;
        if (talkPicture) {
            String facts = content.path("visualFacts").asText("");
            image = !hasImage(content.path("prompt")) || facts.isBlank() || facts.contains(PracticeTemplates.PLACEHOLDER);
        } else {
            boolean needsImage = practiceLesson && "WRITING".equals(type) && Boolean.TRUE.equals(WritingGuide.picture(guide.path("rubric").asText(), guide.path("taskType").asText()))
                    && !hasImage(content.path("prompt"));
            image = needsImage || unwritten(guide);
        }
        if (image) {
            out.add(IMAGE);
        }
        if (needsInfo && (content.path("info").isEmpty() || unwritten(content.path("info")))) {
            out.add(INFO);
        }
        return out;
    }

    /** Còn chữ {@link PracticeTemplates#PLACEHOLDER} ở đâu đó trong nút này. */
    static boolean unwritten(JsonNode node) {
        if (node.isTextual()) {
            return node.asText().contains(PracticeTemplates.PLACEHOLDER);
        }
        for (JsonNode child : node) {
            if (unwritten(child)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasImage(JsonNode blocks) {
        for (JsonNode block : blocks) {
            if ("IMAGE".equals(block.path("type").asText())) {
                return true;
            }
        }
        return false;
    }
}
