-- Parent Pulse (Nhóm 11, K7a): email RIÊNG của phụ huynh để gửi báo cáo theo sự kiện (xong một chặng, kết quả thử thách chặng, thi thử và thi chứng chỉ), theo ngôn ngữ của phụ huynh.
-- Khác email tài khoản học sinh (báo cáo tuần cũ gửi tới đó). Chỉ có khi phụ huynh TỰ nhập ở chế độ phụ huynh (PIN) và đồng ý nhận thư: consent_at là mốc đồng ý và cũng là mốc bắt đầu
-- (không gửi bù sự kiện trước đó). Email mã hoá AES-GCM như email học sinh; chỉ có chỉ mục mù để giới hạn số học sinh dùng chung một email.
CREATE TABLE student_parent_contacts (
    student_id    uuid         NOT NULL,
    email_cipher  bytea        NOT NULL,
    email_blind   varchar(64)  NOT NULL,
    locale        varchar(5)   NOT NULL,
    consent_at    timestamptz  DEFAULT now() NOT NULL,
    updated_at    timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_parent_contacts PRIMARY KEY (student_id),
    CONSTRAINT fk_student_parent_contacts_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT ck_student_parent_contacts_locale CHECK (locale IN ('vi', 'en'))
);
CREATE INDEX ix_student_parent_contacts_blind ON student_parent_contacts (email_blind);
COMMENT ON COLUMN student_parent_contacts.email_blind IS 'Chỉ mục mù (HMAC của server) của email: để giới hạn số học sinh trỏ về cùng một hộp thư (chống dùng Parent Pulse spam một địa chỉ), không tra ngược được.';
COMMENT ON TABLE student_parent_contacts IS 'Email của phụ huynh (mã hoá) và ngôn ngữ nhận thư Parent Pulse. Một dòng mỗi học sinh. Xoá dòng là rút sự đồng ý.';

-- Trạng thái quét của job Parent Pulse cho mỗi (học sinh, trung tâm): scanned_at là mốc sự kiện đã xét tới (chỉ nhích khi đã gửi hay không có gì để gửi, nên sự kiện bị hoãn vì giới hạn
-- một thư mỗi ngày dồn sang lượt sau), last_sent_at là lần gửi gần nhất. Dòng này cũng là khoá hàng của job: FOR UPDATE nên hai instance không gửi trùng.
CREATE TABLE parent_pulse_state (
    student_id    uuid         NOT NULL,
    center_id     uuid         NOT NULL,
    scanned_at    timestamptz  NOT NULL,
    last_sent_at  timestamptz,
    CONSTRAINT pk_parent_pulse_state PRIMARY KEY (student_id, center_id),
    CONSTRAINT fk_parent_pulse_state_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_parent_pulse_state_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE
);
COMMENT ON TABLE parent_pulse_state IS 'Mốc quét và lần gửi gần nhất của Parent Pulse theo (học sinh, trung tâm).';

INSERT INTO platform_settings (key, value) VALUES
    ('parent.pulse_min_interval_hours', '24'),
    ('parent.pulse_max_events', '10'),
    ('parent.contact_changes_per_hour', '5'),
    ('parent.contacts_per_email', '5');
