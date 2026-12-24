package com.moovpark.moovapp.ai.internal;

import java.util.List;
import java.util.Set;

/**
 * Vì sao AI không soạn được một bài và làm gì tiếp (ai-service 23/12, thêm vào thân lỗi 422 của {@code activities/generate}). Lỗi khác, hay ai-service bản cũ, là {@link #NONE}.
 *
 * @param reason          mã lý do ({@link #TYPE_FAILED}, {@link #TOPIC_NOT_IN_SOURCE}...); null khi ai-service không nói
 * @param suggestedTypes  dạng bài nên đổi sang, CHƯA lọc theo khoá
 * @param suggestedTopics chủ đề tài liệu có dạy: chữ rút từ tài liệu của trung tâm, xoá cùng hạn với chữ nguồn ({@code AiMaintenance})
 */
record FailureHelp(String reason, List<String> suggestedTypes, List<String> suggestedTopics) {

    /** Dạng này AI soạn mãi không qua kiểm tra: gọi lại y nguyên gần như chắc chắn hỏng nữa. */
    static final String TYPE_FAILED = "TYPE_FAILED";
    /** Tài liệu của bài không nói về chủ đề: chỉ đổi chủ đề hay bỏ tài liệu mới ra bài. */
    static final String TOPIC_NOT_IN_SOURCE = "TOPIC_NOT_IN_SOURCE";
    /** Phải sửa tài liệu hay chủ đề rồi tạo lại: không có nút soạn lại nào giúp được. */
    static final Set<String> HOPELESS = Set.of("SOURCE_EMPTY", "TOPIC_UNCLEAR", "UNSUITABLE");

    static final FailureHelp NONE = new FailureHelp(null, List.of(), List.of());
}
