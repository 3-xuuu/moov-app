package com.moovpark.moovapp.ai;

import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * API công khai của module {@code ai}: nhật ký dùng AI của một em (B18, bảng {@code ai_requests}), cho phụ huynh xem (V4-04). Có cả lượt bị chặn (credit 0).
 * Chỉ có tóm tắt "con hỏi gì" (tên bài, câu đọc): không có giọng nói, câu trả lời hay đáp án của em.
 */
public interface AiRequestLog {

    /**
     * @param feature HINT, PRONUNCIATION, CODE_DEBUG, BUDDY hoặc LOOKUP; @param status DONE, FAILED, PENDING hay BLOCKED
     * @param blockReason chỉ khi BLOCKED; @param credits credit đã trừ; @param refunded đã hoàn lại (AI lỗi)
     */
    record AiLogEntry(UUID id, String feature, String summary, String status, String blockReason, int credits, boolean refunded, Instant createdAt) {
    }

    /** Mới nhất trước. Hai câu SELECT cố định. */
    PageResponse<AiLogEntry> history(UUID studentId, UUID centerId, Paging paging);

    /** Số lượt gợi ý đã trả (DONE) theo từng bài tập trong {@code activityIds}, cho Parent Pulse AI. */
    Map<UUID, Integer> hintCounts(UUID studentId, UUID centerId, Collection<UUID> activityIds);

    /** Số câu em đã hỏi Buddy (DONE) trong (since, until], cho Parent Pulse AI. */
    int buddyCount(UUID studentId, UUID centerId, Instant since, Instant until);
}
