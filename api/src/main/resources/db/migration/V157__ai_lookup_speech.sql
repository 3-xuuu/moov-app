-- V157: nút Nghe của popup tra từ đọc bằng giọng Google qua ai-service (trước đây là giọng của máy).
INSERT INTO platform_settings (key, value) VALUES
    -- Trần lượt Nghe mỗi em mỗi ngày, mọi trung tâm. Miễn phí cho em, nhưng mỗi ký tự tính vào hạn mức Google của Moov.
    ('ai.lookup_speech_daily_cap', '100');
