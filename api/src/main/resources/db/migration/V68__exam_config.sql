-- V68 (B25): cấu hình riêng của đề thi IELTS/TOEIC. Chỉ bài học EXAM có.
--
-- section_minutes: giờ làm riêng từng phần theo THỨ TỰ làm bài, dạng mảng [{"name": "Listening", "minutes": 30}, {"name": "Reading", "minutes": 60}] (mảng, không phải object: jsonb
--   không giữ thứ tự khoá). Có thì đề làm lần lượt từng phần, mỗi phần một đồng hồ riêng và hết giờ phần nào là
--   khoá phần đó (như đề thật); tổng giờ các phần là time_limit_minutes. NULL là đề chạy một đồng hồ chung như trước.
-- score_scale: IELTS_BAND (band 0 đến 9, bước 0,5), TOEIC_SCALED (điểm thang theo phần, bội của 5) hoặc NONE (chỉ điểm thô).
-- score_table: bảng quy đổi điểm thô sang điểm thang của từng phần: {"Listening": [{"min": 0, "score": 0}, {"min": 5, "score": 1.5}, ...]}. Điểm thô của phần nhận điểm
--   thang của dòng có min lớn nhất không vượt điểm thô. Phần Writing không cần bảng: điểm do giáo viên chấm. Đội nội dung cung cấp bảng.
-- CHECK không đọc được bảng khác nên "phần có trong đề" được kiểm lúc xuất bản (CoursePublishService).
ALTER TABLE lessons ADD COLUMN section_minutes jsonb;
ALTER TABLE lessons ADD COLUMN score_scale varchar(16) DEFAULT 'NONE' NOT NULL;
ALTER TABLE lessons ADD COLUMN score_table jsonb;
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_score_scale CHECK (score_scale IN ('NONE', 'IELTS_BAND', 'TOEIC_SCALED'));
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_exam_config CHECK (kind = 'EXAM' OR (section_minutes IS NULL AND score_table IS NULL AND score_scale = 'NONE'));
