package com.moovpark.moovapp.platform.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Kiểm tra giá trị setting trước khi lưu. Giá trị sai (số âm, tên trường lạ) sẽ làm hỏng code đọc nó ở chỗ khác, nên
 * chặn ngay lúc ghi. Setting chưa có quy tắc ở đây thì không sửa được: thêm setting mới phải thêm cả quy tắc.
 */
final class SettingValidator {

    private static final Set<String> CREDIT_SOURCES = Set.of("OWN", "LIBRARY");
    private static final Set<String> CREDIT_MONTHS = Set.of("1", "3", "6", "9", "12");
    private static final long MAX_QUOTA_BYTES = 1L << 40; // 1 TiB
    private static final long MAX_UPLOAD_BYTES = 30L * 1024 * 1024; // dưới trần 32MB Caddy mở cho /api/admin/media
    private static final long MAX_VIDEO_BYTES = 300L * 1024 * 1024; // dưới trần 310MB Caddy mở cho /api/admin/media
    private static final long MAX_IMAGE_PIXELS = 40_000_000L;

    private SettingValidator() {
    }

    static void validate(String key, JsonNode value) {
        switch (key) {
            case "code.max_per_batch" -> integer(key, value, 1, 10_000);
            case "device.max_active" -> integer(key, value, 1, 10);
            case "device.self_remove_per_year" -> integer(key, value, 0, 100);
            // Tối đa 24 giờ: bộ đếm nằm ở `rate_limits`, mà `RateLimitPurger` xoá dòng cũ hơn 1 ngày. Đặt dài hơn thì hạn mức tự hết sau khoảng một ngày
            // và trung tâm lại reset được thiết bị của học sinh (kéo em khỏi máy đang học ở trung tâm khác).
            case "device.center_reset_hours" -> integer(key, value, 1, 24);
            case "storage.quota_bytes" -> integer(key, value, 0, MAX_QUOTA_BYTES);
            // Trần của api: spring.servlet.multipart.max-file-size. Đặt cao hơn thì file vẫn bị Spring chặn trước.
            case "media.max_image_bytes", "media.max_audio_bytes" -> integer(key, value, 1, MAX_UPLOAD_BYTES);
            case "media.max_video_bytes" -> integer(key, value, 1, MAX_VIDEO_BYTES);
            case "media.uploads_per_hour", "media.stock_searches_per_hour", "branding.uploads_per_hour" -> integer(key, value, 1, 10_000);
            case "domain.checks_per_hour", "domain.changes_per_day" -> integer(key, value, 1, 1_000);
            // Nhóm 9 (E1): app của em cài lên điện thoại. Link công khai (LINK) mặc định tắt vì là dữ liệu của trẻ em.
            case "workshop.max_publications_per_student" -> integer(key, value, 1, 100);
            case "workshop.publishes_per_hour", "workshop.rotates_per_hour" -> integer(key, value, 1, 1_000);
            case "workshop.public_reads_per_minute", "workshop.public_media_reads_per_minute" -> integer(key, value, 1, 100_000);
            case "workshop.link_publish_enabled" -> bool(key, value);
            case "workshop.history_keep" -> integer(key, value, 1, 50);
            case "workshop.history_interval_minutes" -> integer(key, value, 0, 1_440);
            // Nhóm 9 (S1): Sân khấu Khối. Trần dự án 10MB là mặc định; Caddy (`@stage_upload`) cho 11MB nên không đặt trần cao hơn 10MB ở đây.
            case "stage.max_project_bytes" -> integer(key, value, 1, 10 * 1024 * 1024);
            case "stage.saves_per_minute", "stage.submits_per_hour", "stage.starter_uploads_per_hour" -> integer(key, value, 1, 10_000);
            // Nhóm 10 (J1): Sân khấu Bé. Cùng trần 10MB với Sân khấu Khối (Caddy `@jr_upload` cho 11MB; `JrInspector.MAX_BYTES` là trần cứng).
            case "jr.max_project_bytes" -> integer(key, value, 1, 10 * 1024 * 1024);
            case "jr.saves_per_minute", "jr.submits_per_hour", "jr.starter_uploads_per_hour" -> integer(key, value, 1, 10_000);
            // Nhóm 17 (N1): ngưỡng của chuông nhân sự.
            // 0 là tắt việc gửi thông báo tự soạn.
            case "announcement.center_per_day", "announcement.moov_per_day" -> integer(key, value, 0, 1_000);
            case "notice.ai_job_min_seconds" -> integer(key, value, 0, 86_400);
            case "notice.credit_low" -> integer(key, value, 0, 1_000_000);
            case "notice.moov_topup_vnd" -> integer(key, value, 1, 2_000_000_000);
            case "notice.moov_ai_failures_per_hour" -> integer(key, value, 1, 10_000);
            // Nhóm 11 (K1): cửa hàng khoá. Số đơn tạo ra là số mã sẽ phát, nên có trần theo IP và theo người mua.
            case "shop.max_products_per_center" -> integer(key, value, 1, 100);
            case "shop.orders_per_hour_per_ip", "shop.orders_per_day_per_email" -> integer(key, value, 1, 1_000);
            case "shop.pending_order_hours" -> integer(key, value, 1, 720);
            case "shop.resends_per_hour_per_order" -> integer(key, value, 1, 100);
            case "payment.bank_account_changes_per_hour", "payment.center_gateway_changes_per_hour" -> integer(key, value, 1, 100);
            // Stripe không nhận Checkout Session sống dưới 30 phút và quá 24 giờ.
            case "payment.center_gateway_window_minutes" -> integer(key, value, 30, 1_440);
            case "payment.center_gateway_key_lock_grace_minutes" -> integer(key, value, 0, 10_080);
            case "payment.center_webhooks_per_minute", "payment.bank_feed_webhooks_per_minute" -> integer(key, value, 1, 100_000);
            case "payment.bank_feed_changes_per_hour" -> integer(key, value, 1, 100);
            case "payment.bank_feed_events_keep_days" -> integer(key, value, 7, 730);
            case "payment.stripe_webhook_tolerance_seconds" -> integer(key, value, 30, 3_600);
            case "shop.trials_per_day_per_ip" -> integer(key, value, 1, 1000);
            case "shop.public_reads_per_minute" -> integer(key, value, 1, 100_000);
            // Đăng ký tư vấn ở trang giới thiệu khoá (V123): có số điện thoại và tên trẻ, nên giữ có hạn.
            case "shop.inquiries_per_hour_per_ip", "shop.inquiries_per_day_per_phone", "shop.inquiry_emails_per_hour_per_center" -> integer(key, value, 1, 1_000);
            case "shop.landing_edits_per_hour", "shop.landing_uploads_per_hour" -> integer(key, value, 1, 1_000);
            case "shop.inquiries_keep_days" -> integer(key, value, 7, 730);
            // Nhóm 10 (G1): Phòng trưng bày. Công tắc mặc định tắt (dữ liệu của trẻ em); tắt là nút dừng khẩn. Ngưỡng tự ẩn tính theo số em báo cáo khác nhau.
            case "showcase.enabled" -> bool(key, value);
            case "showcase.max_items_per_student" -> integer(key, value, 1, 100);
            case "showcase.submits_per_hour", "showcase.reports_per_hour" -> integer(key, value, 1, 1_000);
            case "showcase.reactions_per_minute" -> integer(key, value, 1, 10_000);
            case "showcase.report_hide_threshold" -> integer(key, value, 1, 20);
            case "showcase.page_size_max" -> integer(key, value, 1, 100);
            case "showcase.free_projects_max" -> integer(key, value, 1, 100);
            case "showcase.remixes_per_hour" -> integer(key, value, 1, 1_000);
            // Nhóm 9 (W1): thế giới riêng của trung tâm. Số phòng tối đa 12 là trần của `WorldScenes.MAX_ROOMS` (và của schema).
            case "world.max_per_center" -> integer(key, value, 1, 100);
            case "world.max_rooms" -> integer(key, value, 1, 12);
            case "world.uploads_per_hour" -> integer(key, value, 1, 10_000);
            case "world.max_assets_per_center" -> integer(key, value, 1, 10_000);
            // Từ 1 triệu: thấp hơn thì cả ảnh minh hoạ thường cũng bị từ chối. Trần trên 40 triệu (khoảng 6300×6300, giải mã ra
            // chừng 160MB RGBA): cao hơn thì ảnh làm hết RAM điện thoại tầm trung.
            case "media.max_image_pixels" -> integer(key, value, 1_000_000, MAX_IMAGE_PIXELS);
            case "leaderboard.keep_weeks" -> integer(key, value, 2, 520);
            case "leaderboard.week_top_count" -> integer(key, value, 1, 20);
            case "vocab.mastery_streak" -> integer(key, value, 1, 20);
            case "vocab.own_max" -> integer(key, value, 1, 1000);
            case "vocab.own_writes_per_hour" -> integer(key, value, 1, 1000);
            // Hạn mức đăng nhập, đăng ký, mời, kích hoạt mã và các đường ghi hay bị lạm dụng (chuyển từ hằng số trong code, V137).
            // Các hạn mức chống dò mật khẩu và spam đăng ký có trần thấp: đặt quá cao là tắt luôn lớp chặn.
            case "auth.login_per_email", "auth.login_per_ip", "auth.forgot_per_ip_per_hour", "auth.forgot_per_email_per_hour",
                 "auth.set_password_per_ip_per_hour", "auth.accept_invite_per_ip_per_hour" -> integer(key, value, 1, 1_000);
            case "center.register_per_ip_per_hour", "center.register_per_email_per_day",
                 "center.invites_per_center_per_hour", "center.invites_per_recipient_per_day",
                 "code.exports_per_center_per_hour", "workshop.app_saves_per_minute", "workshop.preview_codes_per_hour",
                 "workshop.preview_opens_per_10_minutes", "learning.big_answers_per_hour",
                 "gamification.nickname_changes_per_hour" -> integer(key, value, 1, 100_000);
            case "auth.login_window_minutes", "code.activation_failure_window_minutes" -> integer(key, value, 1, 1_440);
            case "code.activation_max_failures" -> integer(key, value, 1, 1_000);
            case "ai.packs" -> aiPacks(value);
            case "ai.enabled", "ai.hint_enabled", "ai.pronunciation_enabled", "ai.code_debug_enabled", "ai.buddy_enabled", "ai.buddy_image_enabled", "ai.project_hint_enabled", "ai.stage_speech_enabled", "ai.stage_translate_enabled", "ai.lookup_enabled", "ai.writing_grade_enabled", "ai.writing_practice_enabled", "ai.writing_practice_ielts_toeic_enabled", "ai.speaking_practice_enabled", "ai.speaking_practice_ielts_toeic_enabled", "ai.free_turns_enabled" -> bool(key, value);
            case "ai.cooldown_seconds" -> integer(key, value, 0, 3_600);
            case "ai.daily_cap" -> integer(key, value, 1, 10_000);
            case "ai.daily_cap_zone" -> zoneId(key, value);
            case "ai.cost_hint", "ai.cost_code_debug", "ai.cost_buddy", "ai.cost_lookup" -> integer(key, value, 1, 1_000);
            case "ai.lookup_free_daily" -> integer(key, value, 0, 1_000);
            case "ai.free_daily" -> integer(key, value, 0, 200);
            case "ai.free_turns_per_code" -> integer(key, value, 0, 5_000);
            case "ai.free_writing_per_code", "ai.free_speaking_per_code" -> integer(key, value, 0, 100);
            case "ai.lookup_daily_cap", "ai.lookup_speech_daily_cap" -> integer(key, value, 1, 1_000);
            case "ai.writing_grade_daily_cap" -> integer(key, value, 1, 10_000);
            case "ai.writing_grade_runs_ielts", "ai.writing_grade_runs_cambridge", "ai.writing_grade_runs_toeic" -> integer(key, value, 1, 100);
            case "ai.cost_pronunciation", "ai.cost_writing_toeic", "ai.cost_writing_cambridge", "ai.cost_writing_ielts", "ai.cost_speaking_toeic", "ai.cost_speaking_cambridge", "ai.cost_speaking_ielts" -> integer(key, value, 0, 1_000);
            // K4c, K12 (V113): AI Buddy. Trần ngày của gói kèm Buddy; câu hỏi của em; file tải lên (trần 10485760 byte = trần Caddy 11MB của đường /buddy/upload); ảnh chụp (trần 2,5MB dưới trần chung 3MB của Caddy).
            // Trần 300 theo hợp đồng ai-service (`BuddyRequest.question` tối đa 300 ký tự): lớn hơn thì AI từ chối cả lượt; câu hỏi nằm ở query string của đường tải file và ảnh nên cũng cần ngắn.
            case "ai.buddy_question_max_chars" -> integer(key, value, 20, 300);
            case "ai.buddy_upload_max_bytes" -> integer(key, value, 10_000, 10_485_760);
            case "ai.buddy_uploads_per_hour" -> integer(key, value, 1, 1_000);
            case "ai.buddy_image_max_bytes" -> integer(key, value, 10_000, 2_500_000);
            case "ai.buddy_image_uses" -> integer(key, value, 1, 20);
            case "ai.hint_max_steps" -> integer(key, value, 1, 3); // ai-service chỉ có bậc 1 đến 3 (hint_level)
            case "ai.blocked_log_per_hour" -> integer(key, value, 1, 1_000);
            case "ai.ip_max_per_minute" -> integer(key, value, 1, 10_000);
            case "ai.ip_block_minutes" -> integer(key, value, 1, 10_080);
            // 1MB và 15 giây là trần của hợp đồng cổng AI; nâng quá thì engine từ chối, và Spring chặn multipart từ 21MB.
            case "ai.audio_max_bytes" -> integer(key, value, 10_000, 1_048_576); // hợp đồng cổng AI: tối đa 1MB
            case "ai.audio_max_seconds" -> integer(key, value, 1, 15); // hợp đồng cổng AI: tối đa 15 giây
            case "ai.log_keep_days" -> integer(key, value, 7, 3_650);
            case "ai.pending_timeout_minutes" -> integer(key, value, 1, 1_440);
            // B19: sinh bài ở Studio (Moov trả tiền AI). 100.000 ký tự là trần của ai-service; mỗi bài một lần gọi AI nên trần số bài giữ job trong 60 giây x số bài.
            case "ai.studio_jobs_per_day" -> integer(key, value, 1, 1_000);
            case "ai.studio_max_items" -> integer(key, value, 1, 20);
            case "ai.studio_source_max_chars" -> integer(key, value, 1_000, 500_000);
            // Trần 8: Tomcat nhận mặc định tối đa 10 phần mỗi multipart (file cộng phần request).
            case "ai.studio_item_retries" -> integer(key, value, 0, 10);
            case "ai.studio_source_refunds_per_day" -> integer(key, value, 0, 200);
            // Gói nâng hạn mức bán bằng credit (V148).
            case "quota.ai_pack_credits", "quota.storage_pack_credits", "quota.writing_pack_credits" -> integer(key, value, 1, 1_000);
            case "quota.ai_pack_course_runs", "quota.ai_pack_lesson_runs", "quota.writing_pack_runs" -> integer(key, value, 1, 10_000);
            case "quota.storage_pack_bytes" -> integer(key, value, 1L << 20, MAX_QUOTA_BYTES);
            case "quota.storage_pack_months" -> integer(key, value, 1, 60);
            case "quota.max_packs_per_purchase" -> integer(key, value, 1, 100);
            case "quota.storage_reminder_first_days", "quota.storage_reminder_last_days" -> integer(key, value, 1, 90);
            case "ai.studio_course_jobs_per_day" -> integer(key, value, 1, 100);
            case "ai.studio_course_max_activities" -> integer(key, value, 1, 5_000); // ai-service phải nhận được cỡ này (OUTLINE_MAX_ACTIVITIES)
            case "ai.studio_job_keep_days" -> integer(key, value, 1, 90);
            // K8 (V111): đọc to cho khoá Scratch Jr. 1.000 ký tự mỗi đoạn là trần của endpoint TTS đề xuất; 5 MiB mỗi file thấp hơn trần đọc phản hồi của HttpAiGateway (6 MiB).
            // Nhóm 11 (K9): proxy đọc to và dịch cho Sân khấu Khối và Xưởng App. Trần chữ 500 vì extension `translate` của Scratch nhận câu ngắn, và AI tính tiền theo ký tự.
            case "stage_ai.per_minute" -> integer(key, value, 1, 600);
            case "ai.pronunciation_check_per_minute" -> integer(key, value, 1, 600);
            case "stage_ai.per_day" -> integer(key, value, 1, 10_000);
            case "stage_ai.ip_per_minute" -> integer(key, value, 1, 100_000);
            case "stage_ai.max_chars" -> integer(key, value, 10, 500);
            case "stage_ai.languages" -> languageList(value);
            case "listening.audio_requests_per_hour" -> integer(key, value, 1, 1_000);
            case "read_aloud.enabled", "read_aloud.autoplay_enabled" -> bool(key, value);
            case "read_aloud.max_chars_per_text" -> integer(key, value, 20, 1_000);
            case "read_aloud.max_texts_per_course" -> integer(key, value, 1, 10_000);
            case "read_aloud.max_chars_per_course" -> integer(key, value, 100, 500_000);
            case "read_aloud.max_audio_bytes" -> integer(key, value, 10_000, 5_242_880);
            case "read_aloud.jobs_per_day" -> integer(key, value, 1, 1_000);
            case "read_aloud.speed_percent" -> integer(key, value, 50, 150);
            case "read_aloud.reads_per_minute" -> integer(key, value, 1, 100_000);
            case "read_aloud.max_chars_per_job" -> integer(key, value, 100, 1_000_000);
            case "read_aloud.chars_per_credit" -> integer(key, value, 100, 1_000_000);
            case "read_aloud.voices" -> voices(value);
            case "read_aloud.texts_per_run" -> integer(key, value, 1, 100);
            case "ai.pay_link_hours" -> integer(key, value, 1, 720);
            case "ai.orders_per_hour", "ai.checkouts_per_hour", "ai.public_requests_per_hour" -> integer(key, value, 1, 1_000);
            // Đấu trường (B22, V62). Mọi khoảng có cận để một lần sửa tay không làm trận vô nghĩa (câu dài một giờ) hay kéo cả api (giữ kết nối quá nhiều).
            case "arena.questions_per_match" -> integer(key, value, 3, 20);
            case "arena.question_seconds" -> integer(key, value, 1, 60);
            case "arena.countdown_seconds" -> integer(key, value, 0, 10);
            case "arena.queue_idle_seconds" -> integer(key, value, 5, 86_400);
            case "arena.reveal_seconds" -> integer(key, value, 0, 10);
            case "arena.points_correct" -> integer(key, value, 1, 1_000);
            case "arena.points_speed_max", "arena.combo_bonus" -> integer(key, value, 0, 1_000);
            case "arena.combo_streak" -> integer(key, value, 2, 10);
            case "arena.tier_points" -> integer(key, value, 10, 10_000);
            case "arena.rating_deltas" -> arenaRatingDeltas(value);
            case "arena.band_points" -> integer(key, value, 0, 100_000);
            case "arena.widen_after_seconds", "arena.group_wait_seconds" -> integer(key, value, 1, 600);
            case "arena.energy_win", "arena.energy_draw", "arena.energy_loss" -> integer(key, value, 0, 1_000);
            case "arena.energy_daily_cap" -> integer(key, value, 0, 10_000);
            case "arena.max_live_players" -> integer(key, value, 2, 5_000);
            case "arena.queue_per_minute", "arena.answers_per_minute" -> integer(key, value, 1, 600);
            case "arena.result_keep_seconds" -> integer(key, value, 10, 3_600);
            case "arena.recent_matches" -> integer(key, value, 1, 50);
            case "arena.board_size" -> integer(key, value, 1, 100);
            // Thách đấu (B23): mã sống 1 đến 60 phút (mã 6 ký tự, sống lâu thì dễ bị dò); hạn mức tạo và nhập mã; giữ dòng đã xong tối đa 90 ngày.
            case "arena.challenge_minutes" -> integer(key, value, 1, 60);
            case "arena.challenge_creates_per_hour" -> integer(key, value, 1, 600);
            case "arena.challenge_joins_per_minute" -> integer(key, value, 1, 120);
            case "arena.challenge_keep_days" -> integer(key, value, 1, 90);
            // Đấu thực hành: thời gian làm bài, hạn chờ bạn vào, năng lượng thắng và hoà, hạn mức tạo, thời gian giữ màn kết quả.
            case "arena.practice_minutes_stage", "arena.practice_minutes_jr", "arena.practice_minutes_app" -> integer(key, value, 1, 240);
            case "arena.practice_wait_minutes" -> integer(key, value, 1, 120);
            case "arena.practice_energy_win", "arena.practice_energy_draw" -> integer(key, value, 0, 1_000);
            case "arena.practice_creates_per_hour" -> integer(key, value, 1, 600);
            case "arena.practice_result_minutes" -> integer(key, value, 1, 120);
            // Huy hiệu Chiến Thần Đấu Trường (U14): số trận thắng có điểm hạng trong một mùa.
            case "arena.badge_wins" -> integer(key, value, 1, 1_000);
            // Mời bạn (B23).
            case "referral.energy" -> integer(key, value, 0, 1_000);
            case "referral.max_per_month" -> integer(key, value, 1, 1_000);
            case "referral.claims_per_hour" -> integer(key, value, 1, 600);
            case "parent.pin_lock_failures" -> integer(key, value, 1, 20);
            case "parent.pin_lock_minutes" -> integer(key, value, 1, 1_440);
            case "parent.pin_max_failures" -> integer(key, value, 1, 200);
            case "parent.session_minutes" -> integer(key, value, 1, 240);
            case "parent.curfew_until_hour" -> integer(key, value, 0, 12);
            case "parent.weekly_report_hour" -> integer(key, value, 0, 23);
            case "notification.keep_days" -> integer(key, value, 7, 3_650);
            case "notification.new_content_days" -> integer(key, value, 1, 30);
            case "leaderboard.rank_up_min" -> integer(key, value, 1, 100);
            case "enrollment.expiry_reminder_days" -> reminderDays(value);
            // Ảnh tải lên (V165): dưới 100 KB thì ảnh thường không lọt; trần theo Caddy (ImageLimits.CEILING_BYTES).
            case "image.logo_max_bytes", "image.cover_max_bytes", "image.landing_max_bytes", "image.certificate_max_bytes",
                 "image.world_max_bytes", "image.world_room_max_bytes", "image.world_sticker_max_bytes", "image.world_tile_max_bytes" ->
                    integer(key, value, 102_400, ImageLimits.CEILING_BYTES);
            // OTP đăng nhập của học sinh và phụ huynh (V165). Trần theo IP là 100: cao hơn thì dò mã và rải thư rác được. VM load test nâng thẳng trong DB (loadtest/README.md).
            case "student.otp_minutes" -> integer(key, value, 1, 30);
            case "student.otp_max_attempts" -> integer(key, value, 3, 10);
            case "student.otp_resend_seconds" -> integer(key, value, 30, 600);
            case "student.otp_per_email_per_day" -> integer(key, value, 1, 50);
            case "student.otp_per_ip_per_day", "student.otp_verify_per_ip_per_quarter_hour" -> integer(key, value, 5, 100);
            case "auth.reset_link_hours" -> integer(key, value, 1, 72);
            case "auth.invite_link_days" -> integer(key, value, 1, 30);
            case "notification.push_browsers_per_student" -> integer(key, value, 1, 50);
            case "parent.strong_percent" -> integer(key, value, 1, 100);
            case "parent.insight_min_scored" -> integer(key, value, 1, 50);
            case "workshop.preview_code_minutes" -> integer(key, value, 1, 60);
            case "workshop.preview_active_codes" -> integer(key, value, 1, 20);
            case "ai.lookup_ip_max_per_minute" -> integer(key, value, 1, 100_000);
            case "ai.pay_link_keep_days" -> integer(key, value, 1, 365);
            case "arena.max_questions_per_topic" -> integer(key, value, 1, 20_000);
            case "arena.import_max_rows" -> integer(key, value, 1, 2_000);
            case "leaderboard.top_size" -> integer(key, value, 3, 100);
            // Dưới 10 phút khách nhập thẻ không kịp; quá 60 phút thì giá đã chụp vào đơn giữ quá lâu.
            case "payment.checkout_minutes" -> integer(key, value, 10, 60);
            case "payment.ipn_log_keep_days" -> integer(key, value, 30, 3_650);
            case "exam.default_minutes" -> integer(key, value, 1, 300);
            case "report.exports_per_hour" -> integer(key, value, 1, 1_000);
            case "report.max_export_rows" -> integer(key, value, 1, 1_000_000);
            case "report.export_ttl_hours" -> integer(key, value, 1, 720);
            case "exam.starts_per_hour" -> integer(key, value, 1, 1_000);
            case "exam.grace_seconds" -> integer(key, value, 0, 600);
            case "exam.saves_per_hour" -> integer(key, value, 1, 100_000);
            case "exam.cert_pass_score" -> integer(key, value, 1, 100);
            case "capstone.working_days" -> integer(key, value, 1, 30);
            case "capstone.unlock_percent" -> integer(key, value, 0, 100);
            case "capstone.pass_total" -> integer(key, value, 4, 20);
            case "certificate.good_from", "certificate.excellent_from" -> integer(key, value, 1, 100);
            case "certificate.verifies_per_minute" -> integer(key, value, 1, 1_000);
            case "certificate.issues_per_hour" -> integer(key, value, 1, 1_000);
            case "certificate.pdfs_per_hour" -> integer(key, value, 1, 10_000);
            case "parent.pulse_min_interval_hours" -> integer(key, value, 1, 168);
            case "parent.pulse_max_events" -> integer(key, value, 1, 30);
            case "parent.pulse_ai_enabled" -> bool(key, value);
            case "parent.contact_changes_per_hour" -> integer(key, value, 1, 1_000);
            case "parent.contacts_per_email" -> integer(key, value, 1, 100);
            // Tài khoản gia đình (Nhóm 12, lát F): số hồ sơ con tối đa, cửa sổ đổi con không cần PIN sau OTP, và hạn của phiên gia đình.
            case "family.max_children" -> integer(key, value, 1, 20);
            case "family.pick_without_pin_minutes" -> integer(key, value, 0, 1_440);
            case "family.session_days" -> integer(key, value, 1, 90);
            case "workshop.share_days" -> integer(key, value, 1, 365);
            // Đăng nhập cho bé bằng tên (Nhóm 19): mật khẩu chỉ 6 số nên trần nhập sai phải thấp. Khoá và bộ đếm nằm ở `rate_limits` (dọn sau 1 ngày) nên khoá tối đa 24 giờ.
            case "child_login.max_failures" -> integer(key, value, 1, 20);
            case "child_login.lock_minutes" -> integer(key, value, 1, 1_440);
            case "child_login.max_failures_per_day" -> integer(key, value, 1, 100);
            case "child_login.ip_failures_per_quarter_hour" -> integer(key, value, 5, 300);
            case "child_login.signup_taken_per_ip_per_hour" -> integer(key, value, 1, 300);
            case "child_login.center_resets_per_day" -> integer(key, value, 1, 20);
            case "exam.practical_weight" -> integer(key, value, 1, 99);
            case "workshop.share_reads_per_minute" -> integer(key, value, 1, 10_000);
            case "workshop.shares_per_student" -> integer(key, value, 1, 200);
            case "capstone.submits_per_hour" -> integer(key, value, 1, 1_000);
            case "exam.cert_max_attempts" -> integer(key, value, 1, 20);
            case "exam.cert_wait_hours" -> integer(key, value, 0, 720);
            case "learning.attempts_per_hour" -> integer(key, value, 1, 100_000);
            // Trần thời gian của một lần nộp: tối thiểu 1 giây, tối đa 1 giờ (client đo nên không tin được).
            case "learning.max_active_ms" -> integer(key, value, 1_000, 3_600_000);
            case "learning.max_active_ms_per_day" -> integer(key, value, 60_000, 86_400_000);
            case "learning.history_max_days" -> integer(key, value, 1, 366);
            // Từ 730 (2 năm): quyền học tối đa 12 tháng cộng một lần gia hạn, mà độ đúng theo bài học (StudentReports.lessonAccuracy) cộng MỌI dòng của khoá. Thấp hơn thì
            // StudyDaysPurger xoá dòng của học sinh còn đang học. Cũng cao hơn trần của learning.history_max_days (366) vì lịch sử học đọc cùng bảng.
            case "learning.study_days_keep_days" -> integer(key, value, 730, 3_650);
            case "gamification.level_base_xp" -> integer(key, value, 1, 100_000);
            case "gamification.streak_grace_days" -> integer(key, value, 1, 60);
            case "gamification.streak_reminder_hour" -> integer(key, value, 0, 23);
            case "gamification.level_step_xp" -> integer(key, value, 0, 100_000);
            // Số ngày học trong tuần để có rương tuần: tối đa 7 (một tuần chỉ có 7 ngày, lớn hơn thì không bao giờ có rương).
            case "chest.week_days" -> integer(key, value, 1, 7);
            case "chest.week_energy", "chest.module_energy" -> integer(key, value, 1, 100_000);
            // Ít nhất 2 ngày: mốc dọn tính theo giờ Việt Nam còn ngày của dòng theo múi giờ trung tâm; hạn quá ngắn có thể xoá dòng của HÔM NAY ở trung tâm lệch múi giờ.
            case "quest.keep_days" -> integer(key, value, 2, 3_650);
            case "code.send_max_per_request" -> integer(key, value, 1, 1_000);
            case "code.sends_per_hour" -> integer(key, value, 1, 100_000);
            case "code.sends_per_recipient_per_day" -> integer(key, value, 1, 1_000);
            case "code.send_cooldown_seconds" -> integer(key, value, 0, 86_400);
            case "code.lookups_per_minute" -> integer(key, value, 1, 10_000);
            case "content.max_activities_per_lesson" -> integer(key, value, 1, 500);
            case "content.max_activities_per_course" -> integer(key, value, 1, 20_000);
            case "content.imports_per_hour" -> integer(key, value, 1, 1_000);
            case "content.import_media_pull_seconds" -> integer(key, value, 10, 3_600);
            case "content.import_checks_per_hour" -> integer(key, value, 1, 10_000);
            case "content.max_activity_bytes" -> integer(key, value, 1_000, 200_000);
            case "content.default_activity_points" -> integer(key, value, 0, 1_000);
            case "content.max_modules_per_course" -> integer(key, value, 1, 500);
            case "content.max_lessons_per_module" -> integer(key, value, 1, 1_000);
            case "content.max_lessons_per_course" -> integer(key, value, 1, 10_000);
            case "directory.searches_per_minute" -> integer(key, value, 1, 100_000);
            case "directory.max_subjects" -> integer(key, value, 1, 20);
            case "topup.vnd_per_credit" -> integer(key, value, 1, 10_000_000);
            case "topup.usd_cents_per_credit" -> integer(key, value, 1, 1_000_000);
            case "payment.paypal_webhooks_per_minute" -> integer(key, value, 1, 100_000);
            case "topup.country_lock_grace_minutes" -> integer(key, value, 0, 10_080);
            case "topup.orders_per_hour" -> integer(key, value, 1, 1_000);
            case "topup.packages" -> topupPackages(value);
            case "min_topup" -> minTopup(value);
            case "code.credit_cost" -> creditCost(value);
            // Mã giảm giá (V185). Sàn số phải trả không thấp hơn mức cổng nhận (VNPAY 5.000đ, Stripe 50 cent). Mã giảm 100% không làm: trần phần trăm là 99.
            case "promo.min_payable_vnd" -> integer(key, value, 5_000, 10_000_000);
            case "promo.min_payable_usd_cents" -> integer(key, value, 50, 1_000_000);
            case "promo.max_percent" -> integer(key, value, 1, 99);
            case "promo.checks_per_minute" -> integer(key, value, 1, 1_000);
            case "promo.max_codes_per_center" -> integer(key, value, 1, 10_000);
            case "promo.transfer_hold_minutes" -> integer(key, value, 10, 1_440);
            // Yêu cầu xuất hoá đơn (V186). Địa chỉ nhận thư báo có yêu cầu của Moov; chuỗi trống là không gửi.
            case "invoice.enabled" -> bool(key, value);
            case "invoice.request_window_days" -> integer(key, value, 1, 365);
            case "invoice.saves_per_hour" -> integer(key, value, 1, 1_000);
            case "invoice.mails_per_recipient_per_hour" -> integer(key, value, 1, 1_000);
            case "invoice.moov_notify_email" -> optionalEmail(key, value);
            case "invoice.unpaid_keep_days" -> integer(key, value, 7, 365);
            default -> throw invalid(key + " chưa có quy tắc kiểm tra nên chưa sửa được.");
        }
    }

    /** Danh sách các mức credit được nạp: 1 đến 50 số nguyên dương không trùng. */
    /** Danh sách mã ngôn ngữ hai chữ thường cách nhau dấu phẩy ({@code vi,en,ja}), 1 đến 10 mã, không trùng. */
    private static void languageList(JsonNode value) {
        if (value == null || !value.isTextual() || !value.asText().matches("[a-z]{2}(,[a-z]{2}){0,9}")) {
            throw invalid("stage_ai.languages phải là danh sách mã hai chữ cái thường cách nhau dấu phẩy, ví dụ vi,en,ja (tối đa 10).");
        }
        String[] codes = value.asText().split(",");
        if (new HashSet<>(List.of(codes)).size() != codes.length) {
            throw invalid("stage_ai.languages có mã trùng.");
        }
    }

    /** Giọng đọc AI theo ngôn ngữ khoá ({@code {"vi": "vi-VN-Chirp3-HD-Despina"}}), tối đa 10. Tên giọng có tồn tại hay không chỉ dịch vụ TTS biết: sai thì đơn hỏng cả lượt và được hoàn credit. */
    private static void voices(JsonNode value) {
        if (value == null || !value.isObject() || value.size() > 10) {
            throw invalid("read_aloud.voices phải là object ngôn ngữ và tên giọng, tối đa 10 ngôn ngữ.");
        }
        value.fields().forEachRemaining(entry -> {
            if (!entry.getKey().matches("[a-z]{2,3}(-[A-Za-z]{2,4})?")) {
                throw invalid("read_aloud.voices: mã ngôn ngữ không hợp lệ, ví dụ đúng: vi.");
            }
            if (!entry.getValue().isTextual() || !entry.getValue().asText().matches("[a-z]{2,3}-[A-Z]{2}-[A-Za-z0-9-]{2,60}")) {
                throw invalid("read_aloud.voices." + entry.getKey() + " phải là tên giọng Google, ví dụ vi-VN-Chirp3-HD-Despina.");
            }
        });
    }

    private static void topupPackages(JsonNode value) {
        if (!value.isArray() || value.isEmpty() || value.size() > 50) {
            throw invalid("topup.packages phải là danh sách 1 đến 50 số code.");
        }
        Set<Integer> seen = new java.util.HashSet<>();
        for (JsonNode item : value) {
            integer("topup.packages[]", item, 1, 10_000_000);
            if (!seen.add(item.intValue())) {
                throw invalid("topup.packages không được trùng mức nạp.");
            }
        }
    }

    /**
     * Gói AI Credit: 1 đến 10 gói {@code {credits, vnd}}, credits không trùng, vnd trong khoảng cổng thanh toán nhận (5.000 đến 500.000.000, như đơn nạp
     * credit của trung tâm). Giá chụp vào đơn lúc tạo nên đổi giá không đổi đơn cũ.
     */
    private static void aiPacks(JsonNode value) {
        if (!value.isArray() || value.isEmpty() || value.size() > 10) {
            throw invalid("ai.packs phải là danh sách 1 đến 10 gói.");
        }
        Set<Integer> seen = new HashSet<>();
        for (JsonNode pack : value) {
            // usd_cents (giá PayPal ở nước ngoài) tuỳ chọn: gói không có thì chưa bán ở nước ngoài.
            object("ai.packs[]", pack, pack.has("usd_cents") ? Set.of("credits", "vnd", "usd_cents") : Set.of("credits", "vnd"));
            integer("ai.packs[].credits", pack.get("credits"), 1, 1_000_000);
            integer("ai.packs[].vnd", pack.get("vnd"), 5_000, 500_000_000);
            if (pack.has("usd_cents")) {
                integer("ai.packs[].usd_cents", pack.get("usd_cents"), 50, 10_000_000);
            }
            if (!seen.add(pack.get("credits").intValue())) {
                throw invalid("ai.packs không được trùng số Kim cương.");
            }
        }
    }

    /**
     * Điểm hạng theo hạng trong trận: đối tượng {"2": [...], "3": [...], "4": [...]}, mỗi mảng đúng bằng số người chơi, mỗi số từ -1.000 đến 1.000 và KHÔNG tăng
     * (hạng tốt hơn không được ít điểm hơn hạng kém: nếu không thua mà lại lên hạng). Thiếu một cỡ trận thì trận cỡ đó không tính được điểm.
     */
    private static void arenaRatingDeltas(JsonNode value) {
        object("arena.rating_deltas", value, Set.of("2", "3", "4"));
        for (String size : List.of("2", "3", "4")) {
            JsonNode deltas = value.get(size);
            int players = Integer.parseInt(size);
            if (deltas == null || !deltas.isArray() || deltas.size() != players) {
                throw invalid("arena.rating_deltas[" + size + "] phải là danh sách đúng " + players + " số.");
            }
            long previous = Long.MAX_VALUE;
            for (JsonNode delta : deltas) {
                integer("arena.rating_deltas[" + size + "][]", delta, -1_000, 1_000);
                if (delta.longValue() > previous) {
                    throw invalid("arena.rating_deltas[" + size + "] không được tăng dần: hạng tốt hơn không được ít điểm hơn.");
                }
                previous = delta.longValue();
            }
        }
    }

    /** Mốc nhắc hết hạn: 1 đến 4 số ngày (1 đến 90), nghiêm ngặt giảm dần, để job chia khoảng thời gian không chồng nhau. */
    private static void reminderDays(JsonNode value) {
        if (!value.isArray() || value.isEmpty() || value.size() > 4) {
            throw invalid("enrollment.expiry_reminder_days phải là danh sách 1 đến 4 số ngày.");
        }
        int previous = Integer.MAX_VALUE;
        for (JsonNode item : value) {
            integer("enrollment.expiry_reminder_days[]", item, 1, 90);
            if (item.intValue() >= previous) {
                throw invalid("enrollment.expiry_reminder_days phải giảm dần, không trùng.");
            }
            previous = item.intValue();
        }
    }

    private static void minTopup(JsonNode value) {
        object("min_topup", value, Set.of("period", "credits", "grace_days"));
        JsonNode period = value.get("period");
        if (!period.isTextual() || !Set.of("MONTH", "YEAR").contains(period.asText())) {
            throw invalid("min_topup.period phải là MONTH hoặc YEAR.");
        }
        integer("min_topup.credits", value.get("credits"), 0, 10_000_000);
        integer("min_topup.grace_days", value.get("grace_days"), 0, 365);
    }

    private static void creditCost(JsonNode value) {
        object("code.credit_cost", value, CREDIT_SOURCES);
        for (String source : CREDIT_SOURCES) {
            JsonNode perMonths = value.get(source);
            object("code.credit_cost." + source, perMonths, CREDIT_MONTHS);
            for (String months : CREDIT_MONTHS) {
                integer("code.credit_cost." + source + "." + months, perMonths.get(months), 0, 1_000);
            }
        }
    }

    /** Object có đúng các trường này: thiếu hoặc thừa đều sai (thừa thường là gõ nhầm tên). */
    private static void object(String name, JsonNode value, Set<String> fields) {
        if (value == null || !value.isObject()) {
            throw invalid(name + " phải là object.");
        }
        Set<String> actual = new HashSet<>();
        Iterator<String> names = value.fieldNames();
        while (names.hasNext()) {
            actual.add(names.next());
        }
        if (!actual.equals(fields)) {
            throw invalid(name + " phải có đúng các trường: " + String.join(", ", new java.util.TreeSet<>(fields)) + ".");
        }
    }

    private static void integer(String name, JsonNode value, long min, long max) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()
                || value.longValue() < min || value.longValue() > max) {
            throw invalid(name + " phải là số nguyên từ " + min + " đến " + max + ".");
        }
    }

    /** Mã múi giờ IANA có thật (V114: "ngày" của trần lượt AI chung mọi trung tâm). */
    private static void zoneId(String name, JsonNode value) {
        if (value == null || !value.isTextual()) {
            throw invalid(name + " phải là mã múi giờ, ví dụ Asia/Ho_Chi_Minh.");
        }
        try {
            java.time.ZoneId.of(value.textValue());
        } catch (java.time.DateTimeException e) {
            throw invalid(name + " không phải múi giờ hợp lệ.");
        }
    }

    /** Chuỗi trống hoặc một địa chỉ email ASCII: giá trị đi vào header thư. */
    private static void optionalEmail(String name, JsonNode value) {
        if (value == null || !value.isTextual() || value.textValue().length() > 254
                || !value.textValue().matches("|[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")) {
            throw invalid(name + " phải là một địa chỉ email, hoặc để trống.");
        }
    }

    private static void bool(String name, JsonNode value) {
        if (value == null || !value.isBoolean()) {
            throw invalid(name + " phải là true hoặc false.");
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "SETTING_INVALID", message);
    }
}
