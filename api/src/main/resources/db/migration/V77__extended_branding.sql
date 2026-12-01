-- C4 (nhóm 6b): thương hiệu mở rộng. Màu chính (primary_color) giữ nguyên; thêm màu phụ, màu nền, kiểu bo góc, font, ảnh bìa, lời chào, linh vật và công tắc ẩn
-- "Chạy trên Moov App". Mọi cột đều có CHECK: giá trị này đi thẳng vào CSS và email của app học sinh nên không tin dữ liệu ngoài danh sách.
ALTER TABLE centers
    ADD COLUMN accent_color     varchar(7),
    ADD COLUMN background_color varchar(7),
    ADD COLUMN corner_style     varchar(8) DEFAULT 'ROUNDED' NOT NULL,
    ADD COLUMN font             varchar(20),
    ADD COLUMN cover_url        varchar(500),
    ADD COLUMN greeting         varchar(80),
    ADD COLUMN mascot           varchar(20),
    ADD COLUMN hide_moov_badge  boolean DEFAULT false NOT NULL,
    ADD CONSTRAINT ck_centers_accent_color CHECK (accent_color ~ '^#[0-9a-f]{6}$'),
    ADD CONSTRAINT ck_centers_background_color CHECK (background_color ~ '^#[0-9a-f]{6}$'),
    ADD CONSTRAINT ck_centers_corner_style CHECK (corner_style IN ('ROUNDED', 'SOFT', 'SQUARE')),
    -- Năm font đều có bộ chữ tiếng Việt; NULL là font mặc định của Moov (Lexend và Inter).
    ADD CONSTRAINT ck_centers_font CHECK (font IN ('Lexend', 'Be Vietnam Pro', 'Nunito', 'Quicksand', 'Baloo 2')),
    ADD CONSTRAINT ck_centers_greeting CHECK (length(greeting) BETWEEN 1 AND 80),
    -- Linh vật: "robot" (robot Moov) hoặc slug của một thế giới (api kiểm tra thế giới có thật; không dùng khoá ngoại vì "robot" không phải thế giới).
    ADD CONSTRAINT ck_centers_mascot CHECK (mascot ~ '^[a-z][a-z0-9-]{1,19}$');

COMMENT ON COLUMN centers.accent_color IS 'Màu phụ của app học sinh (#rrggbb, chữ thường); NULL là màu Moov.';
COMMENT ON COLUMN centers.background_color IS 'Màu nền của app học sinh (#rrggbb, chữ thường); NULL là nền Moov.';
COMMENT ON COLUMN centers.hide_moov_badge IS 'Ẩn "Chạy trên Moov App" ở app học sinh và bỏ dòng nhắc Moov trong email gửi học sinh, phụ huynh (giữ dòng "Moov không xác minh tên trung tâm" và link pháp lý).';

-- Số lần tải logo và ảnh bìa mỗi giờ của một trung tâm (mỗi loại một bộ đếm): mỗi lần là giải mã và nén ảnh trên VM 1 vCPU. Moov admin đổi được.
INSERT INTO platform_settings (key, value) VALUES ('branding.uploads_per_hour', '10');
