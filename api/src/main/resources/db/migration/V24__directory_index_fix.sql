-- Chỉ mục danh bạ ở V22 đánh trên lower(name) và không có điều kiện NOT directory_blocked (thêm ở V23), nên truy vấn thật
-- (lọc theo VISIBLE, xếp theo tên phụ huynh thấy trên thẻ = tên app, chưa đặt thì tên trung tâm) không dùng được nó.
-- Đánh lại đúng biểu thức xếp thứ tự và đúng điều kiện của DirectoryService.VISIBLE.
DROP INDEX ix_centers_directory;
CREATE INDEX ix_centers_directory ON centers (lower(COALESCE(app_name, name)), id)
    WHERE kind = 'CENTER' AND status = 'ACTIVE' AND directory_listed AND NOT directory_blocked;
COMMENT ON INDEX ix_centers_directory IS 'Danh bạ công khai: duyệt theo thứ tự tên hiển thị, chỉ trung tâm đang hiện (DirectoryService.VISIBLE).';
