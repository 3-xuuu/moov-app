-- Khung phòng thi của khoá bán lẻ (Nhóm 11, K5a). Mỗi đề (bài học EXAM) có VAI TRÒ trong khung khoá: thử thách chặng (CHECKPOINT), thi thử (MOCK) hay thi chứng chỉ
-- (CERT), và LUẬT thi (điểm đạt, số lần, giờ chờ, điều kiện mở). Vai trò và luật nằm cùng cấu hình đề (thang điểm, giờ từng phần) và đi vào bản xuất bản, nên một lần thi
-- giữ đúng luật lúc nó bắt đầu. Bài học thường không có vai trò (null).
ALTER TABLE lessons ADD COLUMN exam_role varchar(12);
ALTER TABLE lessons ADD COLUMN exam_rules jsonb;
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_exam_role CHECK (exam_role IS NULL OR (kind = 'EXAM' AND exam_role IN ('CHECKPOINT', 'MOCK', 'CERT')));
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_exam_rules CHECK (exam_rules IS NULL OR exam_role IS NOT NULL);
COMMENT ON COLUMN lessons.exam_role IS 'Vai trò của đề trong khung khoá: CHECKPOINT (thử thách chặng), MOCK (thi thử), CERT (thi chứng chỉ). Null: đề thường.';
COMMENT ON COLUMN lessons.exam_rules IS 'Luật thi: {passScore, maxAttempts, waitHours, minLessonsDone, requiresMock}. Null: không giới hạn. Thi chứng chỉ được điền mặc định từ setting exam.cert_*.';

INSERT INTO platform_settings (key, value) VALUES
    ('exam.cert_pass_score', '70'),
    ('exam.cert_max_attempts', '3'),
    ('exam.cert_wait_hours', '24'),
    ('exam.cert_min_lessons_done', '16');
