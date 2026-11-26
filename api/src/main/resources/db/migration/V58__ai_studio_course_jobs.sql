-- AI tạo cả khoá và dịch khoá (B19b, 26/11): thêm ba loại job vào ai_studio_jobs, dùng chung worker, khoá và chỉ mục "mỗi trung tâm một job chạy một lúc".
--   OUTLINE: gọi ai-service lập dàn bài (chương, bài học, kế hoạch bài tập); kết quả ở result.outline. Chưa có khoá nào.
--   COURSE: từ dàn bài đã sửa, sinh từng bài tập; xong thì giáo viên "Tạo khoá" (result.applied là id khoá vừa tạo).
--   TRANSLATE: dịch từng bài của một khoá (course_id là khoá nguồn); xong thì tạo khoá mới đã dịch (result.applied).
-- Vì thế course_id và lesson_id không còn bắt buộc, trừ job GENERATE (sinh bài cho một bài học).
ALTER TABLE ai_studio_jobs ALTER COLUMN course_id DROP NOT NULL;
ALTER TABLE ai_studio_jobs ALTER COLUMN lesson_id DROP NOT NULL;
ALTER TABLE ai_studio_jobs DROP CONSTRAINT ck_ai_studio_jobs_kind;
ALTER TABLE ai_studio_jobs ADD CONSTRAINT ck_ai_studio_jobs_kind CHECK (kind IN ('GENERATE', 'OUTLINE', 'COURSE', 'TRANSLATE'));
ALTER TABLE ai_studio_jobs ADD CONSTRAINT ck_ai_studio_jobs_scope CHECK (kind <> 'GENERATE' OR (course_id IS NOT NULL AND lesson_id IS NOT NULL));
ALTER TABLE ai_studio_jobs ADD CONSTRAINT ck_ai_studio_jobs_translate_course CHECK (kind <> 'TRANSLATE' OR course_id IS NOT NULL);

-- Hai trần riêng cho việc cả khoá (Moov trả tiền AI): số lượt tạo khoá hoặc dịch khoá mỗi ngày mỗi trung tâm, và số bài tập tối đa của một lượt.
-- Con số là giả định chờ đo chi phí thật ở usage_daily của ai-service.
INSERT INTO platform_settings (key, value) VALUES
    ('ai.studio_course_jobs_per_day', '3'),
    ('ai.studio_course_max_activities', '100');
