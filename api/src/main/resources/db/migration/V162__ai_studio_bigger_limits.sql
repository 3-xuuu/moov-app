-- Một lượt AI tạo khoá tối đa 100 bài học và 600 bài tập (chủ dự án yêu cầu 24/12). Trần cả khoá phải không thấp hơn trần một lượt.
-- Chỉ nâng: Moov đã đặt cao hơn thì giữ nguyên.
UPDATE platform_settings SET value = '600', updated_at = now()
 WHERE key IN ('content.max_activities_per_course', 'ai.studio_course_max_activities') AND (value #>> '{}')::integer < 600;
-- Trần tổng chữ nguồn một lượt 200.000 ký tự: ba giáo trình ~165.000 ký tự gộp một lượt vẫn đọc hết (chủ dự án yêu cầu 24/12).
UPDATE platform_settings SET value = '200000', updated_at = now()
 WHERE key = 'ai.studio_source_max_chars' AND (value #>> '{}')::integer < 200000;
