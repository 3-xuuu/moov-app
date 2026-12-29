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
        // Hộp thư nhân sự không có khoá ngoại (V184) nên phải tự dọn.
        jdbc.update("DELETE FROM staff_notifications");
        // Thông báo tự soạn trỏ tới trung tâm và nhân sự.
        jdbc.update("DELETE FROM announcements");
        // platform_settings.updated_by trỏ tới staff_users: gỡ liên kết trước khi xoá nhân sự.
        jdbc.update("UPDATE platform_settings SET updated_by = NULL");
        // Học sinh trước nhân sự và trung tâm: enrollments, mã đã kích hoạt, hồ sơ trung tâm đều trỏ tới students.
        // Tiến độ và lần nộp của học sinh trước học sinh (khoá ngoại tới students).
        // Ví AI, đơn nạp AI và link trả tiền trỏ tới students; doanh thu và yêu cầu chi trả trỏ tới trung tâm và nhân sự.
        // Mã giảm giá trỏ tới trung tâm và nhân sự; mã của Moov không thuộc trung tâm nào nên phải xoá riêng.
        // Yêu cầu hoá đơn trỏ tới trung tâm và người xử lý.
        jdbc.update("DELETE FROM invoice_requests");
        jdbc.update("DELETE FROM invoice_center_settings");
        jdbc.update("DELETE FROM promo_redemptions");
        jdbc.update("DELETE FROM promo_codes");
        jdbc.update("DELETE FROM center_domains");
        jdbc.update("DELETE FROM course_templates");
        jdbc.update("DELETE FROM ai_requests");
        jdbc.update("DELETE FROM read_aloud_orders");
        jdbc.update("DELETE FROM listening_audio_orders");
        jdbc.update("DELETE FROM read_aloud_balances");
        jdbc.update("DELETE FROM quota_purchases");
        jdbc.update("DELETE FROM quota_ai_balances");
        jdbc.update("DELETE FROM ai_studio_jobs");
        jdbc.update("DELETE FROM ai_ip_blocks");
        jdbc.update("DELETE FROM speaking_scores");
        jdbc.update("DELETE FROM ai_credit_ledger");
        jdbc.update("DELETE FROM student_ai_wallets");
        jdbc.update("DELETE FROM student_ai_balances");
        jdbc.update("DELETE FROM topup_orders WHERE student_id IS NOT NULL");
        jdbc.update("DELETE FROM ai_pay_links");
        jdbc.update("DELETE FROM ai_payout_requests");
        jdbc.update("DELETE FROM center_ai_revenue_ledger");
        jdbc.update("DELETE FROM center_ai_revenue");
        jdbc.update("DELETE FROM parent_weekly_reports");
        jdbc.update("DELETE FROM parent_mode_sessions");
        jdbc.update("DELETE FROM student_parent_pins");
        jdbc.update("DELETE FROM student_parent_settings");
        jdbc.update("DELETE FROM student_notifications");
        jdbc.update("DELETE FROM weekly_rank_snapshots");
        jdbc.update("DELETE FROM enrollment_expiry_reminders");
        jdbc.update("DELETE FROM vocab_entries");
        jdbc.update("DELETE FROM student_collectibles");
        jdbc.update("DELETE FROM student_items");
        jdbc.update("DELETE FROM week_top_awards");
        jdbc.update("DELETE FROM arena_challenges");
        jdbc.update("DELETE FROM practice_duels");
        jdbc.update("DELETE FROM referrals");
        jdbc.update("DELETE FROM referral_codes");
        jdbc.update("DELETE FROM arena_match_players");
        jdbc.update("DELETE FROM arena_matches");
        jdbc.update("DELETE FROM arena_ratings");
        // Chủ đề, bộ câu và mùa do test tạo (chủ đề quick-math và Mùa 1 là seed của V62, giữ lại).
        jdbc.update("DELETE FROM arena_questions");
        jdbc.update("DELETE FROM arena_topics WHERE key <> 'quick-math'");
        jdbc.update("DELETE FROM arena_seasons WHERE name <> 'Mùa 1'");
        jdbc.update("DELETE FROM energy_ledger");
        jdbc.update("DELETE FROM quest_progress");
        jdbc.update("DELETE FROM week_chests");
        jdbc.update("DELETE FROM module_chests");
        jdbc.update("DELETE FROM weekly_xp");
        jdbc.update("DELETE FROM study_days");
        jdbc.update("DELETE FROM student_badges");
        jdbc.update("DELETE FROM student_stats");
        jdbc.update("DELETE FROM exam_attempts");
        jdbc.update("DELETE FROM activity_progress");
        jdbc.update("DELETE FROM activity_records");
        jdbc.update("DELETE FROM activity_attempts");
        jdbc.update("DELETE FROM enrollments");
        jdbc.update("UPDATE activation_codes SET status = 'AVAILABLE', activated_at = NULL, activated_by = NULL WHERE status = 'ACTIVATED'");
        jdbc.update("DELETE FROM student_center_profiles");
        jdbc.update("DELETE FROM student_refresh_tokens");
        jdbc.update("DELETE FROM otp_challenges");
        jdbc.update("UPDATE students SET active_device_id = NULL");
        jdbc.update("DELETE FROM devices");
        jdbc.update("DELETE FROM certificate_requests");
        jdbc.update("DELETE FROM certificates");
        jdbc.update("DELETE FROM capstone_submissions");
        jdbc.update("DELETE FROM topup_orders WHERE course_order_id IS NOT NULL");
        jdbc.update("DELETE FROM bank_feed_events");
        jdbc.update("DELETE FROM center_bank_feeds");
        jdbc.update("DELETE FROM center_gateway_payments");
        jdbc.update("DELETE FROM course_landing_images");
        jdbc.update("DELETE FROM course_landings");
        jdbc.update("DELETE FROM course_inquiries");
        jdbc.update("DELETE FROM course_orders");
        // Gia đình (V117): hồ sơ chủ và gia đình trỏ vào nhau, gỡ liên kết trước khi xoá.
        jdbc.update("DELETE FROM family_sessions");
        jdbc.update("UPDATE family_accounts SET owner_student_id = NULL");
        // Hồ sơ con không có email hay SĐT riêng (ck_students_contact chỉ cho khi còn family_id): xoá trước khi gỡ liên kết của các hồ sơ còn lại.
        jdbc.update("DELETE FROM students WHERE email_idx IS NULL AND phone_idx IS NULL");
        jdbc.update("UPDATE students SET family_id = NULL");
        jdbc.update("DELETE FROM students");
        jdbc.update("DELETE FROM family_accounts");
        // Cửa hàng khoá (V95): đơn trỏ tới sản phẩm, lô và mã; lô nhiều khoá trỏ tới lô.
        jdbc.update("DELETE FROM center_payment_accounts");
        jdbc.update("DELETE FROM course_product_items");
        jdbc.update("DELETE FROM course_products");
        jdbc.update("DELETE FROM code_batch_extra_courses");
        jdbc.update("DELETE FROM activation_codes");
        jdbc.update("DELETE FROM code_batches");
        // Bảng con trước bảng cha: activity_media trỏ tới activities và media_assets.
        jdbc.update("DELETE FROM activity_media");
        jdbc.update("DELETE FROM activities");
        jdbc.update("DELETE FROM course_version_media");
        jdbc.update("DELETE FROM course_version_notices");
        jdbc.update("DELETE FROM course_versions");
        jdbc.update("DELETE FROM media_assets");
        jdbc.update("DELETE FROM media_usage");
        jdbc.update("DELETE FROM media_file_intents");
        jdbc.update("DELETE FROM lessons");
        jdbc.update("DELETE FROM course_modules");
        jdbc.update("DELETE FROM center_courses");
        jdbc.update("DELETE FROM courses");
        jdbc.update("DELETE FROM export_jobs");
        jdbc.update("DELETE FROM min_topup_reminders");
        jdbc.update("DELETE FROM payment_ipn_log");
        jdbc.update("DELETE FROM topup_orders");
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
