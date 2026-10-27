package com.moovpark.moovapp.staff;

import java.util.UUID;

/** API công khai của module {@code staff}: tạo tài khoản cho người mới vào hệ thống. */
public interface StaffOnboarding {

    /**
     * @param centerSlug dùng dựng link trong email chào mừng
     * @param email      lưu chữ thường; trùng với tài khoản đã có thì vi phạm {@code ux_staff_users_email}
     */
    record OwnerRegistration(UUID centerId, String centerSlug, String centerName, String email, String fullName, String locale) {
    }

    /**
     * Tạo tài khoản chủ trung tâm (chưa có mật khẩu), gắn vào trung tâm với vai trò OWNER, và đặt email chào mừng
     * kèm link đặt mật khẩu vào hàng đợi. Phải gọi trong transaction đang tạo trung tâm: lỗi ở đâu thì rollback cả khối.
     */
    void registerOwner(OwnerRegistration registration);
}
