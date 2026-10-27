package com.moovpark.moovapp.staff.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Nhân sự. Mới chỉ đọc (đăng nhập); tạo tài khoản làm ở đăng ký trung tâm. */
@Entity
@Table(name = "staff_users")
class StaffUser {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String email;

    /** NULL = chưa đặt mật khẩu. */
    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String locale;

    @Column(name = "platform_role", nullable = false)
    private String platformRole;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "disabled_at")
    private Instant disabledAt;

    protected StaffUser() {
    }

    /** Tài khoản chưa đặt mật khẩu, chưa xác minh email. created_at/updated_at lấy mặc định của DB. */
    StaffUser(String email, String fullName, String locale) {
        this.email = email;
        this.fullName = fullName;
        this.locale = locale;
        this.platformRole = "NONE";
    }

    /** Nhân viên Moov: vào được /moov-admin (plan mục 4.10). Chưa có mật khẩu, chưa xác minh email. */
    static StaffUser moovAdmin(String email, String fullName, String locale) {
        StaffUser admin = new StaffUser(email, fullName, locale);
        admin.platformRole = "MOOV_ADMIN";
        return admin;
    }

    UUID getId() {
        return id;
    }

    String getEmail() {
        return email;
    }

    String getPasswordHash() {
        return passwordHash;
    }

    String getFullName() {
        return fullName;
    }

    String getLocale() {
        return locale;
    }

    String getPlatformRole() {
        return platformRole;
    }

    boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    boolean isDisabled() {
        return disabledAt != null;
    }
}
