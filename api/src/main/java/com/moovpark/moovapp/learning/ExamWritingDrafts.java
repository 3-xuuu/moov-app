package com.moovpark.moovapp.learning;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Bài viết nào đã có bản AI chấm nháp, cho danh sách chờ chấm. Bảng nháp thuộc module {@code ai} (đã phụ thuộc {@code learning}), nên {@code learning} chỉ khai cổng này và {@code ai} cài.
 */
public interface ExamWritingDrafts {

    record DraftedWriting(UUID attemptId, UUID activityId) {
    }

    /** Các bài viết đã có bản nháp trong những lần thi này của trung tâm, một câu SELECT cho cả danh sách. */
    Set<DraftedWriting> drafted(UUID centerId, Collection<UUID> attemptIds);
}
