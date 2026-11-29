-- V70 (B26): web push cho học sinh (plan GĐ3 mục 4.4).
--
-- push_subscriptions: một dòng cho mỗi TRÌNH DUYỆT đã bật thông báo. Khoá tự nhiên là endpoint của dịch vụ đẩy (mỗi trình duyệt một endpoint), nên không cần device_uid
--   như plan: endpoint_hash (HMAC của endpoint, PiiCipher.blindIndex) là duy nhất toàn hệ thống. Cùng endpoint đăng ký bởi em khác (máy dùng chung trong nhà) thì dòng
--   CHUYỂN sang em mới, để thông báo của em trước không bao giờ tới em sau. Endpoint, p256dh và auth là bí mật của đăng ký (ai có chúng gửi được thông báo tới máy
--   đó), nên lưu mã hoá bằng PiiCipher (AES-GCM), không để rõ trong DB hay log.
-- push_outbox: mỗi thông báo cần đẩy là một dòng, như email_outbox (nhận việc bằng FOR UPDATE SKIP LOCKED, thử lại theo cấp số nhân). Dòng được ghi trong CÙNG transaction
--   với thông báo trong app, còn việc gọi dịch vụ đẩy nằm ngoài transaction (worker). Xoá đăng ký thì xoá luôn các dòng chờ (ON DELETE CASCADE).
CREATE TABLE push_subscriptions (
    id            uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id     uuid        NOT NULL,
    student_id    uuid        NOT NULL,
    endpoint_enc  bytea       NOT NULL,
    endpoint_hash varchar(64) NOT NULL,
    p256dh_enc    bytea       NOT NULL,
    auth_enc      bytea       NOT NULL,
    created_at    timestamptz DEFAULT now() NOT NULL,
    updated_at    timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT ux_push_subscriptions_endpoint UNIQUE (endpoint_hash),
    CONSTRAINT fk_push_subscriptions_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT fk_push_subscriptions_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE
);

CREATE INDEX ix_push_subscriptions_student ON push_subscriptions (student_id, center_id);

CREATE TABLE push_outbox (
    id              uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    subscription_id uuid        NOT NULL,
    student_id      uuid        NOT NULL,
    kind            varchar(32) NOT NULL,
    params          jsonb       DEFAULT '{}' NOT NULL,
    status          varchar(16) DEFAULT 'PENDING' NOT NULL,
    attempts        integer     DEFAULT 0 NOT NULL,
    next_attempt_at timestamptz DEFAULT now() NOT NULL,
    locked_until    timestamptz,
    last_error      text,
    created_at      timestamptz DEFAULT now() NOT NULL,
    sent_at         timestamptz,
    CONSTRAINT fk_push_outbox_subscription FOREIGN KEY (subscription_id) REFERENCES push_subscriptions(id) ON DELETE CASCADE,
    CONSTRAINT ck_push_outbox_status CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'FAILED'))
);

-- student_id: em nhận lúc xếp hàng. Trước khi gửi, worker kiểm đăng ký vẫn của em này (máy dùng chung có thể chuyển đăng ký sang em khác giữa lúc nhận việc và lúc gửi).
-- Worker chỉ quét dòng chưa xong; bộ dọn xoá dòng đã xong theo created_at.
CREATE INDEX ix_push_outbox_due ON push_outbox (next_attempt_at) WHERE status IN ('PENDING', 'SENDING');
CREATE INDEX ix_push_outbox_created ON push_outbox (created_at);
