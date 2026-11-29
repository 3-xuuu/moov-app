package com.moovpark.moovapp.learning;

import java.util.UUID;

/**
 * API công khai của module {@code learning}: trao huy hiệu từ nguồn ngoài module (U14: Chiến Thần Đấu Trường). Ghi vào {@code student_badges}, nên huy hiệu hiện ở hồ sơ
 * và mở vật phẩm cửa hàng như các huy hiệu khác.
 */
public interface BadgeGrants {

    /** Tên trùng {@code Gamification.Badge} và {@code ck_student_badges_badge}. */
    enum Badge {
        ARENA_CHAMPION
    }

    /**
     * Trao một huy hiệu cho em. Trao lặp (cùng huy hiệu và {@code scope}) thì không làm gì. Chạy trong transaction của người gọi (bắt buộc), để huy hiệu và việc đã sinh ra
     * nó cùng thành công hay cùng rollback.
     *
     * @param scope phạm vi để một huy hiệu trao được nhiều lần (ví dụ id mùa); chuỗi rỗng nếu chỉ trao một lần
     * @return true nếu vừa trao lần đầu
     */
    boolean award(UUID studentId, UUID centerId, Badge badge, String scope);
}
