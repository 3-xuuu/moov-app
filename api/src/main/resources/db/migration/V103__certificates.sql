-- Chứng chỉ hoàn thành khoá (Nhóm 11, K6). Cấp khi em thi chứng chỉ đạt (điểm cao nhất của các lần thi từ điểm đạt của đề) VÀ dự án tốt nghiệp được duyệt (nếu khoá có). Cần tên người nhận
-- do phụ huynh nhập và xác nhận, nên chứng chỉ được cấp lúc phụ huynh xác nhận ở chế độ phụ huynh (server kiểm điều kiện, không tin client). Mã công khai ngẫu nhiên để tra ở trang
-- xác thực; thu hồi giữ dòng (không xoá) để trang xác thực nói "đã thu hồi". Mỗi (học sinh, trung tâm, khoá) một chứng chỉ, kể cả đã thu hồi (không cấp lại tự động).
CREATE TABLE certificates (
    id               uuid         DEFAULT gen_random_uuid() NOT NULL,
    public_code      varchar(20)  NOT NULL,
    student_id       uuid         NOT NULL,
    center_id        uuid         NOT NULL,
    course_id        uuid         NOT NULL,
    language         varchar(5),
    course_title     varchar(200) NOT NULL,
    holder_name      varchar(80)  NOT NULL,
    name_edits       integer      DEFAULT 0 NOT NULL,
    grade            varchar(10)  NOT NULL,
    score            integer      NOT NULL,
    exam_lesson_id   uuid         NOT NULL,
    capstone_id      uuid,
    show_project     boolean      DEFAULT false NOT NULL,
    issued_at        timestamptz  DEFAULT now() NOT NULL,
    revoked_at       timestamptz,
    revoked_reason   varchar(500),
    revoked_by       uuid,
    CONSTRAINT pk_certificates PRIMARY KEY (id),
    CONSTRAINT ux_certificates_code UNIQUE (public_code),
    CONSTRAINT ux_certificates_student_course UNIQUE (student_id, center_id, course_id),
    CONSTRAINT fk_certificates_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_certificates_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_certificates_capstone FOREIGN KEY (capstone_id) REFERENCES capstone_submissions(id),
    CONSTRAINT fk_certificates_revoked_by FOREIGN KEY (revoked_by) REFERENCES staff_users(id),
    CONSTRAINT ck_certificates_grade CHECK (grade IN ('PASS', 'GOOD', 'EXCELLENT')),
    CONSTRAINT ck_certificates_score CHECK (score BETWEEN 0 AND 100),
    CONSTRAINT ck_certificates_revoked CHECK ((revoked_at IS NULL) = (revoked_reason IS NULL)),
    CONSTRAINT ck_certificates_code CHECK (public_code ~ '^MP-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$')
);
CREATE INDEX ix_certificates_center ON certificates (center_id, issued_at DESC);
COMMENT ON TABLE certificates IS 'Chứng chỉ hoàn thành khoá. course_title chụp lúc cấp (khoá đổi tên sau đó không đổi chứng chỉ). holder_name do phụ huynh nhập (sửa được một lần: name_edits). score là điểm phần trăm cao nhất của các lần thi chứng chỉ. show_project: phụ huynh đồng ý hiện dự án tốt nghiệp ở trang xác thực. Trang xác thực KHÔNG hiện tuổi, trường, email, ảnh.';

INSERT INTO platform_settings (key, value) VALUES
    ('certificate.good_from', '80'),
    ('certificate.excellent_from', '90'),
    ('certificate.verifies_per_minute', '30'),
    ('certificate.issues_per_hour', '10');
