package com.moovpark.moovapp.learning;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.UUID;

/** API công khai của module {@code learning}: bài viết đã nộp trong đề thi, cho module {@code ai} chấm nháp. */
public interface ExamWritings {

    /** @param studentId chỉ để xét cài đặt phụ huynh, KHÔNG gửi ra ngoài; @param prompt đề bài đã bỏ đáp án (null nếu không đọc được đề); @param text bài em viết */
    record Writing(UUID studentId, JsonNode prompt, String text) {
    }

    /** Rỗng nếu lần thi của trung tâm khác, chưa nộp, hay bài không phải bài viết đã trả lời. */
    Optional<Writing> find(UUID centerId, UUID attemptId, UUID activityId);
}
