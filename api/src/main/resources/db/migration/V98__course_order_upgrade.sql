-- Nâng cấp lẻ lên Combo (Nhóm 11, K4a). Phụ huynh vào chế độ phụ huynh của con, thấy giá nâng cấp = giá Combo trừ số tiền đã trả cho các gói lẻ còn hạn của
-- CHÍNH em đó ở trung tâm, rồi mua. Đơn nâng cấp (kind = UPGRADE) gắn với em (student_id): khi đã trả, mã Combo được tạo VÀ kích hoạt luôn cho em, mọi khoá của
-- Combo có hạn tối thiểu bằng ngày nâng cấp cộng số tháng của Combo (khoá nào đang có hạn dài hơn thì giữ, không cộng dồn).
ALTER TABLE course_orders ADD COLUMN kind varchar(8) NOT NULL DEFAULT 'NEW';
ALTER TABLE course_orders ADD COLUMN student_id uuid;
-- Số tiền (đơn vị nhỏ nhất, VND x 100) được trừ vào giá Combo, và các đơn lẻ đã đóng góp: mỗi đơn lẻ chỉ được trừ cho MỘT đơn nâng cấp còn sống (đã trả hay đang chờ).
ALTER TABLE course_orders ADD COLUMN credit_minor bigint NOT NULL DEFAULT 0;
ALTER TABLE course_orders ADD COLUMN credited_order_ids jsonb NOT NULL DEFAULT '[]'::jsonb;
ALTER TABLE course_orders ADD CONSTRAINT fk_course_orders_student FOREIGN KEY (student_id) REFERENCES students(id);
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_kind CHECK (kind IN ('NEW', 'UPGRADE'));
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_upgrade CHECK (
    (kind = 'UPGRADE') = (student_id IS NOT NULL) AND (kind = 'UPGRADE' OR (credit_minor = 0 AND credited_order_ids = '[]'::jsonb))
    AND (kind <> 'UPGRADE' OR (currency = 'VND' AND provider <> 'PAYPAL')));
CREATE INDEX ix_course_orders_upgrade_credit ON course_orders USING gin (credited_order_ids) WHERE kind = 'UPGRADE';
CREATE INDEX ix_course_orders_student ON course_orders (student_id, center_id) WHERE student_id IS NOT NULL;
COMMENT ON COLUMN course_orders.kind IS 'NEW: mua mới, trả xong thì phát một mã. UPGRADE: nâng cấp lên Combo của một em, trả xong thì phát mã và kích hoạt luôn cho em đó.';
