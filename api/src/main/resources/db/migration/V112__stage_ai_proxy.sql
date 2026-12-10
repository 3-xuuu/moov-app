-- Nhóm 11, K9: proxy AI cho extension `text2speech` và `translate` của Sân khấu Khối (bài B8) và khối `Translator` của Xưởng App. Iframe của bộ chạy không ra được mạng, nên cửa sổ cha
-- của app học sinh hỏi api (POST /api/student/stage/speech và /translate), api gọi ai-service. Không có bảng mới: không lưu chữ hay giọng nói nào (chỉ bộ đếm ở rate_limits).
INSERT INTO platform_settings (key, value) VALUES
    -- Công tắc riêng của từng tính năng (cùng kiểu ai.code_debug_enabled). Mặc định TẮT: Moov trả tiền TTS và dịch, và ai-service chưa có endpoint TTS.
    ('ai.stage_speech_enabled', 'false'),
    ('ai.stage_translate_enabled', 'false'),
    -- Số lượt mỗi em mỗi phút (cả đọc to lẫn dịch). Hoạt hình song ngữ đọc từng câu một, vài chục câu mỗi phút là quá đủ.
    ('stage_ai.per_minute', '12'),
    -- Số lượt mỗi em mỗi ngày (ngày theo múi giờ trung tâm).
    ('stage_ai.per_day', '150'),
    -- Số lượt mỗi IP mỗi phút (cả lớp học thường chung một IP). Riêng, không dính khoá IP của gợi ý và chấm phát âm.
    ('stage_ai.ip_per_minute', '120'),
    -- Trần độ dài MỘT đoạn chữ gửi AI (ký tự). Câu hội thoại ngắn; đây là trần chi phí và trần cho chữ em gõ vào.
    ('stage_ai.max_chars', '200'),
    -- Ngôn ngữ nhận (mã hai chữ, cách nhau dấu phẩy): ngôn ngữ học của em theo đặc tả. Ai-service có thể nhận ít hơn (LANGUAGE_NOT_SUPPORTED).
    ('stage_ai.languages', '"vi,en,ja,ko,zh"');
