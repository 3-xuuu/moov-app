-- C3 (nhóm 6b): thư viện ảnh có ba nguồn. UPLOAD là file trung tâm tự tải lên (như trước); MOOV là ảnh CHÉP từ kho ảnh chung của trung tâm MOOV; PIXABAY là ảnh tải về từ Pixabay.
-- Ảnh luôn thuộc trung tâm đang dùng (luật "media thuộc trung tâm" giữ nguyên): nhập từ kho chung hay Pixabay là tạo một dòng và một file RIÊNG, tính quota của trung tâm.
ALTER TABLE media_assets
    ADD COLUMN source      varchar(10) DEFAULT 'UPLOAD' NOT NULL,
    ADD COLUMN source_ref  varchar(64),
    ADD COLUMN attribution jsonb,
    -- Chỉ có nghĩa ở trung tâm MOOV: ảnh đã chia sẻ vào kho ảnh chung (shared_at) kèm tên và thẻ để tìm.
    ADD COLUMN shared_at   timestamptz,
    ADD COLUMN title       varchar(120),
    ADD COLUMN tags        text[] DEFAULT '{}' NOT NULL,
    ADD CONSTRAINT ck_media_assets_source CHECK (source IN ('UPLOAD', 'MOOV', 'PIXABAY')),
    ADD CONSTRAINT ck_media_assets_source_ref CHECK ((source = 'UPLOAD') = (source_ref IS NULL)),
    ADD CONSTRAINT ck_media_assets_tags CHECK (cardinality(tags) <= 10);

-- Nhập lại cùng một ảnh nguồn vào cùng trung tâm thì trả ảnh cũ, không tạo bản thứ hai (và câu INSERT là câu chốt khi hai lần nhập chạy song song).
CREATE UNIQUE INDEX ux_media_assets_source ON media_assets (center_id, source, source_ref) WHERE source <> 'UPLOAD';

-- Kho ảnh chung: liệt kê ảnh đã chia sẻ, mới nhất trước.
CREATE INDEX ix_media_assets_shared ON media_assets (shared_at DESC) WHERE shared_at IS NOT NULL;

COMMENT ON COLUMN media_assets.source IS 'UPLOAD tự tải lên, MOOV chép từ kho ảnh chung, PIXABAY tải từ Pixabay.';
COMMENT ON COLUMN media_assets.attribution IS 'Ghi nguồn bắt buộc theo điều khoản Pixabay: {provider, user, pageUrl}.';

-- Hạn mức tìm ảnh Pixabay mỗi giờ mỗi trung tâm (proxy tới Pixabay có hạn mức 100 lượt mỗi phút toàn khoá).
INSERT INTO platform_settings (key, value) VALUES ('media.stock_searches_per_hour', '120');
