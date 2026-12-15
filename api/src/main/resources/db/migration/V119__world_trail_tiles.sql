-- Bản đồ đường mòn (Nhóm 13): ảnh TILE là MỘT ảnh nhìn từ trên xuống, con đường vẽ sẵn, mép trên khớp mép dưới, lặp theo chiều dọc. Giữ `url_sm` (bản 512 px rộng) như ảnh phòng.
-- `seam_score` (0 đến 255) là độ lệch hai mép sau khi nối, để trình soạn luôn cảnh báo được ảnh khớp kém.
-- `ratio_w`, `ratio_h` là cỡ ảnh chính sau xử lý (chỉ TILE), để trình soạn và app dựng khung đúng tỉ lệ trước khi ảnh tải xong.
ALTER TABLE center_world_assets DROP CONSTRAINT ck_center_world_assets_kind;
ALTER TABLE center_world_assets DROP CONSTRAINT ck_center_world_assets_sm;
ALTER TABLE center_world_assets ADD COLUMN ratio_w smallint, ADD COLUMN ratio_h smallint, ADD COLUMN seam_score smallint;
ALTER TABLE center_world_assets
    ADD CONSTRAINT ck_center_world_assets_kind CHECK (kind IN ('ROOM', 'STICKER', 'TILE')),
    ADD CONSTRAINT ck_center_world_assets_sm CHECK ((kind IN ('ROOM', 'TILE')) = (url_sm IS NOT NULL)),
    ADD CONSTRAINT ck_center_world_assets_ratio CHECK ((kind = 'TILE') = (ratio_w IS NOT NULL AND ratio_h IS NOT NULL) AND (ratio_w IS NULL OR (ratio_w > 0 AND ratio_h > 0)));
