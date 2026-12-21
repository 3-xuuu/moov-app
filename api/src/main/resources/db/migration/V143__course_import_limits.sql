-- Hạn mức của endpoint nhập khoá do AI dựng (plan docs/MOOV_APP_NHAP_KHOA_AI_PLAN.md, lát I5), đọc từ platform_settings để Moov admin chỉnh (AGENTS.md quy tắc 8).
-- Nhập thật dựng cả khoá trong một transaction (nặng); kiểm thử (dryRun) chỉ đọc nên cho nhiều hơn. Cả hai tính theo trung tâm.
INSERT INTO platform_settings (key, value) VALUES
    ('content.imports_per_hour', '20'),
    ('content.import_checks_per_hour', '120'),
    -- Thời gian tối đa MỘT lần gọi nhập được dùng để kéo media từ ai-service (khoá lớn có hàng trăm ảnh); hết giờ thì trả 503 và lần gọi lại kéo tiếp phần còn lại.
    ('content.import_media_pull_seconds', '240');

-- Số đếm của bản nháp lúc nhập (chương, bài học, bài tập, media): gọi lại cùng draft_id trả đúng các số đó, để ai-service đối chiếu được cả khi lần gọi đầu bị mất phản hồi.
ALTER TABLE course_imports ADD COLUMN counts jsonb;
COMMENT ON COLUMN course_imports.counts IS 'Số đếm của bản nháp lúc nhập: {modules, lessons, activities, media}. Trả lại khi gọi lại cùng draft_id.';
