-- V57: PayPal trả approval URL riêng cho mỗi Orders v2 order; chỉ tạo ngoài transaction rồi lưu để bấm lại không tạo thêm đơn thu tiền.
ALTER TABLE topup_orders ADD COLUMN checkout_url varchar(2048);
ALTER TABLE topup_orders DROP CONSTRAINT ck_topup_orders_amount;
ALTER TABLE topup_orders ADD CONSTRAINT ck_topup_orders_amount CHECK (amount_vnd >= 0);
