-- V67 (B25): loại bài PASSAGE (bài đọc hay bài nghe kèm tối đa 15 câu con, cho đề IELTS/TOEIC). Nội dung nằm trong activities.content (JSONB) như mọi loại bài.
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE'));
