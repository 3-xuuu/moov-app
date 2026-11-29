-- G0b (plan GĐ3): công tắc AI theo TỪNG tính năng. `ai.enabled` (V47) vẫn là công tắc tổng; mỗi lượt AI của học sinh còn phải qua công tắc của đúng tính năng đó
-- (AiPipeline, bước 1). Lý do: ai-service chưa có endpoint chấm phát âm, nên bật `ai.enabled` để mở gợi ý thì bài luyện nói trả AI_FAILED (và hoàn credit) mỗi lượt.
-- Muốn mở tính năng nào thì bật đúng công tắc đó, không phụ thuộc bên AI đã xong những endpoint còn lại hay chưa.

-- Gợi ý Auto-Hint: ai-service đã có endpoint (26/11), nên mặc định bật. Vẫn cần `ai.enabled` bật mới có tác dụng.
INSERT INTO platform_settings (key, value) VALUES ('ai.hint_enabled', 'true');
-- Chấm phát âm: mặc định TẮT cho tới khi ai-service có endpoint (plan GĐ3 mục 7, điểm 1). Tắt thì nhiệm vụ "luyện nói" cũng ẩn (Quests.board).
INSERT INTO platform_settings (key, value) VALUES ('ai.pronunciation_enabled', 'false');
-- AI Code Debugger (B27): chưa có tính năng, công tắc có sẵn để B27 dùng ngay. Mặc định tắt vì ai-service chưa có `POST /api/moov-app/code/debug`.
INSERT INTO platform_settings (key, value) VALUES ('ai.code_debug_enabled', 'false');
