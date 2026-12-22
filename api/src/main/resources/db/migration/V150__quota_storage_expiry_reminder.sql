-- Email nhắc chủ trung tâm gói dung lượng (V148) sắp hết hạn (chủ dự án yêu cầu 22/12). Gói không tự gia hạn, hết hạn mà đang vượt trần thì không tải thêm file được.
-- Mốc nhắc gần nhất (số ngày trước hạn) đã xử lý của gói; NULL là chưa nhắc. Mốc chỉ giảm dần nên mỗi mốc nhắc một lần, và đổi setting về sau không nhắc lại mốc xa hơn.
ALTER TABLE quota_purchases ADD COLUMN expiry_reminded_days integer;
ALTER TABLE quota_purchases ADD CONSTRAINT ck_quota_purchases_expiry_reminded CHECK (expiry_reminded_days IS NULL OR (kind = 'STORAGE' AND expiry_reminded_days > 0));

INSERT INTO platform_settings (key, value) VALUES
    ('quota.storage_reminder_first_days', '30'),
    ('quota.storage_reminder_last_days', '7');
