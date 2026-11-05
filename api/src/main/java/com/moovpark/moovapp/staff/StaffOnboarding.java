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

    /** @param moovCenterId trung tâm MOOV: người này thành OWNER của nó, nên soạn được kho giáo trình trong Studio */
    record MoovAdminRegistration(UUID moovCenterId, String email, String fullName, String locale) {
    }

    /** Đã có ít nhất một tài khoản Moov admin (kể cả chưa đặt mật khẩu). */
    boolean moovAdminExists();

    /**
     * Có người đăng ký trung tâm bằng email đã có tài khoản. Không tạo gì cả; chỉ gửi cho chủ email một thư báo (kèm link
     * đăng nhập và quên mật khẩu). Người đăng ký nhận cùng phản hồi như khi đăng ký mới, nên không biết email đã có tài
     * khoản hay chưa. Phải gọi trong transaction.
     */
    void notifyAlreadyRegistered(String email, String locale);

    /** Email này đã thuộc một tài khoản nhân sự. */
    boolean accountExists(String email);

    /**
     * Tạo tài khoản Moov admin (chưa có mật khẩu) và đặt email chứa link đặt mật khẩu vào hàng đợi. Phải gọi trong
     * transaction.
     */
    void registerMoovAdmin(MoovAdminRegistration registration);
}
