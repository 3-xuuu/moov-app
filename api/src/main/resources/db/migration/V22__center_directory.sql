-- V22: danh bạ trung tâm công khai trên app.moovpark.com (trang cho phụ huynh, plan mục "Web công khai").
-- Mặc định TẮT: không trung tâm nào lộ ra cho tới khi chủ trung tâm tự bật. Chỉ trung tâm kind = 'CENTER', status = 'ACTIVE'
-- và directory_listed mới được trả ở /api/public/directory (lọc ở truy vấn, xem DirectoryService).
ALTER TABLE centers
    ADD COLUMN directory_listed      boolean      DEFAULT false NOT NULL,
    ADD COLUMN directory_description varchar(500),
    ADD COLUMN directory_region      varchar(80),
    -- Mảng chuỗi JSON, ví dụ ["Tiếng Anh", "Toán"]. Số môn và độ dài từng môn kiểm tra ở DirectoryController.
    ADD COLUMN directory_subjects    jsonb        DEFAULT '[]'::jsonb NOT NULL,
    -- Đã bật thì phải có giới thiệu và khu vực: thẻ trống không được lên danh bạ.
    ADD CONSTRAINT ck_centers_directory_complete
        CHECK (NOT directory_listed OR (directory_description IS NOT NULL AND directory_region IS NOT NULL));

-- Danh bạ chỉ đọc các trung tâm đã bật; partial index giữ cho truy vấn công khai không quét cả bảng.
CREATE INDEX ix_centers_directory ON centers (lower(name)) WHERE directory_listed AND status = 'ACTIVE' AND kind = 'CENTER';
