-- Học thử miễn phí (Nhóm 11, K4b). Mỗi khoá bán có thể kèm MỘT sản phẩm học thử (kind = TRIAL): một khoá "học thử" mà trung tâm soạn sẵn (vài bài đầu), giá 0, hạn
-- ngắn. Phụ huynh nhập email, không trả tiền, nhận ngay một mã kích hoạt qua email như mã mua. Chọn cách này thay cho "loại quyền học TRIAL chặn bài ngoài phần
-- thử ở server" của plan: khoá học thử CHỈ chứa các bài được thử nên không có bài nào để chặn, và không phải thêm cổng kiểm tra vào hơn mười chỗ phục vụ
-- bài học. Mỗi email chỉ học thử một lần cho mỗi sản phẩm học thử.
ALTER TABLE course_products DROP CONSTRAINT ck_course_products_kind;
ALTER TABLE course_products ADD CONSTRAINT ck_course_products_kind CHECK (kind IN ('SINGLE', 'COMBO', 'TRIAL'));
ALTER TABLE course_products DROP CONSTRAINT ck_course_products_price;
ALTER TABLE course_products ADD CONSTRAINT ck_course_products_price CHECK (
    (kind = 'TRIAL' AND price_vnd = 0 AND list_price_vnd IS NULL AND price_usd_cents IS NULL)
    OR (kind <> 'TRIAL' AND price_vnd BETWEEN 5000 AND 500000000));

ALTER TABLE course_orders DROP CONSTRAINT ck_course_orders_provider;
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_provider CHECK (provider IN ('BANK_QR', 'VNPAY', 'PAYPAL', 'STRIPE', 'FREE'));
ALTER TABLE course_orders DROP CONSTRAINT ck_course_orders_amount;
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_amount CHECK ((provider = 'FREE' AND amount_minor = 0) OR (provider <> 'FREE' AND amount_minor > 0));
ALTER TABLE course_orders DROP CONSTRAINT ck_course_orders_kind;
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_kind CHECK (kind IN ('NEW', 'UPGRADE', 'TRIAL'));
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_trial CHECK ((kind = 'TRIAL') = (provider = 'FREE'));
-- Một email học thử một lần cho mỗi sản phẩm học thử (đơn đã huỷ không tính).
CREATE UNIQUE INDEX ux_course_orders_trial ON course_orders (center_id, product_id, buyer_email_bi) WHERE kind = 'TRIAL' AND status <> 'CANCELLED';

INSERT INTO platform_settings (key, value) VALUES ('shop.trials_per_day_per_ip', '5');
