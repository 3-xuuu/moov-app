-- Chính sách bảo mật riêng của trung tâm cho học sinh: trung tâm là bên kiểm soát dữ liệu học sinh, nên được đặt văn bản của chính mình (một link https HOẶC chữ thuần),
-- hiện ở ô đồng ý lúc học sinh kích hoạt mã. Cả hai trống thì app dùng chính sách của Moov App.
ALTER TABLE centers
    ADD COLUMN privacy_policy_url        varchar(500),
    ADD COLUMN privacy_policy_text       varchar(20000),
    ADD COLUMN privacy_policy_updated_at timestamptz,
    ADD CONSTRAINT ck_centers_privacy_policy CHECK (privacy_policy_url IS NULL OR privacy_policy_text IS NULL);
