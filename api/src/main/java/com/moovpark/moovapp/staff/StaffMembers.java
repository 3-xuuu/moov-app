package com.moovpark.moovapp.staff;

import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của module {@code staff}: ai thuộc trung tâm nào, với vai trò gì. Bảng {@code center_members} thuộc
 * module này; module {@code center} gọi qua đây để phân quyền và quản lý giáo viên.
 *
 * <p>Mọi method nhận {@code centerId} từ phía gọi (suy ra từ host của request), không bao giờ từ body hay query.</p>
 */
public interface StaffMembers {

    /**
     * @param fullName trong danh sách: null khi người này chưa từng nhận lời mời, vì tên thật của một tài khoản có sẵn
     *                 không lộ cho người mời. Kết quả của {@link #invite} trả lại đúng tên người mời đã gõ.
     * @param status   INVITED (chưa nhận lời mời) | ACTIVE | DISABLED (đã bị gỡ)
     * @param inviteExpiresAt hạn của link mời còn dùng được (chỉ trong danh sách, khi INVITED); null nếu không có link nào còn
     *                 hiệu lực (đã hết hạn thì lấy từ lần mời cuối, để màn hình nói "hết hạn ngày...")
     */
    record Member(UUID staffUserId, String email, String fullName, CenterRole role, String status, Instant invitedAt, Instant joinedAt,
                  Instant inviteExpiresAt) {
    }

    /** @param locale ngôn ngữ email mời, và ngôn ngữ của tài khoản nếu đây là tài khoản mới */
    record Invitation(String email, String fullName, String locale) {
    }

    /** Một trung tâm người này đang hoạt động trong đó. */
    record Membership(UUID centerId, CenterRole role) {
    }

    /** Liên hệ của chủ trung tâm để gửi email vận hành (job mức nạp tối thiểu). Không trả tên hay số điện thoại. */
    record OwnerContact(String email, String locale) {
    }

    /**
     * Chủ trung tâm đang ACTIVE của từng trung tâm trong danh sách, một câu SELECT. Trung tâm không có chủ
     * (dữ liệu bất thường) hoặc chủ đã bị khoá thì vắng trong kết quả.
     */
    Map<UUID, OwnerContact> ownerContacts(Collection<UUID> centerIds);

    /** Người chấm bài của trung tâm (chủ và giáo viên đang ACTIVE, chưa bị khoá), để gửi thư việc đang chờ. */
    record ReviewerContact(String email, String locale, CenterRole role) {
    }

    Map<UUID, java.util.List<ReviewerContact>> reviewerContacts(Collection<UUID> centerIds);

    /** Vai trò của người này ở trung tâm, rỗng nếu chưa nhận lời mời, đã bị gỡ hoặc không thuộc trung tâm. */
    Optional<CenterRole> activeRole(UUID centerId, UUID staffUserId);

    /**
     * Các trung tâm người này đang ACTIVE (không gồm lời mời chưa nhận, tư cách đã bị gỡ). Tối đa
     * {@link #MAX_MEMBERSHIPS}: một người thật chỉ thuộc vài trung tâm, trần này chỉ để danh sách luôn có giới hạn.
     */
    List<Membership> activeMemberships(UUID staffUserId);

    int MAX_MEMBERSHIPS = 100;

    /**
     * Tên của nhân sự từng nhận lời làm việc ở trung tâm này (kể cả người đã bị gỡ), một câu SELECT, cho cột "người thao
     * tác" (sổ credit). Người chưa nhận lời mời hoặc không thuộc trung tâm thì vắng: không lộ tên người ngoài trung tâm.
     */
    Map<UUID, String> names(UUID centerId, Collection<UUID> staffUserIds);

    /**
     * Tên của nhân sự bất kỳ (cả nhân sự Moov), một câu SELECT. CHỈ cho khu Moov admin (cột người thao tác ở sổ credit của
     * một trung tâm); màn của trung tâm dùng {@link #names}, không bao giờ lộ tên nhân sự Moov.
     */
    Map<UUID, String> namesForMoovAdmin(Collection<UUID> staffUserIds);

    /** Chủ trung tâm đứng đầu, rồi theo thứ tự được mời. Có cả người đã bị gỡ (để mời lại). */
    PageResponse<Member> list(UUID centerId, Paging paging);

    /**
     * Mời một giáo viên: tạo tài khoản nếu email chưa có, đặt tư cách INVITED, gửi email mời (link 7 ngày). Mời lại người
     * đang INVITED hoặc đã bị gỡ thì gửi link mới và link cũ hết hiệu lực. Kết quả giống nhau dù email đã có tài khoản
     * hay chưa, để chủ trung tâm không dò được email nào đã đăng ký ở Moov.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code ALREADY_MEMBER} nếu người này đã là thành viên
     *                                                         (kể cả chủ trung tâm)
     */
    Member invite(UUID centerId, String centerSlug, String centerName, UUID inviterId, Invitation invitation);

    /**
     * Gỡ giáo viên (kể cả lời mời chưa nhận). Có hiệu lực ngay ở trung tâm này vì quyền đọc từ DB mỗi request; các
     * trung tâm khác của người đó không đổi. Gỡ người đã bị gỡ thì không làm gì.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 404 {@code MEMBER_NOT_FOUND}, 409 {@code CANNOT_REMOVE_OWNER}
     */
    void remove(UUID centerId, UUID staffUserId, UUID actorId);
}
