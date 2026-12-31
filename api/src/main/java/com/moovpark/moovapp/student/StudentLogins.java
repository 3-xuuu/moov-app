package com.moovpark.moovapp.student;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Đăng nhập bằng tên (Nhóm 19) nhìn từ phía trung tâm. */
public interface StudentLogins {

    /** Những em mà giáo viên của trung tâm này đặt lại được mật khẩu: chưa có email bố mẹ và đã tự tạo tài khoản ở chính trung tâm. Một câu SELECT cho cả danh sách. */
    Set<UUID> resettableBy(UUID centerId, Collection<UUID> studentIds);
}
