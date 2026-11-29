-- V71 (B27): loại bài CODE_TEXT (lập trình Python/JavaScript bằng chữ). Nội dung nằm trong activities.content (JSONB) như mọi loại bài; chỉ thêm giá trị vào ck_activities_type.
-- Server không chạy mã của học sinh: mã chạy ở trình duyệt, server so đầu ra em gửi với đầu ra mong đợi.
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE', 'CODE_TEXT'));
