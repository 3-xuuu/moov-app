package com.moovpark.moovapp.staff;

import com.moovpark.moovapp.notification.StaffInbox;

import java.util.Collection;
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

    /** Người cuối cùng của một mẻ: con trỏ của mẻ sau (thứ tự theo (trung tâm, người)). */
    record Member(UUID centerId, UUID staffId) {
    }

    /** @param inserted số dòng hộp thư mới; {@code last} null khi mẻ rỗng; {@code done}: không còn ai sau mẻ này */
    record Batch(int inserted, Member last, boolean done) {
    }

    /** @param people số dòng hộp thư sẽ tạo (một người ở hai trung tâm tính hai); {@code centers} số trung tâm có người nhận */
    record Audience(long people, long centers) {
    }

    /** Ai sẽ nhận một thông báo gửi tới các trung tâm này (cùng điều kiện với {@link #announce}). */
    Audience announcementAudience(Collection<UUID> centerIds, boolean ownersOnly);

    /**
     * Một mẻ thông báo tự soạn của Moov ({@link StaffInbox.Kind#ANNOUNCEMENT}). KHÁC các method trên: KHÔNG nuốt lỗi, vì mẻ lỗi mà con trỏ
     * vẫn đi tiếp là mất người nhận; người gọi rollback và thử lại.
     *
     * @param after con trỏ: người cuối của mẻ trước, null là mẻ đầu
     */
    Batch announce(Collection<UUID> centerIds, boolean ownersOnly, Member after, int limit, Map<String, Object> params, String dedupeKey);

    /** Một sự kiện cho mọi Moov admin (khu Moov admin, không gắn trung tâm). */
    void toMoovAdmins(StaffInbox.Kind kind, Map<String, Object> params, String dedupeKey);
}
