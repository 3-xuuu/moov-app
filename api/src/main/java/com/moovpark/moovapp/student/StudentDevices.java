package com.moovpark.moovapp.student;

import jakarta.servlet.http.HttpServletRequest;

import java.util.UUID;

/**
 * Cổng thiết bị cho mọi API học bài (plan mục 4.6): chỉ một máy học tại một thời điểm.
 */
public interface StudentDevices {

    /**
     * Gọi ở đầu mọi endpoint học bài. Máy của request (cookie {@code device_uid}) phải đã đăng ký cho học sinh này.
     * Chưa có máy nào đang học thì máy này thành máy đang học; máy khác đang học thì từ chối. Lần đầu máy gọi tới đây
     * cũng là lúc nó được tính là "đã học" (xoá máy này sau đó tốn lượt tự xoá).
     *
     * @return id học sinh
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code DEVICE_NOT_REGISTERED} (máy chưa đăng ký hoặc đã bị
     *                                                        xoá), 409 {@code OTHER_DEVICE_ACTIVE} (máy khác đang học: app
     *                                                        hỏi "Học trên máy này?" rồi gọi
     *                                                        {@code POST /api/student/devices/current/claim})
     */
    UUID requireActive(HttpServletRequest request);
}
