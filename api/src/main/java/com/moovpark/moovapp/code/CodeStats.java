package com.moovpark.moovapp.code;

/**
 * API công khai của module {@code code} cho tổng quan Moov admin (B10): đếm lô mã và mã, không lộ mã hay trung tâm.
 */
public interface CodeStats {

    /**
     * @param codeBatches số lô đã tạo
     * @param codesCreated tổng số mã đã tạo
     * @param codesActivated số mã đang ở trạng thái ACTIVATED
     */
    record Stats(long codeBatches, long codesCreated, long codesActivated) {
    }

    Stats stats();
}
