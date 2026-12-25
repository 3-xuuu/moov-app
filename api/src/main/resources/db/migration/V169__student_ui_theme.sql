-- Nhóm 14 (U5, U6): trung tâm chỉnh thêm giao diện app học sinh. Kiểu và màu nút bài trên bản đồ, và bố cục app (ẩn hiện, thứ tự, kiểu hiển thị các khu).
-- Cả ba đều NULL được: NULL là mặc định của Moov, nên trung tâm đang có không đổi gì.
ALTER TABLE centers
    ADD COLUMN map_node_shape varchar(8),
    ADD COLUMN map_node_color varchar(7),
    ADD COLUMN app_layout     jsonb,
    ADD CONSTRAINT ck_centers_map_node_shape CHECK (map_node_shape IN ('ROUND', 'HEX', 'KEY')),
    ADD CONSTRAINT ck_centers_map_node_color CHECK (map_node_color ~ '^#[0-9a-f]{6}$'),
    -- Nội dung do api dựng lại từ danh sách cho phép; ở đây chỉ chặn dạng sai và cỡ bất thường.
    ADD CONSTRAINT ck_centers_app_layout CHECK (jsonb_typeof(app_layout) = 'object' AND length(app_layout::text) <= 4000);

COMMENT ON COLUMN centers.map_node_shape IS 'Hình nút bài trên bản đồ: ROUND tròn, HEX lục giác, KEY phím vuông; NULL là nhân vật của từng thế giới.';
COMMENT ON COLUMN centers.map_node_color IS 'Màu nút của bài đã xong và bài chưa học (#rrggbb, chữ thường); NULL là xanh Moov. Bài đang học (cam) và bài khoá (xám) không đổi.';
COMMENT ON COLUMN centers.app_layout IS 'Bố cục app học sinh do chủ trung tâm chọn (chỉ các mã trong danh sách cho phép); NULL là bố cục mặc định của Moov.';
