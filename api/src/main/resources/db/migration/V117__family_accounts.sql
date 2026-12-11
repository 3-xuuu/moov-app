-- Tài khoản gia đình (Nhóm 12, lát F): MỘT email phụ huynh có nhiều hồ sơ con. Mỗi con vẫn là một dòng `students` (tiến độ, XP, khoá học, thiết bị, Kim cương
-- đều theo student_id nên mọi code cũ không đổi); gia đình chỉ gom các hồ sơ lại sau một email đăng nhập.
--   family_accounts: email đăng nhập (mã hoá, blind index CÙNG ngữ cảnh với students.email nên tra cứu dùng chung) và hồ sơ "chủ" (owner_student_id): PIN phụ huynh của cả
--     nhà lưu ở dòng PIN của hồ sơ chủ (student_parent_pins), nên PIN cũ của tài khoản cũ trở thành PIN của gia đình mà không phải đặt lại.
--   students.family_id, display_name_enc, avatar: hồ sơ con thêm sau KHÔNG có email hay SĐT riêng, nên ck_students_contact nới cho dòng có family_id. Tên con mã hoá AES-GCM,
--     chỉ trả cho chính gia đình, không bao giờ cho giáo viên (họ chỉ thấy biệt danh như trước).
--   family_sessions: phiên gia đình (cookie moov_fs): sau OTP, chọn hồ sơ con được; verified_at là lúc nhập OTP, trong `family.pick_without_pin_minutes` phút đổi con không
--     cần PIN, sau đó phải nhập PIN. Token mờ, DB chỉ giữ SHA-256.
--     pin_failures: số lần nhập sai PIN qua phiên này; đủ `parent.pin_lock_failures` thì phiên bị thu hồi (cookie cũ bị đánh cắp không đốt được ngân sách PIN của cả nhà).
-- students.email_* của hồ sơ đầu tiên GIỮ nguyên (thư báo cáo, nhắc hết hạn... vẫn đọc ở đó; hồ sơ con khác dùng email của gia đình). Chưa xoá cột: dọn ở lần phát hành sau.
-- OTP gắn tài khoản có sẵn vào gia đình (F5): mục đích mới của otp_challenges.
ALTER TABLE otp_challenges DROP CONSTRAINT ck_otp_challenges_purpose;
ALTER TABLE otp_challenges ADD CONSTRAINT ck_otp_challenges_purpose CHECK (purpose IN ('LOGIN', 'PARENT_PIN', 'FAMILY_ATTACH'));

CREATE TABLE family_accounts (
    id               uuid         NOT NULL DEFAULT gen_random_uuid(),
    email_enc        bytea        NOT NULL,
    email_idx        varchar(64)  NOT NULL,
    locale           varchar(5)   NOT NULL DEFAULT 'vi',
    owner_student_id uuid,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_family_accounts PRIMARY KEY (id),
    CONSTRAINT ux_family_accounts_email UNIQUE (email_idx),
    CONSTRAINT fk_family_accounts_owner FOREIGN KEY (owner_student_id) REFERENCES students(id),
    CONSTRAINT ck_family_accounts_locale CHECK (locale IN ('vi', 'en'))
);
COMMENT ON TABLE family_accounts IS 'Email đăng nhập của phụ huynh; các hồ sơ con là students.family_id. owner_student_id: hồ sơ giữ PIN phụ huynh chung của cả nhà.';

ALTER TABLE students ADD COLUMN family_id uuid;
ALTER TABLE students ADD COLUMN display_name_enc bytea;
ALTER TABLE students ADD COLUMN avatar varchar(24);
ALTER TABLE students ADD CONSTRAINT fk_students_family FOREIGN KEY (family_id) REFERENCES family_accounts(id);
CREATE INDEX ix_students_family ON students (family_id) WHERE family_id IS NOT NULL;
ALTER TABLE students DROP CONSTRAINT ck_students_contact;
ALTER TABLE students ADD CONSTRAINT ck_students_contact CHECK (phone_idx IS NOT NULL OR email_idx IS NOT NULL OR family_id IS NOT NULL);

CREATE TABLE family_sessions (
    id          uuid         NOT NULL DEFAULT gen_random_uuid(),
    family_id   uuid         NOT NULL,
    token_hash  varchar(64)  NOT NULL,
    verified_at timestamptz  NOT NULL DEFAULT now(),
    pin_failures integer     NOT NULL DEFAULT 0,
    expires_at  timestamptz  NOT NULL,
    revoked_at  timestamptz,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_family_sessions PRIMARY KEY (id),
    CONSTRAINT fk_family_sessions_family FOREIGN KEY (family_id) REFERENCES family_accounts(id),
    CONSTRAINT ux_family_sessions_token UNIQUE (token_hash)
);
CREATE INDEX ix_family_sessions_family ON family_sessions (family_id) WHERE revoked_at IS NULL;
CREATE INDEX ix_family_sessions_expires ON family_sessions (expires_at);
COMMENT ON TABLE family_sessions IS 'Phiên gia đình (cookie moov_fs): cho chọn và đổi hồ sơ con. verified_at là lúc nhập OTP; quá family.pick_without_pin_minutes thì đổi con phải nhập PIN.';

-- Mỗi tài khoản cũ có email thành một gia đình một con (hồ sơ chủ). Cùng bytes email và blind index, cùng ngữ cảnh mã hoá.
INSERT INTO family_accounts (email_enc, email_idx, locale, owner_student_id)
SELECT email_enc, email_idx, locale, id FROM students WHERE email_idx IS NOT NULL;
UPDATE students s SET family_id = f.id FROM family_accounts f WHERE f.email_idx = s.email_idx;

INSERT INTO platform_settings (key, value) VALUES
    ('family.max_children', '5'),
    ('family.pick_without_pin_minutes', '10'),
    ('family.session_days', '30');
