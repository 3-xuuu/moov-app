-- V13: loại bài DIALOGUE (plan mục 4.8, tuần 5, lát B3): hội thoại theo kịch bản, học sinh chọn câu trả lời ở từng lượt của mình.
-- Chỉ thêm giá trị vào ck_activities_type; nội dung nằm trong activities.content (JSONB) như mọi loại bài.
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE'));
