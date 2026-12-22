-- Số file tài liệu tối đa mỗi lượt AI lập dàn bài cả khoá hay tạo đề thi (AGENTS.md quy tắc 8). Tổng dung lượng vẫn là 30MB.
INSERT INTO platform_settings (key, value) VALUES ('ai.studio_source_max_files', '5');
-- Nguồn hỏng (file scan, link chết) chưa tạo job nên được trả lại lượt trong ngày, tối đa ngần ấy lần mỗi trung tâm mỗi ngày.
INSERT INTO platform_settings (key, value) VALUES ('ai.studio_source_refunds_per_day', '20');
