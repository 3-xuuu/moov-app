-- V8: thư viện media của trung tâm, ảnh và audio dùng trong bài học (plan mục 4.8, mục "Media").
-- File nằm ở bucket RIÊNG TƯ (storage_key); học sinh và Studio nhận URL ký hết hạn sau 1 giờ, không có URL cố định.
-- Video không upload: chỉ dán link YouTube, Vimeo (Câu 23), nên không có bảng cho video.

-- ─── Media (module content) ────────────────────────────────────────────────────────────────
-- kind suy ra từ nội dung file (đọc vài byte đầu), không tin MIME hay đuôi tên file do client gửi.
-- content_type là loại đã nhận diện, chính là Content-Type khi phát lại: client không chọn được nó.
-- storage_key dạng centers/<center_id>/media/<id>.<đuôi>, UNIQUE để hai dòng không trỏ vào một file.
-- original_name chỉ để hiển thị cho giáo viên nhận ra file; không bao giờ dùng làm tên file trên đĩa hay trong key.
CREATE TABLE media_assets (
    id            uuid         NOT NULL,
    center_id     uuid         NOT NULL,
    kind          varchar(8)   NOT NULL,
    content_type  varchar(40)  NOT NULL,
    size_bytes    bigint       NOT NULL,
    original_name varchar(200) NOT NULL,
    storage_key   varchar(200) NOT NULL,
    created_by    uuid         NOT NULL,
    created_at    timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_media_assets PRIMARY KEY (id),
    CONSTRAINT fk_media_assets_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_media_assets_created_by FOREIGN KEY (created_by) REFERENCES staff_users(id),
    CONSTRAINT ux_media_assets_key UNIQUE (storage_key),
    CONSTRAINT ck_media_assets_kind CHECK (kind IN ('IMAGE', 'AUDIO')),
    CONSTRAINT ck_media_assets_size CHECK (size_bytes > 0)
);

CREATE INDEX ix_media_assets_center ON media_assets (center_id, created_at DESC, id);

-- ─── Dung lượng đã dùng (module content) ───────────────────────────────────────────────────
-- Bộ đếm riêng thay vì SUM(size_bytes) lúc upload: hai upload song song cùng đọc "còn chỗ" rồi cùng ghi thì vượt quota.
-- Giữ chỗ bằng MỘT câu UPDATE có điều kiện (used_bytes + size <= quota), cùng kiểu với sổ credit.
-- Bất biến: used_bytes = tổng size_bytes của media_assets cùng trung tâm. Thêm và xoá dòng media luôn cùng transaction
-- với việc đổi bộ đếm.
CREATE TABLE media_usage (
    center_id  uuid   NOT NULL,
    used_bytes bigint DEFAULT 0 NOT NULL,
    CONSTRAINT pk_media_usage PRIMARY KEY (center_id),
    CONSTRAINT fk_media_usage_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_media_usage_used CHECK (used_bytes >= 0)
);

-- Trần mỗi file theo loại (không vượt giới hạn multipart của api) và hạn mức upload. Moov admin đổi được.
INSERT INTO platform_settings (key, value) VALUES
    ('media.max_image_bytes', '5242880'),
    ('media.max_audio_bytes', '20971520'),
    -- Số lần upload mỗi giờ của một trung tâm: mỗi lần ghi tới 20MB lên đĩa và storage của VM 1 vCPU. Tính cả lượt bị từ chối.
    ('media.uploads_per_hour', '60');
