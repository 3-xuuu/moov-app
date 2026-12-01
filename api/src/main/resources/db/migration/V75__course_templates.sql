-- C2 (nhóm 6b): mẫu khoá học thay Kho Moov. Mẫu là KHUNG TRỐNG (chương, bài học, mục tiêu, gợi ý loại bài tập), không có nội dung bài: trung tâm dùng mẫu để dựng
-- khoá nháp rồi tự điền hoặc nhờ AI điền. Khoá kho cũ (center_courses) giữ nguyên, vẫn học được tới hết hạn mã.

-- Mẫu do Moov admin soạn. outline cùng hình với dàn bài AI (content.CourseOutlines): title, description, modules[].lessons[] {title, objective, plan[] {type, topic}}.
-- Chỉ mẫu có published_at mới hiện cho trung tâm; ẩn mẫu là đặt published_at về NULL (khoá đã dựng từ mẫu không bị ảnh hưởng).
CREATE TABLE course_templates (
    id               uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    title            varchar(200) NOT NULL,
    description      varchar(2000),
    world            varchar(20)  NOT NULL,
    teaching_language varchar(2)  DEFAULT 'en' NOT NULL,
    levels           text[]       DEFAULT '{}' NOT NULL,
    outline          jsonb        NOT NULL,
    published_at     timestamptz,
    created_by       uuid         NOT NULL,
    created_at       timestamptz  DEFAULT now() NOT NULL,
    updated_at       timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_course_templates_world FOREIGN KEY (world) REFERENCES worlds(slug),
    CONSTRAINT fk_course_templates_created_by FOREIGN KEY (created_by) REFERENCES staff_users(id),
    CONSTRAINT ck_course_templates_title CHECK (length(btrim(title)) > 0),
    CONSTRAINT ck_course_templates_teaching_language CHECK (teaching_language IN ('en', 'vi')),
    CONSTRAINT ck_course_templates_levels CHECK (cardinality(levels) <= 6)
);

CREATE INDEX ix_course_templates_published ON course_templates (published_at) WHERE published_at IS NOT NULL;

COMMENT ON TABLE course_templates IS 'Mẫu khoá học (khung trống) do Moov admin soạn; trung tâm dùng để dựng khoá nháp.';

-- Gợi ý của mẫu cho từng bài học: mảng {type, topic} (như plan của dàn bài AI). Chỉ Studio thấy: KHÔNG vào snapshot xuất bản và không bao giờ tới học sinh.
ALTER TABLE lessons ADD COLUMN plan jsonb;
COMMENT ON COLUMN lessons.plan IS 'Gợi ý loại bài tập từ mẫu khoá học; chỉ hiện trong Studio, không vào snapshot.';
