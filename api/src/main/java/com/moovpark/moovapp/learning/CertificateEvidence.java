package com.moovpark.moovapp.learning;

import java.util.Optional;
import java.util.UUID;

/**
 * Bằng chứng thi chứng chỉ của một em ở một khoá (Nhóm 11, K6): module {@code certificate} hỏi để biết em đã đạt chưa. Chỉ ĐỌC kết quả đã có; luật thi (điểm đạt, số lần) nằm ở đề.
 */
public interface CertificateEvidence {

    /**
     * @param examLessonId đề chứng chỉ (bài học có vai trò {@code CERT}) của khoá
     * @param passScore    điểm đạt (phần trăm) theo luật của đề; 70 nếu đề chưa đặt luật
     * @param bestPercent  điểm phần trăm CAO NHẤT trong các lần đã nộp; null nếu chưa nộp lần nào hay đề không có điểm tối đa
     * @param attempts     số lần đã nộp
     */
    record CertResult(UUID examLessonId, int passScore, Double bestPercent, int attempts) {

        public boolean passed() {
            return bestPercent != null && bestPercent >= passScore;
        }
    }

    /** Rỗng nếu khoá chưa xuất bản hay không có đề chứng chỉ. */
    Optional<CertResult> certExam(UUID studentId, UUID centerId, UUID courseId);
}
