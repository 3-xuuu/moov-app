-- Đăng nhập cho bé không có email (Nhóm 19, docs/MOOV_APP_NHOM_19_DANG_NHAP_CHO_BE.md): tên đăng nhập và mật khẩu 6 số.
--   students.username_*: tên đăng nhập mã hoá AES-GCM và blind index như email (ngữ cảnh students.username), DUY NHẤT trên cả nền tảng vì tài khoản học sinh dùng chung mọi trung tâm.
--     Bé tự tạo bằng mã thẻ chưa có email, SĐT hay gia đình, nên ck_students_contact nới cho dòng có tên đăng nhập.
--   student_logins: mật khẩu tách khỏi students (hầu hết học sinh không có). Lưu HMAC có khoá của server, KHÔNG dùng BCrypt: mật khẩu chỉ có 10^6 khả năng, lộ DB mà băm không khoá là dò ra ngay.
--     password_set_at còn nằm trong khoá của bộ đếm sai: đặt mật khẩu mới là bộ đếm cũ hết hiệu lực.
--     created_center_id: trung tâm nơi bé TỰ tạo tài khoản, chỉ trung tâm đó được giáo viên đặt lại mật khẩu (khi bé chưa có email bố mẹ); trống nếu phụ huynh tạo.
ALTER TABLE students ADD COLUMN username_enc bytea;
ALTER TABLE students ADD COLUMN username_idx varchar(64);
ALTER TABLE students ADD CONSTRAINT ux_students_username UNIQUE (username_idx);
ALTER TABLE students ADD CONSTRAINT ck_students_username CHECK ((username_idx IS NULL) = (username_enc IS NULL));
ALTER TABLE students DROP CONSTRAINT ck_students_contact;
ALTER TABLE students ADD CONSTRAINT ck_students_contact CHECK (phone_idx IS NOT NULL OR email_idx IS NOT NULL OR family_id IS NOT NULL OR username_idx IS NOT NULL);

CREATE TABLE student_logins (
    student_id        uuid        NOT NULL,
    password_hash     varchar(64) NOT NULL,
    password_set_at   timestamptz NOT NULL DEFAULT now(),
    must_change       boolean     NOT NULL DEFAULT false,
    created_center_id uuid,
    CONSTRAINT pk_student_logins PRIMARY KEY (student_id),
    CONSTRAINT fk_student_logins_student_id FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_student_logins_created_center_id FOREIGN KEY (created_center_id) REFERENCES centers(id)
);
COMMENT ON TABLE student_logins IS 'Mật khẩu 6 số của bé đăng nhập bằng tên (HMAC có khoá). must_change: giáo viên vừa đặt lại. created_center_id: trung tâm nơi bé tự tạo tài khoản, chỉ nơi đó được đặt lại.';

-- OTP mới: CHILD_PASSWORD (quên mật khẩu, gắn đúng một bé) và PARENT_EMAIL (bé thêm email bố mẹ).
ALTER TABLE otp_challenges DROP CONSTRAINT ck_otp_challenges_purpose;
ALTER TABLE otp_challenges ADD CONSTRAINT ck_otp_challenges_purpose CHECK (purpose IN ('LOGIN', 'PARENT_PIN', 'FAMILY_ATTACH', 'CHILD_PASSWORD', 'PARENT_EMAIL'));

INSERT INTO platform_settings (key, value) VALUES
    ('child_login.max_failures', '5'),
    ('child_login.lock_minutes', '15'),
    ('child_login.max_failures_per_day', '15'),
    ('child_login.ip_failures_per_quarter_hour', '30'),
    ('child_login.signup_taken_per_ip_per_hour', '30'),
    ('child_login.center_resets_per_day', '3');
