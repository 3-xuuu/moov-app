package com.moovpark.moovapp.learning;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sự kiện thi của một em cho Parent Pulse (Nhóm 11, K7a, module {@code family}). Chỉ ĐỌC lần nộp đã chấm; vai trò của đề lấy từ bản xuất bản mới nhất của khoá.
 */
public interface ParentPulseSource {

    /**
     * @param role     {@code CHECKPOINT} (thử thách chặng), {@code MOCK} (thi thử) hay {@code CERT} (thi chứng chỉ); đề không có vai trò thì không có trong kết quả
     * @param percent  điểm phần trăm của lần nộp (bài chấm tự động); null nếu đề không có điểm tối đa
     * @param sections điểm theo phần ({@code [{name, pointsEarned, pointsPossible}]}) hoặc null nếu không có/đề có thang quy đổi
     */
    record ExamResult(UUID courseId, UUID lessonId, String role, String title, Double percent, Instant submittedAt, JsonNode sections) {
        public ExamResult(UUID courseId, UUID lessonId, String role, String title, Double percent, Instant submittedAt) {
            this(courseId, lessonId, role, title, percent, submittedAt, null);
        }
    }

    /** Các lần nộp đề có vai trò trong ({@code since}, {@code until}], cũ nhất trước. */
    List<ExamResult> examResults(UUID studentId, UUID centerId, Instant since, Instant until);
}
