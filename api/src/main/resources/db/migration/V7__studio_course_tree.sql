-- V7: Studio tuần 3, cây khoá học và xuất bản (plan mục 4.8, lộ trình tuần 3).
-- Mới có Course > Module > Lesson. Bảng activities và các loại bài thêm ở tuần 4 cùng editor và player của chúng.
-- Bảng media_assets (upload ảnh, audio, quota) thêm ở migration sau, khi làm bucket riêng tư.

-- ─── Khoá học: mô tả và dấu mốc xuất bản ───────────────────────────────────────────────────
-- updated_at tăng mỗi lần sửa cây nháp (module, lesson, tên khoá). published_at là lúc bấm "Xuất bản" gần nhất.
-- "Có thay đổi chưa xuất bản" = published_at IS NULL OR updated_at > published_at: không cần so từng bảng.
ALTER TABLE courses
    ADD COLUMN description  varchar(2000),
    ADD COLUMN published_at timestamptz;

-- ─── Module (cấp 2) ────────────────────────────────────────────────────────────────────────
-- position bắt đầu từ 1. UNIQUE hoãn tới cuối transaction để đổi thứ tự bằng một câu UPDATE
-- (hai dòng đổi chỗ cho nhau sẽ trùng position giữa chừng).
-- center_id lặp lại ở mọi bảng con để mọi truy vấn lọc được theo trung tâm mà không cần JOIN (AGENTS.md, mục Truy vấn).
CREATE TABLE course_modules (
    id         uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id  uuid         NOT NULL,
    course_id  uuid         NOT NULL,
    title      varchar(200) NOT NULL,
    position   integer      NOT NULL,
    created_at timestamptz  DEFAULT now() NOT NULL,
    updated_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_course_modules_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_course_modules_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT ux_course_modules_position UNIQUE (course_id, position) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT ck_course_modules_title CHECK (length(btrim(title)) > 0),
    CONSTRAINT ck_course_modules_position CHECK (position > 0)
);

CREATE INDEX ix_course_modules_center ON course_modules (center_id, course_id);

-- ─── Lesson (cấp 3) ────────────────────────────────────────────────────────────────────────
-- kind: STANDARD hoặc EXAM (đề thi có giờ đếm ngược, chia phần theo kỹ năng: làm ở tuần 5).
-- course_id lặp lại để kiểm tra "bài thuộc khoá này" bằng một điều kiện.
CREATE TABLE lessons (
    id         uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id  uuid         NOT NULL,
    course_id  uuid         NOT NULL,
    module_id  uuid         NOT NULL,
    title      varchar(200) NOT NULL,
    kind       varchar(16)  DEFAULT 'STANDARD' NOT NULL,
    position   integer      NOT NULL,
    created_at timestamptz  DEFAULT now() NOT NULL,
    updated_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_lessons_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_lessons_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT fk_lessons_module FOREIGN KEY (module_id) REFERENCES course_modules(id),
    CONSTRAINT ux_lessons_position UNIQUE (module_id, position) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT ck_lessons_title CHECK (length(btrim(title)) > 0),
    CONSTRAINT ck_lessons_kind CHECK (kind IN ('STANDARD', 'EXAM')),
    CONSTRAINT ck_lessons_position CHECK (position > 0)
);

CREATE INDEX ix_lessons_center ON lessons (center_id, course_id);

-- ─── Bản đã xuất bản ───────────────────────────────────────────────────────────────────────
-- "Xuất bản" chụp cả cây khoá thành JSON bất biến. Học sinh chỉ đọc bản này, không thấy bản đang sửa dở.
-- Không bao giờ UPDATE hay DELETE dòng ở đây: tiến độ học (tuần 4) trỏ vào id của module, lesson trong snapshot.
-- version tăng từ 1 theo từng khoá. UNIQUE chặn hai lần xuất bản song song ra cùng một số.
CREATE TABLE course_versions (
    id           uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id    uuid         NOT NULL,
    course_id    uuid         NOT NULL,
    version      integer      NOT NULL,
    snapshot     jsonb        NOT NULL,
    published_by uuid         NOT NULL,
    published_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_course_versions_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_course_versions_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT fk_course_versions_published_by FOREIGN KEY (published_by) REFERENCES staff_users(id),
    CONSTRAINT ux_course_versions_version UNIQUE (course_id, version),
    CONSTRAINT ck_course_versions_version CHECK (version > 0)
);

CREATE INDEX ix_course_versions_center ON course_versions (center_id, course_id);

-- Trần kích thước cây, để một tài khoản không tạo hàng triệu dòng (Studio là nơi duy nhất người dùng tạo dòng không giới hạn).
INSERT INTO platform_settings (key, value) VALUES
    ('content.max_modules_per_course', '50'),
    ('content.max_lessons_per_module', '100');
