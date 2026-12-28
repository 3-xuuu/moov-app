package com.moovpark.moovapp.staff;

import com.moovpark.moovapp.notification.StaffInbox;

import java.util.Map;
import java.util.UUID;

/**
 * Ghi thông báo cho nhân sự (plan Nhóm 17 lát N1): tìm người nhận rồi ghi vào {@link StaffInbox}. Chỉ người ACTIVE ở trung tâm và tài
 * khoản chưa bị khoá; không có ai thì thôi.
 *
 * <p>Mọi method phải được gọi TRONG transaction của việc chính (thông báo mất cùng khi rollback), và nên gọi sau khi việc chính đã lấy
 * xong các khoá dòng. Ghi thông báo KHÔNG bao giờ làm hỏng việc chính: lỗi (kể cả lỗi SQL) được lùi về savepoint rồi chỉ ghi log. Người
 * gọi vẫn phải tự dựng {@code params} không có giá trị null khi dùng {@code Map.of}.</p>
 *
 * <p>{@code params} chỉ có id, số lượng, số tiền, tên khoá hay sản phẩm; không tên, email, số điện thoại của ai.</p>
 */
public interface StaffNotices {

    /** Một sự kiện cho chủ trung tâm. Dòng {@code owner_only}: người bị hạ vai trò không đọc lại được. */
    void toOwner(UUID centerId, StaffInbox.Kind kind, Map<String, Object> params, String dedupeKey);

    /** Cộng {@code add} vào dòng gộp của loại này ở hộp thư chủ trung tâm; {@code add} 0 thì không làm gì. */
    void toOwnerGrouped(UUID centerId, StaffInbox.Kind kind, int add);

    /** Như {@link #toOwnerGrouped} cho cả đội (chủ và giáo viên): không kèm params nào, nên không bao giờ lộ số tiền cho giáo viên. */
    void toTeamGrouped(UUID centerId, StaffInbox.Kind kind, int add);

    /** Một sự kiện cho một người của trung tâm (người bấm chạy job AI). Người đã bị gỡ thì không nhận. */
    void toPerson(UUID centerId, UUID staffId, StaffInbox.Kind kind, Map<String, Object> params, String dedupeKey);

    /**
     * Chạy cả phần chuẩn bị (đọc ngưỡng ở setting, dựng {@code params}) lẫn phần ghi trong MỘT savepoint: phần nào lỗi cũng chỉ ghi log.
     * Dùng khi trước lúc ghi còn phải đọc gì đó, để một setting hỏng không chặn tiền về hay trừ credit.
     */
    void quietly(Runnable work);

    /** Một sự kiện cho mọi Moov admin (khu Moov admin, không gắn trung tâm). */
    void toMoovAdmins(StaffInbox.Kind kind, Map<String, Object> params, String dedupeKey);
}
