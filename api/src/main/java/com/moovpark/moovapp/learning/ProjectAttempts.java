package com.moovpark.moovapp.learning;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * API công khai của module {@code learning}: nộp bài dự án (Sân khấu Khối S1, loại {@code BLOCK_STAGE}; Sân khấu Bé J1, loại {@code BLOCK_JR}). Module {@code workshop} giữ file của em và đọc
 * {@code facts} ({@code content.Sb3Inspector.Facts} hay {@code content.JrInspector.Facts}, dạng JSON) từ chính file đó; nó gọi đây để chấm, ghi lần nộp, XP và tiến độ như mọi bài khác.
 *
 * <p>Đây là đường DUY NHẤT chấm {@code BLOCK_STAGE} và {@code BLOCK_JR}: đường nộp chung {@code /attempts} từ chối hai loại này vì {@code facts} là thứ client không được tự khai. Người gọi chịu trách nhiệm
 * rằng {@code facts} do server đọc từ file đã lưu.</p>
 */
public interface ProjectAttempts {

    /** @param fraction tỉ lệ điều kiện rubric đạt 0 đến 1; @param feedback từng điều kiện đạt hay chưa (rubric công khai với em), số khối, lời giải thích */
    record Outcome(double fraction, boolean correct, int pointsPossible, int pointsEarned, boolean counted, JsonNode feedback, int xpGained) {
    }

    /**
     * @throws com.moovpark.moovapp.shared.error.ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code ACTIVITY_NOT_FOUND},
     *                                                         400 {@code ANSWER_INVALID} (bài không phải loại {@code activityType}), 429 {@code RATE_LIMITED}
     */
    Outcome submit(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String activityType, JsonNode facts, String language);
}
