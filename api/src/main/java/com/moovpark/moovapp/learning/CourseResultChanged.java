package com.moovpark.moovapp.learning;

import java.util.UUID;

/** Em vừa có kết quả có thể làm mình đủ điều kiện nhận chứng chỉ (nộp bài thi, dự án tốt nghiệp được duyệt). Module {@code certificate} nghe sau khi giao dịch commit. */
public record CourseResultChanged(UUID studentId, UUID centerId, UUID courseId) {
}
