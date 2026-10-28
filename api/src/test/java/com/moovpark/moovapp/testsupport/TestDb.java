package com.moovpark.moovapp.testsupport;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Dọn dữ liệu nhân sự và trung tâm theo đúng thứ tự khoá ngoại. Cả context test dùng chung một DB, nên test nào tạo
 * sổ credit, nhật ký hay thành viên phải dọn sau mình: nếu không, test khác xoá {@code staff_users} sẽ vướng khoá ngoại.
 * Giữ lại trung tâm MOOV do MoovBootstrap tạo lúc khởi động.
 */
public final class TestDb {

    private TestDb() {
    }

    public static void resetStaffAndCenters(JdbcTemplate jdbc) {
        // platform_settings.updated_by trỏ tới staff_users: gỡ liên kết trước khi xoá nhân sự.
        jdbc.update("UPDATE platform_settings SET updated_by = NULL");
        jdbc.update("DELETE FROM activation_codes");
        jdbc.update("DELETE FROM code_batches");
        jdbc.update("DELETE FROM courses");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM credit_ledger");
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM staff_tokens");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM center_members");
        jdbc.update("DELETE FROM staff_users");
        jdbc.update("DELETE FROM centers WHERE kind = 'CENTER'");
        jdbc.update("DELETE FROM rate_limits");
    }
}
