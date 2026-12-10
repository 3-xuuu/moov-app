package com.moovpark.moovapp.workshop;

import java.util.Optional;
import java.util.UUID;

/**
 * Link chạy thử dự án cho phụ huynh (Nhóm 11, K7b, V105), do hệ thống tạo (Parent Pulse đặt vào email). Link CHỈ CHƠI, mở không cần đăng nhập ở host của trung tâm, hết hạn sau
 * {@code workshop.share_days} ngày.
 */
public interface ProjectShares {

    /**
     * @param token chỉ có LÚC TẠO (DB chỉ giữ băm): người gọi đặt nó vào link rồi bỏ đi, không lưu và không ghi log
     * @param kind  {@code APP}, {@code STAGE} hay {@code JR}
     */
    record Share(String token, String kind, String title) {
    }

    /**
     * Tạo link cho dự án ĐÃ LƯU của em ở một bài. Rỗng (không tạo gì) nếu bài không phải dự án (Xưởng App, Sân khấu Khối, Sân khấu Bé), bài ở đề thi, em chưa lưu dự án, hay chữ trong dự án Xưởng App
     * mang liên hệ (số điện thoại, email, đường dẫn: dự án sẽ ra ngoài app).
     */
    Optional<Share> create(UUID studentId, UUID centerId, UUID courseId, UUID activityId);

    /** Thu hồi mọi link còn sống của em ở trung tâm này (phụ huynh rút đồng ý nhận báo cáo). Gọi lặp không sao. */
    void revokeAll(UUID studentId, UUID centerId);
}
