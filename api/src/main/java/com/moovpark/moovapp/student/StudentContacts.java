package com.moovpark.moovapp.student;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Cách nhận diện học sinh cho giáo viên (báo cáo): SĐT hoặc email DẠNG CHE ({@code +84•••••678}, {@code a•••@gmail.com}), không bao
 * giờ bản rõ (AGENTS.md, quy tắc 7). Học sinh không có tên thật trong hệ thống; giáo viên đối chiếu bằng đuôi số, biệt danh và nhãn lớp
 * của lô mã.
 */
public interface StudentContacts {

    /** Dạng che của từng học sinh, một câu SELECT cho cả danh sách. Id không có thì vắng trong kết quả. */
    Map<UUID, String> masked(Collection<UUID> studentIds);

    /** Chỉ EMAIL dạng che ({@code a•••@gmail.com}): tài khoản cũ chỉ có SĐT vắng trong kết quả. Cho chỗ nói "thư sẽ gửi tới đâu" (báo cáo tuần). */
    Map<UUID, String> maskedEmails(Collection<UUID> studentIds);
}
