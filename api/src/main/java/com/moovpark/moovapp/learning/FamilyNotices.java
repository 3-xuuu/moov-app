package com.moovpark.moovapp.learning;

import com.moovpark.moovapp.notification.InAppNotifications;

import java.util.UUID;

/**
 * Báo cho em và phụ huynh về dự án tốt nghiệp và chứng chỉ: chuông trong app (kèm thông báo đẩy), và thư cho phụ huynh khi {@code mail}. Gọi trong giao dịch của việc sinh ra thông báo; cùng
 * {@code dedupeKey} thì không báo lại (kể cả thư).
 */
public interface FamilyNotices {

    /**
     * @param courseTitle tên GỐC của khoá lúc báo. Chuông đổi sang tiếng của em, thư sang tiếng của người nhận thư; riêng chuông và thư về CHỨNG CHỈ ({@code CERTIFICATE_*}) giữ tên gốc này
     *                    (chủ dự án chốt: chứng chỉ giữ tên bản gốc)
     */
    void tell(UUID studentId, UUID centerId, UUID courseId, String courseTitle, InAppNotifications.Kind kind, String dedupeKey, boolean mail);
}
