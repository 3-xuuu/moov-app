-- Thanh toán đơn mua khoá bằng cổng của Moov (Nhóm 11, K1b): VNPAY (VND) và PayPal (USD) của Moov, cho trung tâm bán lẻ của Moov.
-- Dùng chung bảng đơn và đường IPN, đối soát, capture PayPal của nạp credit (AGENTS.md: bảng riêng sẽ làm parseRef trả "không có
-- đơn" sau khi cổng đã thu tiền). Đơn COURSE chỉ là "vỏ thanh toán" của một dòng course_orders: không cộng credit, không có người
-- tạo, không có học sinh; khi cổng báo đã trả, TopupService gọi cửa hàng chốt đơn mua (tạo mã) trong cùng transaction.
ALTER TABLE topup_orders ADD COLUMN course_order_id uuid;
ALTER TABLE topup_orders ADD CONSTRAINT fk_topup_orders_course_order FOREIGN KEY (course_order_id) REFERENCES course_orders(id);
-- Một đơn mua có tối đa MỘT đơn cổng đang chờ trả. Đơn cổng sống 15 phút còn đơn mua sống `shop.pending_order_hours`: khi đơn cổng hết hạn mà đơn mua còn
-- sống thì cấp đơn cổng mới (đơn cũ đóng EXPIRED), nên chỉ đơn PENDING bị ràng buộc. Trả muộn vào đơn cũ vẫn được chốt (settle nhận từ mọi trạng thái
-- trừ PAID) và việc phát mã idempotent theo đơn mua, không phát hai mã.
CREATE UNIQUE INDEX ux_topup_orders_course_order ON topup_orders (course_order_id) WHERE course_order_id IS NOT NULL AND status = 'PENDING';
CREATE INDEX ix_topup_orders_course_order ON topup_orders (course_order_id, created_at DESC) WHERE course_order_id IS NOT NULL;

ALTER TABLE topup_orders DROP CONSTRAINT ck_topup_orders_kind;
ALTER TABLE topup_orders ADD CONSTRAINT ck_topup_orders_kind CHECK (kind IN ('CENTER_CREDIT', 'STUDENT_AI', 'COURSE'));
ALTER TABLE topup_orders DROP CONSTRAINT ck_topup_orders_credits;
ALTER TABLE topup_orders ADD CONSTRAINT ck_topup_orders_credits CHECK ((kind = 'COURSE' AND credits = 0) OR (kind <> 'COURSE' AND credits > 0));
ALTER TABLE topup_orders DROP CONSTRAINT ck_topup_orders_owner;
ALTER TABLE topup_orders ADD CONSTRAINT ck_topup_orders_owner CHECK (
    (kind = 'CENTER_CREDIT' AND created_by IS NOT NULL AND student_id IS NULL AND center_share_percent IS NULL AND pay_link_id IS NULL AND course_order_id IS NULL)
    OR (kind = 'STUDENT_AI' AND created_by IS NULL AND student_id IS NOT NULL AND center_share_percent BETWEEN 0 AND 100 AND course_order_id IS NULL)
    OR (kind = 'COURSE' AND created_by IS NULL AND student_id IS NULL AND center_share_percent IS NULL AND pay_link_id IS NULL AND course_order_id IS NOT NULL));
COMMENT ON COLUMN topup_orders.course_order_id IS 'Đơn mua khoá mà đơn này thanh toán (kind = COURSE). Đơn COURSE có credits = 0 và không bao giờ cộng credit.';

-- Hạn mức gửi lại email mã cho một đơn mua (AGENTS.md quy tắc 8: không hardcode quota).
INSERT INTO platform_settings (key, value) VALUES ('shop.resends_per_hour_per_order', '3');
