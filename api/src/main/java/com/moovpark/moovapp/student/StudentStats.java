package com.moovpark.moovapp.student;

/** API công khai của module {@code student} cho tổng quan Moov admin (B10). */
public interface StudentStats {

    /** Tổng số tài khoản học sinh, kể cả tài khoản đã bị khoá và học sinh chưa kích hoạt mã nào. */
    long countStudents();
}
