package com.moovpark.moovapp.learning;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * API công khai của module {@code learning}: thẻ tên của học sinh ở một trung tâm, cho các màn có bạn chơi cùng (Đấu trường). Chỉ lộ những gì bạn chơi được thấy:
 * biệt danh và cấp. Không bao giờ có tên thật, SĐT hay email.
 */
public interface StudentCards {

    /** @param nickname null nếu em chưa đặt biệt danh (chưa chơi được các màn có bạn); @param hidden em ẩn khỏi các bảng xếp hạng ({@link LeaderboardPrivacy}) */
    record Card(String nickname, int level, boolean hidden) {
    }

    /** Thẻ của các em có dòng thống kê ở trung tâm này, một câu SELECT cho cả danh sách. Em chưa có dòng thì không có trong kết quả. */
    Map<UUID, Card> cards(UUID centerId, Collection<UUID> studentIds);
}
