-- Luật thi dùng được ở MỌI đề (Nhóm 12, lát E): bỏ ràng buộc "có luật thì phải có vai trò" của V100. Vai trò (CHECKPOINT, MOCK, CERT) chỉ còn để khoá khung khoá bán lẻ.
-- Luật vẫn chỉ có ở bài học EXAM.
ALTER TABLE lessons DROP CONSTRAINT ck_lessons_exam_rules;
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_exam_rules CHECK (exam_rules IS NULL OR kind = 'EXAM');
COMMENT ON COLUMN lessons.exam_rules IS 'Luật thi: {passScore, maxAttempts, waitHours, minLessonsDone, requiresMock, passMode, passCount, shuffleQuestions, shuffleOptions, showAnswers, scoreCounts}. Dùng được ở mọi đề EXAM, không cần exam_role (V115).';
