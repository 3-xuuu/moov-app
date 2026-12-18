-- Đăng ký học / nhận tư vấn từ trang giới thiệu khoá cho phụ huynh (app.moovpark.com/parents/<trung tâm>/courses/<khoá>).
-- Module shop. Phụ huynh không đăng nhập: để lại tên, số điện thoại, tên và tuổi của con; chủ trung tâm gọi lại.
CREATE TABLE course_inquiries (
    id               uuid         NOT NULL DEFAULT gen_random_uuid(),
    center_id        uuid         NOT NULL,
    course_key       varchar(40)  NOT NULL,
    kind             varchar(12)  NOT NULL,
    parent_name_enc  bytea        NOT NULL,
    phone_enc        bytea        NOT NULL,
    phone_bi         varchar(64)  NOT NULL,
    child_name_enc   bytea        NOT NULL,
    child_age        smallint     NOT NULL,
    status           varchar(12)  NOT NULL DEFAULT 'NEW',
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    updated_by       uuid,
    CONSTRAINT pk_course_inquiries PRIMARY KEY (id),
    CONSTRAINT fk_course_inquiries_center_id FOREIGN KEY (center_id) REFERENCES centers (id),
    CONSTRAINT ck_course_inquiries_course_key CHECK (course_key ~ '^[a-z0-9][a-z0-9-]{0,39}$'),
    CONSTRAINT ck_course_inquiries_kind CHECK (kind IN ('REGISTER', 'CONSULT')),
    CONSTRAINT ck_course_inquiries_status CHECK (status IN ('NEW', 'CONTACTED', 'CLOSED')),
    CONSTRAINT ck_course_inquiries_child_age CHECK (child_age BETWEEN 3 AND 18)
);
CREATE INDEX ix_course_inquiries_center ON course_inquiries (center_id, created_at DESC);
CREATE INDEX ix_course_inquiries_created ON course_inquiries (created_at);
COMMENT ON TABLE course_inquiries IS
    'Phụ huynh để lại thông tin ở trang giới thiệu khoá (đăng ký hay xin tư vấn). Có dữ liệu của trẻ em nên tên, số điện thoại mã hoá AES-GCM, '
    'chỉ chủ trung tâm (OWNER) đọc, và bị xoá sau shop.inquiries_keep_days ngày. Không có email: trung tâm gọi lại hoặc nhắn Zalo.';
COMMENT ON COLUMN course_inquiries.course_key IS 'Slug của trang khoá phụ huynh xem (scratch-3...), không phải id khoá: trang giới thiệu là nội dung marketing của web.';
COMMENT ON COLUMN course_inquiries.phone_bi IS 'Blind index của số điện thoại đã chuẩn hoá, chỉ để giới hạn số lần gửi mỗi số.';

INSERT INTO platform_settings (key, value) VALUES
    ('shop.inquiries_per_hour_per_ip', '5'),
    ('shop.inquiries_per_day_per_phone', '3'),
    ('shop.inquiry_emails_per_hour_per_center', '20'),
    ('shop.inquiries_keep_days', '180');
