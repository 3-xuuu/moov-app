-- V93 (Nhóm 10, H1): gợi ý AI cho bài dự án (Xưởng App, Sân khấu Khối, Sân khấu Bé). Đi đường gợi ý sẵn có (tính năng HINT của AiPipeline, công tắc
-- ai.hint_enabled, giá ai.cost_hint, giáo viên bật Auto-Hint từng bài, chỉ sau lần nộp chưa đạt). Công tắc riêng mặc định TẮT vì ai-service chưa có loại prompt cho dự
-- án (activities/hint chỉ nhận MCQ, FILL_BLANK, NUMERIC): bật khi ai-service nhận `student_answer.project`. Tắt thì app ẩn khung gợi ý của bài dự án.
INSERT INTO platform_settings (key, value) VALUES ('ai.project_hint_enabled', 'false');
