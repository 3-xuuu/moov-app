-- V72 (B27): AI Code Debugger. Một tính năng AI mới của học sinh: `CODE_DEBUG` (giải thích lỗi mã và chỉ ra dòng lỗi, không đưa lời giải), cùng đường đi với gợi ý và chấm
-- phát âm (AiPipeline: công tắc, phụ huynh, IP, giờ nghỉ, trần ngày, trừ credit, hoàn khi lỗi). Công tắc `ai.code_debug_enabled` đã có từ V60 (mặc định tắt vì ai-service chưa
-- có `POST /api/moov-app/code/debug`).
ALTER TABLE ai_requests DROP CONSTRAINT ck_ai_requests_feature;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_feature CHECK (feature IN ('HINT', 'PRONUNCIATION', 'CODE_DEBUG'));
-- Giá mỗi lượt (AI Credit). Gợi ý 1, chấm phát âm 2; tìm lỗi mã đọc cả mã nên 2.
INSERT INTO platform_settings (key, value) VALUES ('ai.cost_code_debug', '2');
