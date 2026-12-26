package com.moovpark.moovapp.learning;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * API công khai của module {@code learning}: điểm luyện nói (B18). Module {@code ai} chấm phát âm rồi ghi điểm ở đây; nộp bài luyện nói và nộp đề
 * thi ĐỌC điểm đã lưu (không tin client, không gọi mạng lúc chấm đề).
 *
 * <p>{@code context}: {@link #PRACTICE} cho bài học thường, hoặc id lần thi cho bài Nói trong đề thi (chấm từng câu ngay lúc thi).</p>
 */
public interface SpeakingScores {

    /** Ngữ cảnh của bài học thường (UUID toàn số không). */
    UUID PRACTICE = new UUID(0L, 0L);

    /**
     * @param context nơi ghi điểm; @param sentence câu em phải đọc (công khai với em, không phải đáp án); @param activityTitle tên bài tập, làm tóm tắt cho phụ huynh
     */
    record Target(UUID context, String sentence, String activityTitle) {
    }

    /** @param score điểm lượt này; @param best điểm tốt nhất của câu (trong ngữ cảnh); @param attempts số lần đã chấm */
    record Saved(int score, int best, int attempts) {
    }

    /**
     * Kiểm tra em chấm được câu này không, và cho biết câu cần đọc. Bài học thường: em còn quyền học khoá và bài không thuộc đề thi. Đề thi
     * ({@code examAttemptId} khác null): lần thi là của em, còn mở (chưa nộp, chưa quá giờ) và bài nằm đúng trong đề của lần thi đó.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code ACTIVITY_NOT_FOUND},
     *         409 {@code EXAM_ONLY}, 404 {@code EXAM_NOT_FOUND}, 409 {@code EXAM_SUBMITTED}, 409 {@code EXAM_TIME_UP}
     */
    Target resolve(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String itemId, UUID examAttemptId);

    /**
     * Các câu của bài đã có điểm trong ngữ cảnh đó (bài học thường, hay lần thi {@code examAttemptId}), theo thứ tự của bài.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException như {@link #resolve}
     */
    List<String> reads(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID examAttemptId);

    /** Id các câu đã có điểm lưu trong {@code context}. KHÔNG kiểm quyền: chỉ dùng sau {@link #resolve}. */
    Set<String> scoredItems(UUID studentId, UUID centerId, UUID activityId, UUID context);

    /**
     * Ghi điểm của một lượt chấm: giữ điểm TỐT NHẤT, đếm số lần. Bài học thường thì tính vào nhiệm vụ "luyện nói" (mỗi câu một lần mỗi ngày, từ ngưỡng của
     * nhiệm vụ). Chạy trong transaction của người gọi (bắt buộc có): cùng transaction với việc ghi nhật ký lượt AI.
     */
    Saved record(UUID studentId, UUID centerId, UUID activityId, String itemId, UUID context, int score);
}
