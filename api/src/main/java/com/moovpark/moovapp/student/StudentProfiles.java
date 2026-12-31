package com.moovpark.moovapp.student;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Hồ sơ của học sinh ở từng trung tâm: việc đồng ý Điều khoản và Chính sách bảo mật (Câu 24–26). */
public interface StudentProfiles {

    /** Phiên bản Điều khoản hiện hành. Học sinh phải đồng ý lại khi phiên bản đổi. */
    String currentTermsVersion();

    /** Học sinh đã đồng ý đúng phiên bản hiện hành ở trung tâm này chưa. */
    boolean hasAcceptedCurrentTerms(UUID studentId, UUID centerId);

    /**
     * Ghi việc đồng ý phiên bản hiện hành. Chạy trong transaction của người gọi (kích hoạt mã): mã không kích hoạt được
     * thì việc đồng ý cũng không được ghi.
     */
    void recordConsent(UUID studentId, UUID centerId);

    /** Ngôn ngữ app của em (vi hoặc en), đặt lúc đăng nhập: ngôn ngữ mặc định khi học khoá nhiều ngôn ngữ mà em chưa chọn. Em không có thì {@code vi}. */
    String localeOf(UUID studentId);

    /** Như {@link #localeOf} cho nhiều em, một câu SELECT: job báo hàng loạt không hỏi từng em. Id không tồn tại thì vắng. */
    Map<UUID, String> localesOf(Collection<UUID> studentIds);

    /**
     * Tên thật phụ huynh đặt cho hồ sơ con (giải mã từ {@code students.display_name_enc}). Dữ liệu của trẻ: CHỈ trả ra cho chính gia đình (chế độ phụ huynh), không cho giáo viên, AI hay nhật ký.
     */
    Optional<String> displayNameOf(UUID studentId);

    /** Những em trong danh sách có hồ sơ chưa bị phụ huynh khoá. Khoá hồ sơ không xoá quyền học hay đăng ký thông báo đẩy, nên nơi gửi thông báo hàng loạt phải lọc qua đây. */
    Set<UUID> unlocked(Collection<UUID> studentIds);
}
