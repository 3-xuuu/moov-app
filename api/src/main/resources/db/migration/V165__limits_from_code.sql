-- V165: các hạn mức còn viết cứng trong code chuyển thành setting, Moov admin đổi ở màn "Giới hạn và hạn mức" (chủ dự án yêu cầu 25/12).
-- Giá trị đúng bằng hằng số cũ nên không đổi hành vi.
INSERT INTO platform_settings (key, value) VALUES
    ('student.otp_minutes', '5'),
    ('student.otp_max_attempts', '5'),
    ('student.otp_resend_seconds', '60'),
    ('student.otp_per_email_per_day', '5'),
    ('student.otp_per_ip_per_day', '30'),
    ('student.otp_verify_per_ip_per_quarter_hour', '30'),
    ('auth.reset_link_hours', '24'),
    ('auth.invite_link_days', '7'),
    ('notification.push_browsers_per_student', '10'),
    ('parent.strong_percent', '70'),
    ('parent.insight_min_scored', '3'),
    ('workshop.preview_code_minutes', '10'),
    ('workshop.preview_active_codes', '5'),
    ('ai.pay_link_keep_days', '7'),
    ('arena.max_questions_per_topic', '5000'),
    ('arena.import_max_rows', '500'),
    ('leaderboard.top_size', '20'),
    ('payment.checkout_minutes', '15'),
    ('payment.ipn_log_keep_days', '180'),
    ('image.logo_max_bytes', '2097152'),
    ('image.cover_max_bytes', '4194304'),
    ('image.landing_max_bytes', '4194304'),
    ('image.certificate_max_bytes', '2097152'),
    ('image.world_max_bytes', '2097152'),
    ('image.world_room_max_bytes', '4194304'),
    ('image.world_sticker_max_bytes', '2097152'),
    ('image.world_tile_max_bytes', '5242880')
ON CONFLICT (key) DO NOTHING;

-- Tra từ: trước đây là 5 lần hạn mức AI chung mỗi IP. Tính từ giá trị đang dùng để không đổi hành vi, trần 100.000 như SettingValidator.
INSERT INTO platform_settings (key, value)
SELECT 'ai.lookup_ip_max_per_minute', to_jsonb(LEAST((value #>> '{}')::integer * 5, 100000)) FROM platform_settings WHERE key = 'ai.ip_max_per_minute'
ON CONFLICT (key) DO NOTHING;
