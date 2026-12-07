-- V86 (Nhóm 9, E1): em cài app Xưởng App của mình lên điện thoại bằng PWA. Mỗi dự án (học sinh, trung tâm, bài tập) có tối đa MỘT bản xuất bản: một link và QR riêng, có tên và icon riêng.
-- Module `workshop`. Bản xuất bản là BẢN CHỤP của dự án lúc bấm xuất bản (em sửa tiếp thì app đã cài không đổi cho tới khi em xuất bản lại), nên người mở link không bao giờ thấy bản nháp.
-- Token KHÔNG lưu bản rõ: token = HMAC(id, generation) bằng khoá server nên dựng lại được để hiện lại QR; DB chỉ giữ SHA-256 của nó để tra. Đổi link (rotate) tăng `generation`: link cũ chết.
-- visibility: SELF là mặc định, chỉ chính em (đăng nhập cùng tài khoản) mở được; LINK cho ai có link mở, cần phụ huynh mở khoá và công tắc nền tảng bật. Không lưu biệt danh hay thông tin cá nhân nào của em.
CREATE TABLE app_publications (
    id          uuid        DEFAULT gen_random_uuid() NOT NULL,
    student_id  uuid        NOT NULL,
    center_id   uuid        NOT NULL,
    course_id   uuid        NOT NULL,
    activity_id uuid        NOT NULL,
    token_hash  varchar(64) NOT NULL,
    generation  integer     DEFAULT 1 NOT NULL,
    visibility  varchar(4)  DEFAULT 'SELF' NOT NULL,
    name        varchar(30) NOT NULL,
    icon        varchar(20) NOT NULL,
    design      jsonb       NOT NULL,
    blocks      jsonb       NOT NULL,
    asset_ids   uuid[]      DEFAULT '{}' NOT NULL,
    version     integer     DEFAULT 1 NOT NULL,
    created_at  timestamptz DEFAULT now() NOT NULL,
    updated_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_app_publications PRIMARY KEY (id),
    CONSTRAINT ux_app_publications_project UNIQUE (student_id, center_id, activity_id),
    CONSTRAINT ux_app_publications_token UNIQUE (token_hash),
    CONSTRAINT fk_app_publications_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_app_publications_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT ck_app_publications_visibility CHECK (visibility IN ('SELF', 'LINK')),
    CONSTRAINT ck_app_publications_generation CHECK (generation >= 1),
    CONSTRAINT ck_app_publications_version CHECK (version >= 1),
    -- 20 là hằng của schema (cùng số với AppPublicationService.MAX_ASSETS): đổi thì thêm migration.
    CONSTRAINT ck_app_publications_assets CHECK (cardinality(asset_ids) <= 20)
);

CREATE INDEX ix_app_publications_center ON app_publications (center_id, updated_at DESC, id);
CREATE INDEX ix_app_publications_student ON app_publications (student_id, center_id);

COMMENT ON TABLE app_publications IS 'App Xưởng App của em đã xuất bản để cài lên điện thoại (PWA). Bản chụp dự án; token chỉ có hash; SELF hay LINK.';

-- Giới hạn: số app của một em, số lần xuất bản và đổi link mỗi giờ, số lượt mở app công khai mỗi phút (theo IP), số lượt tải ảnh và âm thanh công khai mỗi phút (theo IP, riêng và cao hơn: một lần mở app
-- tải tới 20 file, và cả lớp học thường chung một IP), và công tắc cho phép link công khai (LINK). Mặc định TẮT link công khai:
-- dữ liệu của trẻ em, Moov bật khi chủ dự án đồng ý.
INSERT INTO platform_settings (key, value) VALUES
    ('workshop.max_publications_per_student', '10'),
    ('workshop.publishes_per_hour', '20'),
    ('workshop.rotates_per_hour', '20'),
    ('workshop.public_reads_per_minute', '60'),
    ('workshop.public_media_reads_per_minute', '600'),
    ('workshop.link_publish_enabled', 'false');
