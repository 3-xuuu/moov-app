-- Các hạn mức trước đây nằm cứng trong code, nay đọc từ platform_settings để Moov admin chỉnh được (AGENTS.md quy tắc 8).
-- Giá trị mặc định đúng bằng số đang chạy, nên deploy bản này không đổi hành vi.
INSERT INTO platform_settings (key, value) VALUES
    -- Đăng nhập nhân sự: cửa sổ đếm 15 phút cho hai bộ đếm đầu.
    ('auth.login_per_email', '10'),
    ('auth.login_per_ip', '60'),
    ('auth.login_window_minutes', '15'),
    ('auth.forgot_per_ip_per_hour', '20'),
    ('auth.forgot_per_email_per_hour', '3'),
    ('auth.set_password_per_ip_per_hour', '30'),
    ('auth.accept_invite_per_ip_per_hour', '30'),
    -- Đăng ký trung tâm và mời giáo viên.
    ('center.register_per_ip_per_hour', '5'),
    ('center.register_per_email_per_day', '3'),
    ('center.invites_per_center_per_hour', '20'),
    ('center.invites_per_recipient_per_day', '3'),
    -- Kích hoạt mã: số lần đoán sai tối đa trong cửa sổ, theo từng học sinh và theo IP.
    ('code.activation_max_failures', '5'),
    ('code.activation_failure_window_minutes', '15'),
    ('code.exports_per_center_per_hour', '30'),
    -- Xưởng App của học sinh.
    ('workshop.app_saves_per_minute', '90'),
    ('workshop.preview_codes_per_hour', '20'),
    ('workshop.preview_opens_per_10_minutes', '30'),
    ('learning.big_answers_per_hour', '60'),
    ('gamification.nickname_changes_per_hour', '20');
