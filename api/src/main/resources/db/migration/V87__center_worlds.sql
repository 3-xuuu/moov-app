-- V87 (Nhóm 9, W1): thế giới RIÊNG của trung tâm. 8 thế giới Moov (bảng `worlds`) chỉ còn là MẪU để chép: trung tâm chép một mẫu, thay ảnh phòng, thêm bớt và đổi thứ tự phòng, kéo điểm bài học, rương
-- và đồ vật. Module `content`.
--
-- Thế giới riêng có NHÁP và BẢN XUẤT BẢN riêng, không gắn vào xuất bản khoá: `draft_scene` tự lưu (kiểm `draft_version`), `published_scene` chỉ đổi khi giáo viên bấm "Xuất bản thế giới".
-- Snapshot khoá chỉ ghi id thế giới (`customWorldId`); học sinh luôn thấy bản xuất bản MỚI NHẤT của thế giới (giống ảnh logo: sửa một nơi, mọi khoá dùng nó đổi theo).
--
-- `base_world` là thế giới mẫu gốc: theme, hành tinh, đồ mặc, thẻ in và danh mục đồ sưu tầm vẫn theo nó (đồ sưu tầm của thế giới riêng chỉ lấy từ danh mục của thế giới gốc). Vì vậy `courses.world`
-- GIỮ NGUYÊN là slug của mẫu gốc và cột mới `courses.custom_world_id` chỉ thêm lớp cảnh; KHÔNG dùng khoá gộp kiểu `c:<uuid>` (sẽ phá FK `worlds(slug)`).
--
-- Cảnh (`*_scene`) là JSON đã qua `WorldScenes` (api) và dựng lại từ các trường đã kiểm: ảnh chỉ là `{moov: "castle/gate"}` (danh sách cho phép lấy từ file mẫu) hoặc `{asset: <uuid>}` (phải của chính trung tâm);
-- không có URL tự do hay CSS. Trần 64 KB là trần của schema, cùng số với `WorldScenes.MAX_BYTES`: đổi thì thêm migration.
CREATE TABLE center_worlds (
    id                uuid        DEFAULT gen_random_uuid() NOT NULL,
    center_id         uuid        NOT NULL,
    base_world        varchar(20) NOT NULL,
    name              varchar(60) NOT NULL,
    draft_scene       jsonb       NOT NULL,
    draft_version     integer     DEFAULT 1 NOT NULL,
    published_scene   jsonb,
    published_version integer     DEFAULT 0 NOT NULL,
    published_at      timestamptz,
    archived_at       timestamptz,
    created_at        timestamptz DEFAULT now() NOT NULL,
    updated_at        timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_center_worlds PRIMARY KEY (id),
    -- Khoá phụ (id, center_id): để `courses` trỏ bằng khoá ghép, DB chặn việc gắn thế giới của trung tâm khác.
    CONSTRAINT ux_center_worlds_center UNIQUE (id, center_id),
    CONSTRAINT fk_center_worlds_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT fk_center_worlds_base FOREIGN KEY (base_world) REFERENCES worlds(slug),
    CONSTRAINT ck_center_worlds_name CHECK (char_length(name) BETWEEN 1 AND 60),
    CONSTRAINT ck_center_worlds_draft_version CHECK (draft_version >= 1),
    CONSTRAINT ck_center_worlds_published CHECK ((published_scene IS NULL) = (published_version = 0) AND (published_scene IS NULL) = (published_at IS NULL)),
    CONSTRAINT ck_center_worlds_size CHECK (octet_length(draft_scene::text) <= 65536 AND (published_scene IS NULL OR octet_length(published_scene::text) <= 65536))
);

CREATE INDEX ix_center_worlds_center ON center_worlds (center_id, updated_at DESC, id);

COMMENT ON TABLE center_worlds IS 'Thế giới riêng của trung tâm (chép từ mẫu Moov). Nháp tự lưu có kiểm version, bản xuất bản chỉ đổi khi giáo viên xuất bản; archived_at: lưu trữ khi đang được khoá dùng.';

-- Ảnh trung tâm tải lên cho thế giới: ROOM (ảnh nền phòng, JPEG 720×1080 và 360×540) và STICKER (đồ vật, PNG tối đa 256 px). Lưu ở URL CÔNG KHAI không hết hạn (để cache và chạy offline); `sha256` là của
-- ảnh gốc nên tải lại cùng ảnh không tạo bản thứ hai.
CREATE TABLE center_world_assets (
    id         uuid        DEFAULT gen_random_uuid() NOT NULL,
    center_id  uuid        NOT NULL,
    kind       varchar(8)  NOT NULL,
    url        text        NOT NULL,
    url_sm     text,
    key        text        NOT NULL,
    sha256     varchar(64) NOT NULL,
    bytes      integer     NOT NULL,
    created_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_center_world_assets PRIMARY KEY (id),
    CONSTRAINT ux_center_world_assets_center UNIQUE (id, center_id),
    CONSTRAINT ux_center_world_assets_hash UNIQUE (center_id, kind, sha256),
    CONSTRAINT fk_center_world_assets_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT ck_center_world_assets_kind CHECK (kind IN ('ROOM', 'STICKER')),
    CONSTRAINT ck_center_world_assets_sm CHECK ((kind = 'ROOM') = (url_sm IS NOT NULL)),
    CONSTRAINT ck_center_world_assets_bytes CHECK (bytes > 0)
);

COMMENT ON TABLE center_world_assets IS 'Ảnh phòng và đồ vật trung tâm tải lên cho thế giới riêng; URL công khai, không hết hạn.';

ALTER TABLE courses ADD COLUMN custom_world_id uuid;
ALTER TABLE courses ADD CONSTRAINT fk_courses_custom_world FOREIGN KEY (custom_world_id, center_id) REFERENCES center_worlds (id, center_id);
CREATE INDEX ix_courses_custom_world ON courses (custom_world_id) WHERE custom_world_id IS NOT NULL;

COMMENT ON COLUMN courses.custom_world_id IS 'Thế giới riêng của trung tâm dùng cho bản đồ khoá (null: dùng cảnh mẫu của `world`). FK ghép với center_id nên không gắn được thế giới của trung tâm khác.';

-- Giới hạn: số thế giới mỗi trung tâm, số phòng mỗi thế giới (tối đa 12: trần của WorldScenes), số lượt tải ảnh mỗi giờ (mỗi lượt giải mã và nén ảnh trên VM 1 vCPU) và số ảnh mỗi trung tâm.
INSERT INTO platform_settings (key, value) VALUES
    ('world.max_per_center', '10'),
    ('world.max_rooms', '12'),
    ('world.uploads_per_hour', '30'),
    ('world.max_assets_per_center', '200');
