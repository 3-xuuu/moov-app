-- V90 (Nhóm 10, J1): Sân khấu Bé (loại bài BLOCK_JR, trình soạn ScratchJr cho em nhỏ). Nội dung bài (đề, rubric, lời giải thích) nằm trong activities.content JSONB như mọi loại bài;
-- dự án mẫu là một file "moov-jr v1" (JSON) trong thư viện media (kind JR_PROJECT); dự án của từng học sinh ở jr_projects (module `workshop`). (V89 là huy hiệu cấp lập trình, L2.)
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE', 'CODE_TEXT', 'APP_BUILDER',
                    'BLOCK_STAGE', 'BLOCK_JR'));

-- Dự án mẫu của giáo viên dùng chung bảng media (quota, MEDIA_IN_USE, xoá theo trung tâm). Loại này CHỈ nhận qua POST /api/admin/media/jr-projects (JrInspector kiểm), không qua đường ảnh/audio.
-- `kind` là varchar(8) (V8): 'JR_PROJECT' dài 10 ký tự nên nới cột trước.
ALTER TABLE media_assets ALTER COLUMN kind TYPE varchar(16);
ALTER TABLE media_assets DROP CONSTRAINT ck_media_assets_kind;
ALTER TABLE media_assets ADD CONSTRAINT ck_media_assets_kind CHECK (kind IN ('IMAGE', 'AUDIO', 'PROJECT', 'JR_PROJECT'));

-- Dự án Sân khấu Bé của một em cho một bài tập BLOCK_JR ở một trung tâm. File "moov-jr v1" (JSON) nằm ở bucket RIÊNG TƯ (`storage_key`, mỗi lần lưu một key mới); dòng này chỉ giữ key hiện hành,
-- `facts` (số trang, tên nhân vật, số lần dùng từng opcode, số khối: JrInspector đọc lúc lưu) để chấm mà không mở lại file, và `version` tăng mỗi lần lưu (lệch version là 409, không ghi đè lặng lẽ).
-- Dữ liệu của em: xoá theo học sinh và trung tâm (ON DELETE CASCADE). File trên bucket đi theo: trigger bên dưới đưa key vào stage_file_trash (V88, bảng dọn dùng chung với Sân khấu Khối: chỉ là
-- danh sách key, không gắn với loại dự án) mỗi khi một dòng bị xoá (kể cả xoá dây chuyền).
CREATE TABLE jr_projects (
    student_id  uuid         NOT NULL,
    center_id   uuid         NOT NULL,
    activity_id uuid         NOT NULL,
    storage_key varchar(200) NOT NULL,
    size_bytes  bigint       NOT NULL,
    facts       jsonb        NOT NULL,
    version     integer      DEFAULT 1 NOT NULL,
    updated_at  timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_jr_projects PRIMARY KEY (student_id, center_id, activity_id),
    CONSTRAINT fk_jr_projects_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_jr_projects_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT ux_jr_projects_key UNIQUE (storage_key),
    CONSTRAINT ck_jr_projects_version CHECK (version >= 1),
    CONSTRAINT ck_jr_projects_size CHECK (size_bytes > 0)
);

COMMENT ON TABLE jr_projects IS 'Dự án Sân khấu Bé của học sinh: file moov-jr v1 (JSON) ở bucket riêng tư, facts do JrInspector đọc lúc lưu, version kiểm tranh chấp.';

-- Dòng dự án bị xoá (học sinh hay trung tâm bị xoá, dọn dữ liệu theo hạn lưu giữ): file là dữ liệu do trẻ em tạo, phải đi theo. Trigger chạy cả với ON DELETE CASCADE, nên mọi đường xoá đều để lại dấu
-- cho StageFileJanitor (dùng chung với Sân khấu Khối; key không còn dòng nào ở stage_projects hay jr_projects giữ thì file bị xoá). Chỉ DELETE: UPDATE đổi file thì service tự đặt file cũ vào danh sách.
CREATE FUNCTION jr_projects_trash_file() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (OLD.storage_key, now()) ON CONFLICT (storage_key) DO UPDATE SET delete_after = LEAST(stage_file_trash.delete_after, now());
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_jr_projects_trash_file BEFORE DELETE ON jr_projects FOR EACH ROW EXECUTE FUNCTION jr_projects_trash_file();

INSERT INTO platform_settings (key, value) VALUES
    ('jr.max_project_bytes', '10485760'),
    ('jr.saves_per_minute', '12'),
    ('jr.submits_per_hour', '30'),
    ('jr.starter_uploads_per_hour', '30');

-- Huy hiệu chặng Sân khấu Bé: CODE_JR, trao MỘT lần khi em đạt điểm tối đa ở một bài BLOCK_JR (cùng mẫu V89).
ALTER TABLE student_badges DROP CONSTRAINT ck_student_badges_badge;
ALTER TABLE student_badges ADD CONSTRAINT ck_student_badges_badge CHECK (badge IN
    ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3', 'ARENA_CHAMPION',
     'CODE_ROBOT', 'CODE_STAGE', 'CODE_APP', 'CODE_TEXT', 'CODE_JR'));
ALTER TABLE shop_items DROP CONSTRAINT ck_shop_items_badge;
ALTER TABLE shop_items ADD CONSTRAINT ck_shop_items_badge CHECK (required_badge IS NULL OR required_badge IN
    ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3', 'ARENA_CHAMPION',
     'CODE_ROBOT', 'CODE_STAGE', 'CODE_APP', 'CODE_TEXT', 'CODE_JR'));
