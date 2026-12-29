-- Bản AI chấm nháp do hệ thống tự tạo lúc em nộp đề thì không có người bấm.
ALTER TABLE ai_writing_drafts ALTER COLUMN created_by DROP NOT NULL;
