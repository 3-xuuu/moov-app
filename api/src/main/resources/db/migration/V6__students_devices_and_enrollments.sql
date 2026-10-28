-- V6: học sinh, OTP, thiết bị, kích hoạt mã (plan mục 4.5, 4.6, 4.7).

-- ─── Học sinh (module student) ─────────────────────────────────────────────────────────────
-- Một tài khoản dùng chung cho mọi trung tâm (Câu 19). Đăng nhập bằng SĐT hoặc email (Câu 16, 17), tài khoản tạo ra
-- ở lần xác minh OTP đầu tiên.
-- SĐT và email là dữ liệu của trẻ em: lưu mã hoá AES-GCM (*_enc) và tra cứu bằng blind index (*_idx, HMAC-SHA256 của giá
-- trị đã chuẩn hoá), không bao giờ lưu bản rõ (AGENTS.md, quy tắc 7). Khoá nằm ngoài DB (MOOV_PII_KEY).
-- active_device_id: máy đang học, chỉ một máy tại một thời điểm (mục 4.6). FK thêm sau khi có bảng devices.
CREATE TABLE students (
    id               uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    phone_enc        bytea,
    phone_idx        varchar(64),
    email_enc        bytea,
    email_idx        varchar(64),
    locale           varchar(5)   DEFAULT 'vi' NOT NULL,
    active_device_id uuid,
    disabled_at      timestamptz,
    created_at       timestamptz  DEFAULT now() NOT NULL,
    updated_at       timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT ux_students_phone UNIQUE (phone_idx),
    CONSTRAINT ux_students_email UNIQUE (email_idx),
    CONSTRAINT ck_students_phone CHECK ((phone_idx IS NULL) = (phone_enc IS NULL)),
    CONSTRAINT ck_students_email CHECK ((email_idx IS NULL) = (email_enc IS NULL)),
    CONSTRAINT ck_students_contact CHECK (phone_idx IS NOT NULL OR email_idx IS NOT NULL),
    CONSTRAINT ck_students_locale CHECK (locale IN ('vi', 'en'))
);

-- Hồ sơ của học sinh ở từng trung tâm. Lần đầu vào một trung tâm (kích hoạt mã) học sinh tick đồng ý Điều khoản và Chính
-- sách bảo mật: lưu phiên bản đã đồng ý (Câu 24–26). Biệt danh cho bảng xếp hạng thêm ở tuần 6.
CREATE TABLE student_center_profiles (
    student_id        uuid        NOT NULL,
    center_id         uuid        NOT NULL,
    terms_version     varchar(32) NOT NULL,
    terms_accepted_at timestamptz NOT NULL,
    created_at        timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_center_profiles PRIMARY KEY (student_id, center_id),
    CONSTRAINT fk_student_center_profiles_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_student_center_profiles_center FOREIGN KEY (center_id) REFERENCES centers(id)
);

CREATE INDEX ix_student_center_profiles_center ON student_center_profiles (center_id);

-- ─── Thiết bị (Câu 18) ─────────────────────────────────────────────────────────────────────
-- device_uid do API sinh và đặt trong cookie HttpOnly (mục 4.6), mỗi trình duyệt một uid. Xoá máy là xoá mềm (removed_at)
-- để còn đếm số lần tự xoá trong 12 tháng. first_learned_at: lúc máy làm bài đầu tiên; máy chưa học bài nào thì xoá không
-- tốn lượt (mục 2, điểm 12). removed_by = CENTER cho "Reset thiết bị" của trung tâm (tuần 7).
CREATE TABLE devices (
    id               uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    student_id       uuid         NOT NULL,
    device_uid       uuid         NOT NULL,
    label            varchar(120),
    first_learned_at timestamptz,
    last_seen_at     timestamptz  DEFAULT now() NOT NULL,
    removed_at       timestamptz,
    removed_by       varchar(16),
    created_at       timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_devices_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_devices_removed CHECK ((removed_at IS NULL) = (removed_by IS NULL)),
    CONSTRAINT ck_devices_removed_by CHECK (removed_by IS NULL OR removed_by IN ('STUDENT', 'CENTER'))
);

-- Một trình duyệt chỉ một dòng còn hiệu lực cho mỗi học sinh; máy đã xoá đăng ký lại thì có dòng mới.
CREATE UNIQUE INDEX ux_devices_active_uid ON devices (student_id, device_uid) WHERE removed_at IS NULL;
CREATE INDEX ix_devices_student ON devices (student_id, created_at);

ALTER TABLE students ADD CONSTRAINT fk_students_active_device FOREIGN KEY (active_device_id) REFERENCES devices(id);

-- ─── OTP (mục 4.5) ─────────────────────────────────────────────────────────────────────────
-- Gắn với blind index của SĐT hoặc email, không gắn student_id: tài khoản chỉ được tạo khi OTP đúng.
-- code_hash là HMAC-SHA256(khoá riêng, id lượt || mã): mã 6 số chỉ có 10^6 giá trị nên SHA-256 trần dò ra ngay nếu DB lộ.
-- Hết hạn sau 5 phút, sai tối đa 5 lần (attempts), mỗi lượt dùng một lần (consumed_at).
CREATE TABLE otp_challenges (
    id          uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    channel     varchar(8)  NOT NULL,
    target_idx  varchar(64) NOT NULL,
    code_hash   varchar(64) NOT NULL,
    attempts    integer     DEFAULT 0 NOT NULL,
    expires_at  timestamptz NOT NULL,
    consumed_at timestamptz,
    created_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT ck_otp_challenges_channel CHECK (channel IN ('PHONE', 'EMAIL'))
);

CREATE INDEX ix_otp_challenges_target ON otp_challenges (target_idx, created_at DESC);
CREATE INDEX ix_otp_challenges_created ON otp_challenges (created_at);

-- ─── Phiên đăng nhập của học sinh ──────────────────────────────────────────────────────────
-- Cùng cơ chế với refresh_tokens của nhân sự (V2): hash SHA-256, xoay vòng theo family, dùng lại token cũ thì thu hồi cả family.
CREATE TABLE student_refresh_tokens (
    id         uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    student_id uuid        NOT NULL,
    family_id  uuid        NOT NULL,
    token_hash varchar(64) NOT NULL,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    revoked_at timestamptz,
    created_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT fk_student_refresh_tokens_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ux_student_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX ix_student_refresh_tokens_family ON student_refresh_tokens (family_id);
CREATE INDEX ix_student_refresh_tokens_student ON student_refresh_tokens (student_id);

-- ─── Quyền học (module code) ───────────────────────────────────────────────────────────────
-- Một dòng cho mỗi (học sinh, trung tâm, khoá). Gia hạn bằng mã mới cùng khoá thì cộng thêm vào access_end, không tạo dòng
-- mới nên tiến độ cũ giữ nguyên (Câu 11, mục 4.7).
CREATE TABLE enrollments (
    id           uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    student_id   uuid        NOT NULL,
    center_id    uuid        NOT NULL,
    course_id    uuid        NOT NULL,
    access_start timestamptz NOT NULL,
    access_end   timestamptz NOT NULL,
    created_at   timestamptz DEFAULT now() NOT NULL,
    updated_at   timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT fk_enrollments_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_enrollments_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_enrollments_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT ux_enrollments_student_center_course UNIQUE (student_id, center_id, course_id),
    CONSTRAINT ck_enrollments_range CHECK (access_end > access_start)
);

CREATE INDEX ix_enrollments_center ON enrollments (center_id, access_end);

-- Mã đã kích hoạt nhớ ai kích hoạt (báo cáo, hỗ trợ phụ huynh). V5 chưa lên main nên thêm cột ở đây cho gọn.
ALTER TABLE activation_codes ADD COLUMN activated_by uuid;
ALTER TABLE activation_codes ADD CONSTRAINT fk_activation_codes_activated_by FOREIGN KEY (activated_by) REFERENCES students(id);
CREATE INDEX ix_activation_codes_student ON activation_codes (activated_by) WHERE activated_by IS NOT NULL;
