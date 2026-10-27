-- V3: đăng ký trung tâm, đặt/quên mật khẩu, giới hạn tần suất (plan mục 4.5, 4.11).

-- ─── Token dùng một lần cho nhân sự ────────────────────────────────────────────────────────
-- SET_PASSWORD: link trong email chào mừng (đặt mật khẩu lần đầu, đồng thời xác minh email).
-- RESET_PASSWORD: link quên mật khẩu. Chỉ lưu hash SHA-256 của token. Dùng được một lần (used_at).
-- Mời giáo viên (INVITE, cần center_id) thêm ở migration của phần mời giáo viên.
CREATE TABLE staff_tokens (
    id            uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    staff_user_id uuid        NOT NULL,
    purpose       varchar(16) NOT NULL,
    token_hash    varchar(64) NOT NULL,
    expires_at    timestamptz NOT NULL,
    used_at       timestamptz,
    created_at    timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT fk_staff_tokens_staff FOREIGN KEY (staff_user_id) REFERENCES staff_users(id),
    CONSTRAINT ux_staff_tokens_hash UNIQUE (token_hash),
    CONSTRAINT ck_staff_tokens_purpose CHECK (purpose IN ('SET_PASSWORD', 'RESET_PASSWORD'))
);

CREATE INDEX ix_staff_tokens_staff ON staff_tokens (staff_user_id);

-- ─── Giới hạn tần suất ─────────────────────────────────────────────────────────────────────
-- Đếm theo cửa sổ cố định, một dòng cho mỗi khoá. limit_key chứa hash, không chứa email hay IP gốc.
-- Nằm trong DB (không phải RAM) để chạy 2 instance api vẫn đếm chung (AGENTS.md, mục Hiệu năng).
CREATE TABLE rate_limits (
    limit_key    varchar(200) PRIMARY KEY,
    hits         integer      NOT NULL,
    window_start timestamptz  NOT NULL
);

-- Job dọn dòng cũ quét theo cột này.
CREATE INDEX ix_rate_limits_window ON rate_limits (window_start);
