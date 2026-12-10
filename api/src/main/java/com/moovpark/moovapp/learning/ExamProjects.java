package com.moovpark.moovapp.learning;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.UUID;

/**
 * Dự án làm trong phòng thi chứng chỉ (Nhóm 11, K5c phần B), do module {@code workshop} cài đặt (nó giữ ba bảng dự án; {@code learning} không đọc bảng của nó). Chiều phụ thuộc đúng: {@code workshop}
 * đã phụ thuộc {@code learning}, còn {@code learning} chỉ biết giao diện này.
 */
public interface ExamProjects {

    /**
     * Câu trả lời TIN CẬY để chấm bài dự án: {@code {design, blocks}} cho Xưởng App, {@code facts} đã đọc lúc lưu file cho Sân khấu Khối và Sân khấu Bé. Rỗng nếu em chưa lưu dự án. Không bao giờ lấy từ
     * client: câu trả lời client gửi cho bài loại này bị bỏ khi chấm đề.
     *
     * @param type {@code APP_BUILDER}, {@code BLOCK_STAGE} hay {@code BLOCK_JR}
     */
    Optional<JsonNode> answer(UUID studentId, UUID centerId, UUID activityId, String type);

    /** Xoá dự án đã lưu của em cho bài này: mỗi lần thi mới bắt đầu từ dự án mẫu (phần B chỉ tính bản làm trong phòng thi). File cũ do trình dọn của workshop xoá. */
    void reset(UUID studentId, UUID centerId, UUID activityId, String type);
}
