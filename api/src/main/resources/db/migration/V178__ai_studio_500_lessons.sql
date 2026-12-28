-- Chủ dự án chốt 28/12: một lượt AI tạo khoá tới 500 bài học (5 bài tập mỗi bài), một khoá tới 2.000 bài học.
-- Chỉ nâng: Moov đã đặt cao hơn thì giữ nguyên.
UPDATE platform_settings SET value = '2500' WHERE key = 'ai.studio_course_max_activities' AND (value #>> '{}')::integer < 2500;
UPDATE platform_settings SET value = '10000' WHERE key = 'content.max_activities_per_course' AND (value #>> '{}')::integer < 10000;
INSERT INTO platform_settings (key, value) VALUES ('content.max_lessons_per_course', '2000');
