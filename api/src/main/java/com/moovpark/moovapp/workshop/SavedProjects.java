package com.moovpark.moovapp.workshop;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.UUID;

/**
 * Dự án ĐÃ LƯU của em ở một bài dự án, dạng "câu trả lời" mà server chấm được (Nhóm 11, K12: "Hỏi Buddy" đọc cấu trúc khối của bản đã lưu). Không có file, tên nhân vật hay chữ em gõ ra ngoài
 * những gì người gọi tự rút ra; người gọi (module {@code ai}) chỉ đưa nó vào {@code PublishedCourses.projectHintSummary}, nơi chỉ giữ số đếm và id cố định.
 */
public interface SavedProjects {

    /**
     * @param type {@code BLOCK_STAGE}, {@code BLOCK_JR} (facts đọc từ file lúc lưu) hay {@code APP_BUILDER} ({@code {design, blocks}})
     * @return rỗng nếu em chưa lưu dự án ở bài này (dòng của trung tâm khác hay của em khác cũng không bao giờ trả)
     */
    Optional<JsonNode> answer(UUID studentId, UUID centerId, UUID activityId, String type);
}
