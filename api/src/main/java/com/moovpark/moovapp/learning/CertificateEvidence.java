package com.moovpark.moovapp.learning;

import java.util.Map;
import java.util.List;
import java.util.Collection;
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
    record CertResult(UUID examLessonId, int passScore, Double bestPercent, int attempts, Boolean passedByRule) {

        public CertResult(UUID examLessonId, int passScore, Double bestPercent, int attempts) {
            this(examLessonId, passScore, bestPercent, attempts, null);
        }

        /**
         * {@code passedByRule} (Nhóm 12): đề đạt theo SỐ CÂU ĐÚNG hay tính lần cuối thì luật của đề quyết định (một chỗ: {@code ExamPass}); null là luật cũ (điểm cao nhất so điểm đạt).
         */
        public boolean passed() {
            return passedByRule != null ? passedByRule : bestPercent != null && bestPercent >= passScore;
        }
    }

    /** Số bài thường (không tính đề thi và bài dự án) em đã xong trên tổng số: người duyệt cấp chứng chỉ xem. */
    record LessonCount(int done, int total) {
    }

    /** Mỗi em một mục; số câu SELECT không tăng theo số em. */
    Map<UUID, LessonCount> lessons(Collection<UUID> studentIds, UUID centerId, UUID courseId);

    /** Kết quả đề chứng chỉ của nhiều em, mỗi em một mục; map rỗng nếu khoá chưa xuất bản hay không có đề. Số câu SELECT không tăng theo số em. */
    Map<UUID, CertResult> certExams(Collection<UUID> studentIds, UUID centerId, UUID courseId);

    /** Rỗng nếu khoá chưa xuất bản hay không có đề chứng chỉ. */
    default Optional<CertResult> certExam(UUID studentId, UUID centerId, UUID courseId) {
        return Optional.ofNullable(certExams(List.of(studentId), centerId, courseId).get(studentId));
    }
}
