-- Nhóm 15 (luyện nói, luyện viết): bài học nói mình thuộc hệ thi nào để trang chọn đề xếp nhóm. {skill: WRITING|SPEAKING, system: MOVERS|FLYERS|KET|PET|IELTS|TOEIC,
-- variant: ACADEMIC|GENERAL|null}. Để null thì lúc đọc suy từ dạng đề của bài viết trong bài. Giá trị bên trong do api kiểm (content.PracticeSet); DB chỉ giữ hình dạng.
ALTER TABLE lessons ADD COLUMN practice_set jsonb;
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_practice_set CHECK (practice_set IS NULL OR jsonb_typeof(practice_set) = 'object');

COMMENT ON COLUMN lessons.practice_set IS 'Hệ thi của bài học ở trang luyện nói, luyện viết. Vào bản xuất bản (snapshot 18); null thì suy từ rubric của bài viết.';
