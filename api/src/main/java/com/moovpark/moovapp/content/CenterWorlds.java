package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.UUID;

/**
 * Thế giới riêng của trung tâm (Nhóm 9, W1), API công khai của `content` cho module phục vụ học sinh. Chỉ đọc BẢN XUẤT BẢN: nháp không bao giờ ra khỏi `content`. Thế giới đã lưu trữ hay
 * chưa xuất bản coi như không có (học sinh rơi về cảnh mẫu của thế giới gốc). Mọi hàm đều lọc theo trung tâm: thế giới của trung tâm khác là {@link Optional#empty()}.
 */
public interface CenterWorlds {

    /** Tóm tắt cho trạng thái khoá ({@code CourseState.customWorld}): app so {@code version} để biết khi nào phải tải lại cảnh. */
    record Summary(UUID id, int version, String name, String baseWorld) {
    }

    /** Cảnh đầy đủ cho bản đồ phòng: {@code scene} đã đổi ảnh ra đường dẫn, cùng hình với {@code RoomSpec} của web. */
    record View(UUID id, int version, String name, String baseWorld, JsonNode scene) {
    }

    /** MỘT câu SELECT. */
    Optional<Summary> published(UUID centerId, UUID worldId);

    Optional<View> view(UUID centerId, UUID worldId);
}
