-- V152: học sinh bôi đen chữ ở trang học để tra từ / dịch (tính năng AI `LOOKUP`).
-- Lượt miễn phí và trần ngày đếm từ chính ai_requests (chung mọi trung tâm, ngày theo ai.daily_cap_zone), KHÔNG dùng ai.cooldown_seconds hay ai.daily_cap.
ALTER TABLE ai_requests DROP CONSTRAINT ck_ai_requests_feature;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_feature CHECK (feature IN ('HINT', 'PRONUNCIATION', 'CODE_DEBUG', 'BUDDY', 'LOOKUP'));
-- Tra chữ đã ở ngôn ngữ đích: lượt xong (DONE) nhưng trả lại Kim cương, nên `refunded` không còn chỉ đi với FAILED.
ALTER TABLE ai_requests DROP CONSTRAINT ck_ai_requests_refund;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_refund CHECK (NOT refunded OR (status IN ('FAILED', 'DONE') AND credits > 0));

-- Đếm lượt trong ngày của một em ở mọi trung tâm.
CREATE INDEX ix_ai_requests_lookup_day ON ai_requests (student_id, created_at) WHERE feature = 'LOOKUP';
-- Chữ em chọn và bản dịch chỉ giữ vài phút để gửi lại cùng requestId; AiMaintenance xoá `view` theo chỉ mục này (dòng đã xoá rời khỏi chỉ mục).
CREATE INDEX ix_ai_requests_lookup_view ON ai_requests (finished_at) WHERE feature = 'LOOKUP' AND jsonb_exists(result, 'view');

INSERT INTO platform_settings (key, value) VALUES
    -- Mặc định TẮT: bật sau khi thử xong trên prod.
    ('ai.lookup_enabled', 'false'),
    -- Lượt miễn phí mỗi em mỗi ngày; quá thì mỗi lượt tốn ai.cost_lookup Kim cương (em phải đồng ý trước).
    ('ai.lookup_free_daily', '30'),
    -- Trần cứng mỗi em mỗi ngày, gồm cả lượt trả tiền.
    ('ai.lookup_daily_cap', '100'),
    ('ai.cost_lookup', '1');
