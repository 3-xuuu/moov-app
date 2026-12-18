package com.moovpark.moovapp.learning;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của module {@code learning}: lần nộp gần nhất của một học sinh cho một bài tập (B18). Module {@code ai} đọc để biết em vừa làm sai
 * hay chưa (chỉ khi đó mới cho gợi ý) và em đã chọn gì (gửi cho AI dạng chữ). Chỉ đọc; ghi lần nộp là việc của {@code learning}.
 */
public interface StudentAttempts {

    /** @param fraction tỉ lệ đúng 0 đến 1 (1 là đúng hết); @param answer câu trả lời em đã gửi, đúng như đã lưu */
    record LastAttempt(double fraction, JsonNode answer) {
    }

    Optional<LastAttempt> last(UUID studentId, UUID centerId, UUID activityId);

    /** @param fraction tỉ lệ cao nhất em đạt từ mốc {@code since}; @param at lúc lần nộp ĐẦU TIÊN đạt tỉ lệ đó */
    record BestSince(double fraction, java.time.Instant at) {
    }

    /** Lần nộp tốt nhất của em cho bài tập này từ {@code since} trở đi (đấu thực hành so các em bằng cái này); rỗng nếu em chưa nộp lần nào từ mốc đó. */
    Optional<BestSince> bestSince(UUID studentId, UUID centerId, UUID activityId, java.time.Instant since);
}
