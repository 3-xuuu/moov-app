-- Moov admin (A5). Màn Đơn nạp xếp đơn của MỌI trung tâm theo created_at giảm dần (lọc trạng thái là điều kiện phụ):
-- index (center_id, created_at) của V19 chỉ phục vụ danh sách của một trung tâm.
CREATE INDEX ix_topup_orders_created ON topup_orders (created_at DESC, id);

-- Tổng quan nền tảng cộng tiền nạp theo tháng thanh toán, chỉ đơn PAID của vài tháng gần nhất.
CREATE INDEX ix_topup_orders_paid ON topup_orders (paid_at) WHERE status = 'PAID';
