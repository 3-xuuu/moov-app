package com.moovpark.moovapp.code;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * API công khai của module {@code code} cho cột "Chi tiết" của sổ credit (màn Ví, plan mục 4.10): nhãn lô và số thứ tự
 * mã, không bao giờ trả chính mã (mã là bí mật, dù đã huỷ).
 */
public interface CodeLedgerRefs {

    /** @param label nhãn lô do trung tâm đặt, có thể null */
    record BatchRef(UUID batchId, String label, String courseTitle, int quantity) {
    }

    /** @param seq số thứ tự của mã trong lô (1..quantity), như trong file Excel và thẻ in */
    record CodeRef(UUID codeId, UUID batchId, String batchLabel, String courseTitle, int seq) {
    }

    record Refs(Map<UUID, BatchRef> batches, Map<UUID, CodeRef> codes) {
    }

    /**
     * Ba câu SELECT dù danh sách dài bao nhiêu. Chỉ lô và mã của {@code centerId}: id của trung tâm khác thì vắng trong
     * kết quả.
     */
    Refs refs(UUID centerId, Collection<UUID> batchIds, Collection<UUID> codeIds);
}
