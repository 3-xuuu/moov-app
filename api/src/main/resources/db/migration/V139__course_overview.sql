-- Giới thiệu khoá (trang phụ huynh và trang giới thiệu trong app dùng chung một nguồn): chủ đề và "sau chặng này, bé có thể" của từng chặng,
-- cùng ba danh sách có cấu trúc của khoá. Chữ marketing, KHÔNG nằm trong bản xuất bản: sửa là có hiệu lực ngay, không phải xuất bản lại.
-- Số liệu (số chặng, số bài, số dự án, điểm đạt, số bài tối thiểu) KHÔNG lưu ở đây: tính từ cây khoá và luật thi, chữ chỉ chứa chỗ giữ chỗ
-- {lessonsTotal} {projectsTotal} {minLessons} {passScore} {maxAttempts} {waitHours} để server điền.
ALTER TABLE course_modules
    ADD COLUMN theme   varchar(120),
    ADD COLUMN outcome varchar(240);
ALTER TABLE module_texts
    ADD COLUMN theme   varchar(120),
    ADD COLUMN outcome varchar(240);

ALTER TABLE courses ADD COLUMN overview jsonb;
ALTER TABLE course_texts ADD COLUMN overview jsonb;

-- {badges: tối đa 2 nhãn của khoá (ngoài nhãn tuổi), skills: tối đa 5, certificate: tối đa 4, parentTools: tối đa 4}; mỗi phần tử {title, body}.
ALTER TABLE courses ADD CONSTRAINT ck_courses_overview CHECK (overview IS NULL OR (
    jsonb_typeof(overview) = 'object'
    AND (NOT overview ? 'badges' OR (jsonb_typeof(overview -> 'badges') = 'array' AND jsonb_array_length(overview -> 'badges') <= 2))
    AND (NOT overview ? 'skills' OR (jsonb_typeof(overview -> 'skills') = 'array' AND jsonb_array_length(overview -> 'skills') <= 5))
    AND (NOT overview ? 'certificate' OR (jsonb_typeof(overview -> 'certificate') = 'array' AND jsonb_array_length(overview -> 'certificate') <= 4))
    AND (NOT overview ? 'parentTools' OR (jsonb_typeof(overview -> 'parentTools') = 'array' AND jsonb_array_length(overview -> 'parentTools') <= 4))));
ALTER TABLE course_texts ADD CONSTRAINT ck_course_texts_overview CHECK (overview IS NULL OR jsonb_typeof(overview) = 'object');

COMMENT ON COLUMN courses.overview IS 'Giới thiệu khoá: {badges[], skills[], certificate[], parentTools[]}, phần tử {title, body}. Chỗ giữ chỗ {lessonsTotal} {projectsTotal} {minLessons} {passScore} {maxAttempts} {waitHours} do server điền từ cây khoá và luật thi; thiếu số thì bỏ phần tử đó.';
COMMENT ON COLUMN course_texts.overview IS 'Bản dịch của courses.overview: cùng khoá và cùng số phần tử mỗi mảng; khác số phần tử thì không dùng (phát chữ gốc).';
COMMENT ON COLUMN course_modules.theme IS 'Chủ đề của chặng ("Sân khấu & chuyển động"); null thì ẩn.';
COMMENT ON COLUMN course_modules.outcome IS 'Câu "Sau chặng này, bé có thể…" của chặng; null thì ẩn.';
