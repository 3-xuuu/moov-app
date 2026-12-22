-- Một lượt AI tạo hay dịch cả khoá đủ cho khoá 3 chương x 20 bài học x 5 bài tập (chủ dự án yêu cầu 22/12):
--   300 bài tập + 3 bài kiểm tra cuối chương (tối đa 20 câu mỗi bài) = 360 cho lượt tạo khoá;
--   thêm đề chứng chỉ (tối đa 50 câu, trần content.max_activities_per_lesson) = 410 khi dịch cả khoá.
-- Vẫn dưới content.max_activities_per_course (500). Chỉ nâng: Moov đã đặt cao hơn thì giữ nguyên.
UPDATE platform_settings SET value = '450', updated_at = now()
 WHERE key = 'ai.studio_course_max_activities' AND (value #>> '{}')::integer < 450;
