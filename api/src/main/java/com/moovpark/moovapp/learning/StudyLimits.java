package com.moovpark.moovapp.learning;

import java.util.UUID;

/**
 * API công khai của module {@code learning}: cổng giới hạn học của phụ huynh (giờ ngừng học, số phút mỗi ngày) cho các màn học ngoài bài học (Đấu trường).
 * Cùng luật và cùng lỗi với việc mở bài học.
 */
public interface StudyLimits {

    /**
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code STUDY_CURFEW} đang trong giờ ngừng học, 409 {@code STUDY_LIMIT_REACHED} đã đủ phút hôm nay
     */
    void require(UUID studentId, UUID centerId);
}
