-- V18: gửi mã kích hoạt cho phụ huynh qua email (plan mục 4.10, "Gửi mã cho phụ huynh"; lộ trình B7).
-- Chỉ ghi NHỚ việc đã gửi, không lưu email phụ huynh: đó là dữ liệu của gia đình học sinh, chỉ nằm trong email_outbox
-- (mã hoá phần mã, xoá sau khi gửi) và bị purge. Hai cột này đủ để giao diện hiện "đã gửi" và chặn bấm gửi dồn dập.
-- sent_at là lần gửi gần nhất (đặt bằng một câu UPDATE có điều kiện, xem CodeDeliveryService), sent_count để trung tâm
-- thấy mã nào bị gửi lại nhiều lần.
ALTER TABLE activation_codes ADD COLUMN sent_at timestamptz;
ALTER TABLE activation_codes ADD COLUMN sent_count integer DEFAULT 0 NOT NULL;
ALTER TABLE activation_codes ADD CONSTRAINT ck_activation_codes_sent CHECK ((sent_count > 0) = (sent_at IS NOT NULL));

-- Hạn mức gửi, đọc từ platform_settings (AGENTS.md, quy tắc 8). Ai cũng đăng ký được trung tâm nên chỗ này là đường
-- gửi email mang thương hiệu Moov tới địa chỉ tuỳ ý: cần hạn mức theo trung tâm và theo người nhận.
-- send_max_per_request: số email tối đa mỗi lần gọi (dán danh sách theo lô).
-- sends_per_hour: số email tối đa mỗi giờ của một trung tâm.
-- sends_per_recipient_per_day: số email tối đa mỗi ngày tới một địa chỉ (tính chung mọi trung tâm).
-- send_cooldown_seconds: một mã vừa gửi thì chờ ngần này giây mới gửi lại được (bấm đúp, mạng lỗi gửi lặp).
INSERT INTO platform_settings (key, value) VALUES
    ('code.send_max_per_request', '100'),
    ('code.sends_per_hour', '300'),
    ('code.sends_per_recipient_per_day', '5'),
    ('code.send_cooldown_seconds', '60');
