-- V92 (Nhóm 10, G3): Remix. Em sao một mục ĐÃ DUYỆT của phòng trưng bày (cùng trung tâm) thành "dự án tự do" của riêng em: không thuộc bài nào, không chấm điểm, không có lượt làm bài, không tính vào huy hiệu
-- hay điểm. Các bảng dự án hiện có (app_projects, stage_projects, jr_projects) khoá theo (học sinh, bài tập) nên không chứa được dự án không có bài; bảng nhỏ này giữ MỘT bản sao TỰ CHỨA: APP trong dòng (thiết kế,
-- khối) cùng bản sao ảnh và âm thanh ở free_project_media, STAGE và JR là file ở bucket riêng tư dưới key MỚI của em. Em chỉ xem và chạy thử được (trình sửa của Xưởng App và Sân khấu Khối còn gắn với bài tập: việc sửa
-- dự án tự do là việc sau). Dữ liệu của trẻ em: dòng chỉ có mã mục nguồn (nhãn tác giả luôn tra lại lúc đọc, không lưu biệt danh hay tên thật); mục nguồn bị xoá thì mã nguồn về NULL và bản sao của em vẫn còn.
-- Kiểm duyệt đi theo bản sao: giáo viên ẩn mục (hay đủ báo cáo) thì bản sao của CHÍNH phiên bản đó bị `taken_down` (không phát nội dung nữa), duyệt lại thì mở lại; giáo viên xoá mục thì xoá luôn các bản sao.
CREATE TABLE free_projects (
    id             uuid         DEFAULT gen_random_uuid() NOT NULL,
    center_id      uuid         NOT NULL,
    student_id     uuid         NOT NULL,
    kind           varchar(5)   NOT NULL,
    title          varchar(40)  NOT NULL,
    -- Mục trưng bày mà bản này sao ra (NULL khi mục đã bị xoá). Mỗi em chỉ sao MỘT lần mỗi mục (lần sau trả lại bản đã có): bản sao chưa sửa được nên hai bản giống hệt không có ích gì.
    source_item_id uuid,
    -- Phiên bản của mục (`showcase_items.source_version`) lúc sao: ẩn hay duyệt lại một mục chỉ đụng bản sao của đúng phiên bản hiện tại (bản sao của bản chụp cũ đã bị ẩn vì nội dung xấu không tự mở lại khi
    -- tác giả gửi bản mới và được duyệt).
    source_version integer      NOT NULL,
    -- Giáo viên đã ẩn mục nguồn (hay đủ báo cáo): không phát thiết kế, khối, media hay file của bản sao cho tới khi mục được duyệt lại (em vẫn thấy dòng và xoá được).
    taken_down     boolean      DEFAULT false NOT NULL,
    design         jsonb,
    blocks         jsonb,
    asset_ids      uuid[]       DEFAULT '{}' NOT NULL,
    file_key       varchar(200),
    size_bytes     bigint,
    created_at     timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_free_projects PRIMARY KEY (id),
    CONSTRAINT ux_free_projects_key UNIQUE (file_key),
    CONSTRAINT fk_free_projects_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_free_projects_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT fk_free_projects_source FOREIGN KEY (source_item_id) REFERENCES showcase_items(id) ON DELETE SET NULL,
    CONSTRAINT ck_free_projects_kind CHECK (kind IN ('STAGE', 'APP', 'JR')),
    CONSTRAINT ck_free_projects_title CHECK (length(btrim(title)) >= 1),
    -- Cùng hình dạng với showcase_items: APP giữ thiết kế và khối trong dòng, STAGE và JR giữ file ở bucket.
    CONSTRAINT ck_free_projects_payload CHECK (
        (kind = 'APP' AND design IS NOT NULL AND blocks IS NOT NULL AND file_key IS NULL AND size_bytes IS NULL)
        OR (kind IN ('STAGE', 'JR') AND file_key IS NOT NULL AND size_bytes > 0 AND design IS NULL AND blocks IS NULL AND cardinality(asset_ids) = 0)),
    CONSTRAINT ck_free_projects_assets CHECK (cardinality(asset_ids) <= 20),
    CONSTRAINT ck_free_projects_source_version CHECK (source_version >= 1)
);

CREATE INDEX ix_free_projects_student ON free_projects (student_id, center_id, created_at DESC, id);
-- Một em sao một mục một lần; đếm số bản sao của một mục (bộ đếm bên dưới).
CREATE UNIQUE INDEX ux_free_projects_remix ON free_projects (student_id, source_item_id) WHERE source_item_id IS NOT NULL;

-- Bản sao ảnh và âm thanh của một dự án APP tự do (copyPrivate sang key mới của em: dự án tự chứa, không phụ thuộc media của khoá nguồn còn hay mất). Tối đa 20 dòng mỗi dự án (cùng trần với bản chụp).
-- `asset_id` là id trong thiết kế và khối của dự án (không phải khoá ngoại: media gốc có thể đã bị gỡ).
CREATE TABLE free_project_media (
    free_project_id uuid         NOT NULL,
    asset_id        uuid         NOT NULL,
    storage_key     varchar(200) NOT NULL,
    content_type    varchar(100) NOT NULL,
    size_bytes      bigint       NOT NULL,
    CONSTRAINT pk_free_project_media PRIMARY KEY (free_project_id, asset_id),
    CONSTRAINT ux_free_project_media_key UNIQUE (storage_key),
    CONSTRAINT fk_free_project_media_project FOREIGN KEY (free_project_id) REFERENCES free_projects(id) ON DELETE CASCADE,
    CONSTRAINT ck_free_project_media_size CHECK (size_bytes > 0)
);

COMMENT ON TABLE free_projects IS 'Dự án tự do của em: bản sao một mục trưng bày đã duyệt (remix), không thuộc bài nào, không chấm điểm. Chỉ em chủ xem được.';

-- Số bản remix của một mục trưng bày: trigger giữ khớp với số dòng free_projects còn trỏ tới mục (cùng transaction, mọi đường thêm xoá), như like_count. Mục gửi lại (thay bản chụp) không đặt lại số này:
-- bản remix đã sao là bản của bạn, vẫn còn.
ALTER TABLE showcase_items ADD COLUMN remix_count integer DEFAULT 0 NOT NULL;
ALTER TABLE showcase_items ADD CONSTRAINT ck_showcase_items_remix_count CHECK (remix_count >= 0);

CREATE FUNCTION free_projects_remix_count() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.source_item_id IS NOT NULL THEN
            UPDATE showcase_items SET remix_count = remix_count + 1 WHERE id = NEW.source_item_id;
        END IF;
        RETURN NEW;
    END IF;
    IF OLD.source_item_id IS NOT NULL THEN
        UPDATE showcase_items SET remix_count = GREATEST(remix_count - 1, 0) WHERE id = OLD.source_item_id;
    END IF;
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_free_projects_remix_count AFTER INSERT OR DELETE ON free_projects FOR EACH ROW EXECUTE FUNCTION free_projects_remix_count();

-- Dự án bị xoá (em, học sinh hay trung tâm bị xoá, dọn dữ liệu theo hạn lưu giữ): bản sao file phải đi theo. Cùng cách với showcase_items (V91): trigger chạy cả với ON DELETE CASCADE và đặt key vào
-- stage_file_trash với hạn `now()`; StageFileJanitor chỉ xoá file khi key không còn dòng nào ở stage_projects, jr_projects, showcase_items, free_projects LẪN free_project_media giữ.
CREATE FUNCTION free_projects_trash_file() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.file_key IS NOT NULL THEN
        INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (OLD.file_key, now()) ON CONFLICT (storage_key) DO UPDATE SET delete_after = LEAST(stage_file_trash.delete_after, now());
    END IF;
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_free_projects_trash_file BEFORE DELETE ON free_projects FOR EACH ROW EXECUTE FUNCTION free_projects_trash_file();

-- Cùng cách cho bản sao media: xoá dự án (kể cả CASCADE xoá học sinh hay trung tâm) kéo theo các dòng media, trigger đặt key của chúng vào bảng dọn.
CREATE FUNCTION free_project_media_trash_file() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (OLD.storage_key, now()) ON CONFLICT (storage_key) DO UPDATE SET delete_after = LEAST(stage_file_trash.delete_after, now());
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_free_project_media_trash_file BEFORE DELETE ON free_project_media FOR EACH ROW EXECUTE FUNCTION free_project_media_trash_file();

-- Giới hạn: số dự án tự do của một em (kể cả khi công tắc `showcase.enabled` tắt, xoá bớt vẫn được) và số lần remix mỗi giờ (mỗi lần sao file nên có hạn mức).
INSERT INTO platform_settings (key, value) VALUES
    ('showcase.free_projects_max', '10'),
    ('showcase.remixes_per_hour', '20');
