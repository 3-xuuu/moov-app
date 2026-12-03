-- Học sinh chọn ngôn ngữ học của một khoá nhiều ngôn ngữ (V83). NULL là chưa chọn: app dùng ngôn ngữ app của em (students.locale) nếu khoá có, không thì ngôn ngữ gốc.
-- Một dòng quyền học cho mỗi (học sinh, trung tâm, khoá) nên đổi ngôn ngữ không đụng tới mã, tiến độ hay XP (khoá theo activity_id và course_id).
ALTER TABLE enrollments ADD COLUMN language varchar(2);
ALTER TABLE enrollments ADD CONSTRAINT ck_enrollments_language CHECK (language IS NULL OR language IN ('en', 'vi'));
COMMENT ON COLUMN enrollments.language IS 'Ngôn ngữ học sinh chọn cho khoá này (en, vi); NULL là chưa chọn.';

-- Ngôn ngữ chốt lúc BẮT ĐẦU một lần thi: đổi ngôn ngữ giữa chừng không làm đề đổi chữ và chấm lệch (đáp án điền từ đổi theo ngôn ngữ). NULL là ngôn ngữ gốc của khoá.
ALTER TABLE exam_attempts ADD COLUMN language varchar(2);
ALTER TABLE exam_attempts ADD CONSTRAINT ck_exam_attempts_language CHECK (language IS NULL OR language IN ('en', 'vi'));
COMMENT ON COLUMN exam_attempts.language IS 'Ngôn ngữ chữ của đề lúc bắt đầu lần thi; NULL là ngôn ngữ gốc.';
