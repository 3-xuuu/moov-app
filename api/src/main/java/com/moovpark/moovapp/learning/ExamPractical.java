package com.moovpark.moovapp.learning;

import java.util.UUID;

/**
 * Cửa sổ làm phần thực hành của đề chứng chỉ (Nhóm 11, K5c phần B). Module {@code workshop} hỏi trước khi cho em mở hay lưu một dự án nằm trong đề thi: chỉ trong lúc em có một lần thi ĐANG MỞ
 * (chưa nộp, chưa quá hạn) có bài đó và phần chứa nó đang mở. Hết giờ hay nộp rồi là đóng: dự án làm trong phòng thi không sửa thêm được sau đó.
 */
public interface ExamPractical {

    boolean open(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID activityId);
}
