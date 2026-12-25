-- V172 (Nhóm 15): loại bài TALK (nói tự do). Em đọc đề hay xem tranh rồi nói; bản ghi chỉ ở máy em, server không nhận âm thanh và không chấm. Nội dung nằm trong activities.content JSONB
-- như mọi loại bài, tiến độ "đã làm" ghi như bài viết luyện tập. (V169 đến V171 thuộc nhánh khác.)
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE', 'CODE_TEXT', 'APP_BUILDER',
                    'BLOCK_STAGE', 'BLOCK_JR', 'TALK'));
