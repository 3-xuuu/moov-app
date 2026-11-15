package com.moovpark.moovapp.code;

import java.time.Instant;

/**
 * API công khai của module {@code code} cho tổng quan Moov admin (B10, A5): đếm lô mã, mã và học sinh đang học, không lộ
 * mã hay trung tâm.
 */
public interface CodeStats {

    /**
     * @param codeBatches       số lô đã tạo
     * @param codesCreated      tổng số mã đã tạo
     * @param codesCreatedSince số mã của các lô tạo từ mốc {@code since} (tổng {@code quantity} của lô)
     * @param codesActivated    số mã đang ở trạng thái ACTIVATED
     * @param learningStudents  số học sinh còn ít nhất một khoá trong hạn (mọi trung tâm, mỗi em tính một lần)
     */
    record Stats(long codeBatches, long codesCreated, long codesCreatedSince, long codesActivated, long learningStudents) {
    }

    Stats stats(Instant since);
}
