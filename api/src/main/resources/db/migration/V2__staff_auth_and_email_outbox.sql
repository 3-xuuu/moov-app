-- V2: đăng nhập nhân sự và hàng đợi email (plan mục 4.5, 4.10).

-- ─── Tài khoản chưa đặt mật khẩu ───────────────────────────────────────────────────────────
-- NULL = chưa đặt mật khẩu (giáo viên mới được mời, Moov admin đầu tiên). NULL thì không đăng nhập
-- bằng mật khẩu được, người đó phải qua link đặt mật khẩu.
ALTER TABLE staff_users ALTER COLUMN password_hash DROP NOT NULL;

-- ─── Refresh token ─────────────────────────────────────────────────────────────────────────
-- Chỉ lưu hash SHA-256 (token là 32 byte ngẫu nhiên nên không cần bcrypt). Mỗi lần refresh sinh token
-- mới cùng family_id, token cũ được đánh dấu used_at. Token đã dùng mà bị đưa lại (quá thời gian ân hạn)
-- nghĩa là bị lộ: thu hồi cả family.
CREATE TABLE refresh_tokens (
    id            uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    staff_user_id uuid        NOT NULL,
    family_id     uuid        NOT NULL,
    token_hash    varchar(64) NOT NULL,
    expires_at    timestamptz NOT NULL,
    used_at       timestamptz,
    revoked_at    timestamptz,
    created_at    timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT fk_refresh_tokens_staff FOREIGN KEY (staff_user_id) REFERENCES staff_users(id),
    CONSTRAINT ux_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX ix_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_staff ON refresh_tokens (staff_user_id);

-- ─── Hàng đợi email (outbox) ───────────────────────────────────────────────────────────────
-- Ghi dòng này trong cùng transaction với việc sinh ra email (tạo trung tâm, mời giáo viên...),
-- job gửi sau khi commit. Nhờ vậy không gọi SMTP trong transaction DB, và không mất email khi rollback.
-- SENDING + locked_until: job đã nhận dòng này; quá locked_until mà chưa SENT thì job khác nhận lại.
CREATE TABLE email_outbox (
    id              uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    to_email        varchar(254) NOT NULL,
    template        varchar(64)  NOT NULL,
    locale          varchar(5)   DEFAULT 'vi' NOT NULL,
    payload         jsonb        DEFAULT '{}' NOT NULL,
    status          varchar(16)  DEFAULT 'PENDING' NOT NULL,
    attempts        integer      DEFAULT 0 NOT NULL,
    next_attempt_at timestamptz  DEFAULT now() NOT NULL,
    locked_until    timestamptz,
    last_error      text,
    created_at      timestamptz  DEFAULT now() NOT NULL,
    sent_at         timestamptz,
    CONSTRAINT ck_email_outbox_status CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'FAILED'))
);

-- Job chỉ quét dòng chưa xong.
CREATE INDEX ix_email_outbox_due ON email_outbox (next_attempt_at) WHERE status IN ('PENDING', 'SENDING');
