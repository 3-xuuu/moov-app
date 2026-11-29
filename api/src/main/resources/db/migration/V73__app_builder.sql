-- V73 (B28): Xưởng App kiểu App Inventor. Loại bài APP_BUILDER (dự án mẫu, rubric, ảnh và âm thanh của bài nằm trong activities.content JSONB như mọi loại bài), dự án của
-- từng học sinh (app_projects) và mã chạy thử trên máy thứ hai (app_preview_codes). Module `workshop`.
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE', 'CODE_TEXT', 'APP_BUILDER'));

-- Dự án của một em cho một bài tập APP_BUILDER ở một trung tâm. `design` và `blocks` là JSON đã qua kiểm chặt (AppProjects: tối đa 200 KB, 100 thành phần, 500 khối). `version`
-- tăng mỗi lần ghi: ghi kèm version lệch là 409 (hai tab, hai máy cùng sửa; không ghi đè lặng lẽ). Dữ liệu của em: xoá theo học sinh và trung tâm (ON DELETE CASCADE).
CREATE TABLE app_projects (
    student_id  uuid        NOT NULL,
    center_id   uuid        NOT NULL,
    activity_id uuid        NOT NULL,
    design      jsonb       NOT NULL,
    blocks      jsonb       NOT NULL,
    version     integer     DEFAULT 1 NOT NULL,
    updated_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_app_projects PRIMARY KEY (student_id, center_id, activity_id),
    CONSTRAINT fk_app_projects_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_app_projects_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT ck_app_projects_version CHECK (version >= 1)
);

-- Mã chạy thử MV-XXXX, sống 10 phút. Máy thứ hai phải đăng nhập CÙNG tài khoản rồi nhập mã; mã chỉ mở dự án của đúng em đó ở đúng bài đó. Không giành chỗ "máy đang học".
CREATE TABLE app_preview_codes (
    code        varchar(7)  NOT NULL,
    student_id  uuid        NOT NULL,
    center_id   uuid        NOT NULL,
    course_id   uuid        NOT NULL,
    activity_id uuid        NOT NULL,
    expires_at  timestamptz NOT NULL,
    created_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_app_preview_codes PRIMARY KEY (code),
    CONSTRAINT fk_app_preview_codes_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_app_preview_codes_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE
);

CREATE INDEX ix_app_preview_codes_student ON app_preview_codes (student_id, center_id, expires_at);
CREATE INDEX ix_app_preview_codes_expires ON app_preview_codes (expires_at);
