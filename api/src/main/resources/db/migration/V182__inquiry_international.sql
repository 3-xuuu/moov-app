-- Đăng ký tư vấn từ phụ huynh mọi nước: số điện thoại, email đều tuỳ chọn (ít nhất một), tên con tuỳ chọn, thêm nước và ngôn ngữ trang.
ALTER TABLE course_inquiries
    ALTER COLUMN phone_enc DROP NOT NULL,
    ALTER COLUMN phone_bi DROP NOT NULL,
    ALTER COLUMN child_name_enc DROP NOT NULL,
    ADD COLUMN email_enc bytea,
    ADD COLUMN email_bi  varchar(64),
    ADD COLUMN country   varchar(2),
    ADD COLUMN locale    varchar(5),
    ADD CONSTRAINT ck_course_inquiries_contact CHECK (phone_enc IS NOT NULL OR email_enc IS NOT NULL),
    ADD CONSTRAINT ck_course_inquiries_phone_pair CHECK ((phone_enc IS NULL) = (phone_bi IS NULL)),
    ADD CONSTRAINT ck_course_inquiries_email_pair CHECK ((email_enc IS NULL) = (email_bi IS NULL)),
    ADD CONSTRAINT ck_course_inquiries_country CHECK (country ~ '^[A-Z]{2}$'),
    ADD CONSTRAINT ck_course_inquiries_locale CHECK (locale IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
COMMENT ON TABLE course_inquiries IS
    'Phụ huynh để lại thông tin ở trang giới thiệu khoá (đăng ký hay xin tư vấn). Có dữ liệu của trẻ em nên tên, số điện thoại, email mã hoá AES-GCM, '
    'chỉ chủ trung tâm (OWNER) đọc, và bị xoá sau shop.inquiries_keep_days ngày. Có ít nhất số điện thoại hoặc email.';
COMMENT ON COLUMN course_inquiries.email_bi IS 'Blind index của email chữ thường, chỉ để giới hạn số lần gửi mỗi email.';
