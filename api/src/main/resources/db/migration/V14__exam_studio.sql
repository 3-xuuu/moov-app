-- V14: Studio cho đề thi (plan mục 4.8, tuần 5, lát B4a): giờ làm bài của bài học EXAM, phần (kỹ năng) của từng bài tập,
-- và loại bài WRITING (chỉ dùng trong đề thi: lưu bài, không chấm).
--
-- lessons.time_limit_minutes: bắt buộc với EXAM, NULL với STANDARD. Bài EXAM có từ trước (chưa có giờ) lấy 30 phút, cùng giá
-- trị mặc định của setting exam.default_minutes; giáo viên sửa lại ở Studio.
ALTER TABLE lessons ADD COLUMN time_limit_minutes integer;
UPDATE lessons SET time_limit_minutes = 30 WHERE kind = 'EXAM';
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_time_limit
    CHECK ((kind = 'EXAM' AND time_limit_minutes BETWEEN 1 AND 300) OR (kind = 'STANDARD' AND time_limit_minutes IS NULL));

-- activities.section: tên phần (kỹ năng) trong đề thi, ví dụ "Listening", "Reading". Điểm đề thi tính theo phần. Chỉ dùng trong
-- bài học EXAM (service kiểm tra, vì CHECK không đọc được bảng khác); bài tập EXAM không đặt phần thì vào phần chung (NULL).
ALTER TABLE activities ADD COLUMN section varchar(60);
ALTER TABLE activities ADD CONSTRAINT ck_activities_section CHECK (section IS NULL OR length(btrim(section)) > 0);

ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING'));

INSERT INTO platform_settings (key, value) VALUES ('exam.default_minutes', '30');
