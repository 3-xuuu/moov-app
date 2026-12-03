-- Môn của khoá học (3/12): quyết định các dạng bài GỢI Ý khi soạn và các dạng AI được sinh (content.CourseSubjects). Soạn tay vẫn thêm được dạng ngoài môn
-- ("Dạng khác"), nên đây không phải luật của bài tập. Khoá và mẫu cũ là GENERAL (mọi dạng, như trước).
ALTER TABLE courses ADD COLUMN subject varchar(16) DEFAULT 'GENERAL' NOT NULL;
ALTER TABLE courses ADD CONSTRAINT ck_courses_subject CHECK (subject IN ('LANGUAGE', 'MATH', 'SCIENCE', 'CODING', 'GENERAL'));

ALTER TABLE course_templates ADD COLUMN subject varchar(16) DEFAULT 'GENERAL' NOT NULL;
ALTER TABLE course_templates ADD CONSTRAINT ck_course_templates_subject CHECK (subject IN ('LANGUAGE', 'MATH', 'SCIENCE', 'CODING', 'GENERAL'));

COMMENT ON COLUMN courses.subject IS 'Môn: LANGUAGE (ngoại ngữ), MATH, SCIENCE, CODING (lập trình), GENERAL (tổng hợp). Chỉ để gợi ý dạng bài và cho AI; không vào bản xuất bản.';
