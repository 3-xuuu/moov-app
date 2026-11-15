package com.moovpark.moovapp.student;

import java.time.Instant;

/** API công khai của module {@code student} cho tổng quan Moov admin (B10, A5). */
public interface StudentStats {

    /**
     * @param total tổng số tài khoản học sinh, kể cả tài khoản đã bị khoá và học sinh chưa kích hoạt mã nào
     * @param since số tài khoản tạo từ mốc được hỏi
     */
    record Counts(long total, long since) {
    }

    Counts countStudents(Instant since);
}
