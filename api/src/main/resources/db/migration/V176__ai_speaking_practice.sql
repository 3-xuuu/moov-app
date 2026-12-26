-- Học sinh bấm "AI chấm bài nói" ở câu nói tự do (TALK) trong bài học thường. Công tắc riêng, mặc định TẮT: bật sau khi đã báo phụ huynh và máy chấm được nghiệm thu.
-- IELTS, TOEIC cần bật thêm công tắc thứ hai: ai-service hiện trả 400 RUBRIC_NOT_SUPPORTED cho hai hệ này.
INSERT INTO platform_settings (key, value) VALUES
    ('ai.speaking_practice_enabled', 'false'),
    ('ai.speaking_practice_ielts_toeic_enabled', 'false'),
    ('ai.cost_speaking_cambridge', '8'),
    ('ai.cost_speaking_ielts', '12'),
    ('ai.cost_speaking_toeic', '12'),
    ('ai.free_speaking_per_code', '1');

-- 'SPEAKING_PRACTICE' dài 17 ký tự, cột cũ chỉ 16.
ALTER TABLE ai_requests ALTER COLUMN feature TYPE varchar(24);
ALTER TABLE ai_free_turns_archive ALTER COLUMN feature TYPE varchar(24);
ALTER TABLE ai_requests DROP CONSTRAINT ck_ai_requests_feature;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_feature CHECK (feature IN ('HINT', 'PRONUNCIATION', 'CODE_DEBUG', 'BUDDY', 'LOOKUP', 'LOOKUP_SPEECH', 'WRITING_PRACTICE', 'SPEAKING_PRACTICE'));
