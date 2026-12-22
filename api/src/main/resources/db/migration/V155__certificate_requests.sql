-- Chứng chỉ, đợt 22/12: phụ huynh GỬI YÊU CẦU, chủ trung tâm duyệt thì mới cấp (trước đó đủ điều kiện là phụ huynh tự nhận). Mỗi (em, trung tâm, khoá) một dòng: bị trả lại thì gửi lại trên
-- đúng dòng đó. Chứng chỉ đã cấp trước đây không có dòng và giữ nguyên.
CREATE TABLE certificate_requests (
    id            uuid         DEFAULT gen_random_uuid() NOT NULL,
    student_id    uuid         NOT NULL,
    center_id     uuid         NOT NULL,
    course_id     uuid         NOT NULL,
    holder_name   varchar(80)  NOT NULL,
    show_project  boolean      DEFAULT false NOT NULL,
    status        varchar(10)  DEFAULT 'PENDING' NOT NULL,
    requested_at  timestamptz  DEFAULT now() NOT NULL,
    decided_at    timestamptz,
    decided_by    uuid,
    reason        varchar(500),
    CONSTRAINT pk_certificate_requests PRIMARY KEY (id),
    CONSTRAINT ux_certificate_requests_student UNIQUE (student_id, center_id, course_id),
    CONSTRAINT fk_certificate_requests_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_certificate_requests_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_certificate_requests_staff FOREIGN KEY (decided_by) REFERENCES staff_users(id),
    CONSTRAINT ck_certificate_requests_status CHECK (status IN ('PENDING', 'RETURNED', 'APPROVED')),
    CONSTRAINT ck_certificate_requests_decided CHECK ((status = 'PENDING') = (decided_at IS NULL)),
    CONSTRAINT ck_certificate_requests_reason CHECK ((status = 'RETURNED') = (reason IS NOT NULL))
);
CREATE INDEX ix_certificate_requests_queue ON certificate_requests (center_id, status, requested_at);
