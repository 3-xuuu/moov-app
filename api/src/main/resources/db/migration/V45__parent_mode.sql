-- V45: chế độ phụ huynh (plan GĐ2 mục 4, lát B16, Figma V4-01a đến V4-05). Module student (PIN, phiên, cài đặt), learning (cờ ẩn xếp hạng),
-- family (báo cáo tuần).

-- ─── OTP có mục đích ───────────────────────────────────────────────────────────────────────
-- LOGIN: OTP đăng nhập của con; PARENT_PIN: OTP đặt hoặc đặt lại PIN phụ huynh (gửi tới email tài khoản). OtpService lọc theo mục đích khi
-- kiểm tra, và đếm hạn mức riêng từng mục đích: đặt lại PIN không ăn hạn mức đăng nhập của con, và mã đăng nhập không dùng được để đặt PIN.
ALTER TABLE otp_challenges ADD COLUMN purpose varchar(16) DEFAULT 'LOGIN' NOT NULL;
ALTER TABLE otp_challenges ADD CONSTRAINT ck_otp_challenges_purpose CHECK (purpose IN ('LOGIN', 'PARENT_PIN'));

-- ─── PIN phụ huynh ─────────────────────────────────────────────────────────────────────────
-- Mỗi tài khoản học sinh một PIN 4 số (dùng cho mọi trung tâm). Chỉ lưu HMAC có khoá của server (PiiCipher), KHÔNG dùng bcrypt trơn: PIN
-- chỉ có 10^4 giá trị nên lộ DB là dò ra ngay; HMAC với khoá nằm ngoài DB (MOOV_PII_KEY) thì lộ DB một mình chưa đủ.
--   failed_streak  số lần sai liên tiếp từ lần khoá hay lần đúng gần nhất; đủ parent.pin_lock_failures thì khoá locked_until phút
--   day_fails      số lần sai trong ngày day_fails_on (giờ Việt Nam); quá parent.pin_max_failures thì reset_required: chỉ OTP mới mở lại
-- Mọi bộ đếm đổi bằng MỘT câu UPDATE có điều kiện (ParentPinService), nên thử song song không lọt giới hạn; lượt thứ parent.pin_lock_failures đặt luôn
-- locked_until trong chính câu đếm, nên không có trạng thái hết lượt mà chưa khoá.
CREATE TABLE student_parent_pins (
    student_id      uuid        NOT NULL,
    pin_hash        varchar(64) NOT NULL,
    failed_streak   integer     DEFAULT 0 NOT NULL,
    locked_until    timestamptz,
    day_fails       integer     DEFAULT 0 NOT NULL,
    day_fails_on    date,
    reset_required  boolean     DEFAULT false NOT NULL,
    created_at      timestamptz DEFAULT now() NOT NULL,
    updated_at      timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_parent_pins PRIMARY KEY (student_id),
    CONSTRAINT fk_student_parent_pins_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_student_parent_pins_counts CHECK (failed_streak >= 0 AND day_fails >= 0)
);

-- ─── Phiên chế độ phụ huynh ────────────────────────────────────────────────────────────────
-- Mở khoá bằng PIN tạo một dòng ở đây và cookie moov_pm (HttpOnly, path /api/student/parent, chứa token ngẫu nhiên; DB chỉ lưu SHA-256).
-- Phiên gắn với học sinh VÀ máy (device_uid của cookie moov_dv). Để ở DB vì JWT học sinh không có id phiên nên không thu hồi được; cookie ký
-- sẵn cũng vậy. Đổi PIN hay bấm Khoá thì revoked_at: mọi phiên của em chết ngay.
CREATE TABLE parent_mode_sessions (
    id          uuid        DEFAULT gen_random_uuid() NOT NULL,
    student_id  uuid        NOT NULL,
    device_uid  uuid        NOT NULL,
    token_hash  varchar(64) NOT NULL,
    expires_at  timestamptz NOT NULL,
    revoked_at  timestamptz,
    created_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_parent_mode_sessions PRIMARY KEY (id),
    CONSTRAINT fk_parent_mode_sessions_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ux_parent_mode_sessions_token UNIQUE (token_hash)
);

CREATE INDEX ix_parent_mode_sessions_student ON parent_mode_sessions (student_id) WHERE revoked_at IS NULL;
CREATE INDEX ix_parent_mode_sessions_expires ON parent_mode_sessions (expires_at);

-- ─── Cài đặt của phụ huynh ─────────────────────────────────────────────────────────────────
-- Theo học sinh, áp cho mọi trung tâm. Chưa có dòng nghĩa là mặc định (không giới hạn, cho dùng AI, không báo cáo tuần): chỉ tạo dòng khi
-- phụ huynh đổi một cài đặt, nên học sinh không dùng chế độ phụ huynh không tốn dòng nào.
--   daily_limit_minutes  giới hạn phút học mỗi ngày (null: không giới hạn); chặn MỞ bài học và BẮT ĐẦU thi, không chặn nộp bài
--   curfew_from          giờ ngừng học (giờ trung tâm), tới parent.curfew_until_hour sáng hôm sau; null: không có
--   ai_enabled           cho con dùng trợ lý AI (B18)
--   weekly_report        gửi báo cáo tuần qua email tài khoản vào tối Chủ nhật (mặc định TẮT: email là của gia đình, bật là phụ huynh chủ động chọn)
-- "Ẩn khỏi bảng xếp hạng" không nằm đây mà là cờ theo trung tâm student_stats.leaderboard_hidden (bên dưới).
CREATE TABLE student_parent_settings (
    student_id           uuid        NOT NULL,
    daily_limit_minutes  integer,
    curfew_from          time,
    ai_enabled           boolean     DEFAULT true NOT NULL,
    weekly_report        boolean     DEFAULT false NOT NULL,
    updated_at           timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_parent_settings PRIMARY KEY (student_id),
    CONSTRAINT fk_student_parent_settings_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_student_parent_settings_limit CHECK (daily_limit_minutes IS NULL OR daily_limit_minutes BETWEEN 10 AND 720)
);

-- ─── Ẩn khỏi bảng xếp hạng ─────────────────────────────────────────────────────────────────
-- Theo trung tâm (bảng xếp hạng là của từng trung tâm). Em bị ẩn vẫn thấy bảng và thấy chính mình trong đó; người khác không thấy em, và hạng của
-- người khác tính như không có em. Cũng không được trao huy hiệu top tuần hay báo lên hạng.
ALTER TABLE student_stats ADD COLUMN leaderboard_hidden boolean DEFAULT false NOT NULL;

-- ─── Báo cáo tuần ──────────────────────────────────────────────────────────────────────────
-- Đã gửi báo cáo tuần nào cho (học sinh, trung tâm): câu CHIẾM của job WeeklyReportJob, cùng transaction với việc xếp email vào hàng đợi.
CREATE TABLE parent_weekly_reports (
    student_id uuid        NOT NULL,
    center_id  uuid        NOT NULL,
    week_start date        NOT NULL,
    sent_at    timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_parent_weekly_reports PRIMARY KEY (student_id, center_id, week_start),
    CONSTRAINT fk_parent_weekly_reports_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_parent_weekly_reports_center FOREIGN KEY (center_id) REFERENCES centers(id)
);

CREATE INDEX ix_parent_weekly_reports_week ON parent_weekly_reports (week_start);

-- ─── Setting ───────────────────────────────────────────────────────────────────────────────
-- Sai liên tiếp chừng này lần thì khoá PIN parent.pin_lock_minutes phút.
INSERT INTO platform_settings (key, value) VALUES ('parent.pin_lock_failures', '5');
INSERT INTO platform_settings (key, value) VALUES ('parent.pin_lock_minutes', '15');
-- Sai quá chừng này lần trong một ngày thì phải đặt lại PIN bằng OTP.
INSERT INTO platform_settings (key, value) VALUES ('parent.pin_max_failures', '15');
-- Phiên chế độ phụ huynh sống bao nhiêu phút kể từ lúc mở khoá.
INSERT INTO platform_settings (key, value) VALUES ('parent.session_minutes', '15');
-- Giờ ngừng học kéo dài tới mấy giờ sáng hôm sau (giờ trung tâm).
INSERT INTO platform_settings (key, value) VALUES ('parent.curfew_until_hour', '5');
-- Gửi báo cáo tuần vào mấy giờ tối Chủ nhật (giờ trung tâm).
INSERT INTO platform_settings (key, value) VALUES ('parent.weekly_report_hour', '19');
