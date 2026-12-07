-- V88 (Nhóm 9, S1): Sân khấu Khối (loại bài BLOCK_STAGE, trình soạn khối kiểu TurboWarp chạy trong iframe cách ly). Nội dung bài (đề, rubric, lời giải thích) nằm trong
-- activities.content JSONB như mọi loại bài; dự án mẫu là một file .sb3 trong thư viện media (kind PROJECT); dự án của từng học sinh ở stage_projects (module `workshop`).
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE', 'CODE_TEXT', 'APP_BUILDER',
                    'BLOCK_STAGE'));

-- Dự án mẫu .sb3 của giáo viên dùng chung bảng media (quota, MEDIA_IN_USE, xoá theo trung tâm). Loại này CHỈ nhận qua POST /api/admin/media/projects (Sb3Inspector kiểm), không qua đường ảnh/audio.
ALTER TABLE media_assets DROP CONSTRAINT ck_media_assets_kind;
ALTER TABLE media_assets ADD CONSTRAINT ck_media_assets_kind CHECK (kind IN ('IMAGE', 'AUDIO', 'PROJECT'));

-- Dự án Sân khấu Khối của một em cho một bài tập BLOCK_STAGE ở một trung tâm. File .sb3 nằm ở bucket RIÊNG TƯ (`storage_key`, mỗi lần lưu một key mới); dòng này chỉ giữ key hiện hành,
-- `facts` (tên sprite, số lần dùng từng opcode, số khối: Sb3Inspector đọc lúc lưu) để chấm mà không mở lại file, và `version` tăng mỗi lần lưu (lệch version là 409, không ghi đè lặng lẽ).
-- Dữ liệu của em: xoá theo học sinh và trung tâm (ON DELETE CASCADE). File trên bucket đi theo: trigger bên dưới đưa key vào stage_file_trash mỗi khi một dòng bị xoá (kể cả xoá dây chuyền).
CREATE TABLE stage_projects (
    student_id  uuid         NOT NULL,
    center_id   uuid         NOT NULL,
    activity_id uuid         NOT NULL,
    storage_key varchar(200) NOT NULL,
    size_bytes  bigint       NOT NULL,
    facts       jsonb        NOT NULL,
    version     integer      DEFAULT 1 NOT NULL,
    updated_at  timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_stage_projects PRIMARY KEY (student_id, center_id, activity_id),
    CONSTRAINT fk_stage_projects_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_stage_projects_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT ux_stage_projects_key UNIQUE (storage_key),
    CONSTRAINT ck_stage_projects_version CHECK (version >= 1),
    CONSTRAINT ck_stage_projects_size CHECK (size_bytes > 0)
);

COMMENT ON TABLE stage_projects IS 'Dự án Sân khấu Khối của học sinh: file .sb3 ở bucket riêng tư, facts do Sb3Inspector đọc lúc lưu, version kiểm tranh chấp.';

-- File mồ côi: key đã ghi lên bucket nhưng dòng chưa đổi (máy sập giữa chừng) hoặc file cũ đã thay. Dọn bằng job (StageFileJanitor), không xoá trong request.
CREATE TABLE stage_file_trash (
    storage_key varchar(200) NOT NULL,
    delete_after timestamptz NOT NULL,
    CONSTRAINT pk_stage_file_trash PRIMARY KEY (storage_key)
);

CREATE INDEX ix_stage_file_trash_due ON stage_file_trash (delete_after);

-- Dòng dự án bị xoá (học sinh hay trung tâm bị xoá, dọn dữ liệu theo hạn lưu giữ): file .sb3 là dữ liệu do trẻ em tạo, phải đi theo. Trigger chạy cả với ON DELETE CASCADE, nên mọi đường xoá đều để lại dấu
-- cho StageFileJanitor (key không còn dòng nào giữ thì file bị xoá). Chỉ DELETE: UPDATE đổi file thì service tự đặt file cũ vào danh sách.
CREATE FUNCTION stage_projects_trash_file() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (OLD.storage_key, now()) ON CONFLICT (storage_key) DO UPDATE SET delete_after = LEAST(stage_file_trash.delete_after, now());
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_stage_projects_trash_file BEFORE DELETE ON stage_projects FOR EACH ROW EXECUTE FUNCTION stage_projects_trash_file();

INSERT INTO platform_settings (key, value) VALUES
    ('stage.max_project_bytes', '10485760'),
    ('stage.saves_per_minute', '12'),
    ('stage.submits_per_hour', '30'),
    ('stage.starter_uploads_per_hour', '30');
