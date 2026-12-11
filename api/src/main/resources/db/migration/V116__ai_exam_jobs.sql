-- AI tạo trọn đề thi (Nhóm 12, lát X): thêm loại job EXAM vào ai_studio_jobs, dùng chung worker, khoá và chỉ mục "mỗi trung tâm một job chạy một lúc".
--   EXAM: sinh ngân hàng câu (gấp 2 đến 3 lần số câu mỗi lần thi, chia theo độ khó) cho MỘT đề mới; course_id là khoá đích; xong thì giáo viên "Tạo đề" (result.applied là id bài học đề).
ALTER TABLE ai_studio_jobs DROP CONSTRAINT ck_ai_studio_jobs_kind;
ALTER TABLE ai_studio_jobs ADD CONSTRAINT ck_ai_studio_jobs_kind CHECK (kind IN ('GENERATE', 'OUTLINE', 'COURSE', 'TRANSLATE', 'TTS', 'EXAM'));
ALTER TABLE ai_studio_jobs ADD CONSTRAINT ck_ai_studio_jobs_exam_course CHECK (kind <> 'EXAM' OR course_id IS NOT NULL);
