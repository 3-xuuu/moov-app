-- Học sinh bấm "AI chấm bài" ở bài viết luyện tập trong bài học. Công tắc riêng với công tắc chấm nháp của giáo viên, mặc định TẮT: bật sau khi đã báo phụ huynh.
INSERT INTO platform_settings (key, value) VALUES ('ai.writing_practice_enabled', 'false'), ('ai.cost_writing', '2');

ALTER TABLE ai_requests DROP CONSTRAINT ck_ai_requests_feature;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_feature CHECK (feature IN ('HINT', 'PRONUNCIATION', 'CODE_DEBUG', 'BUDDY', 'LOOKUP', 'WRITING_PRACTICE'));
