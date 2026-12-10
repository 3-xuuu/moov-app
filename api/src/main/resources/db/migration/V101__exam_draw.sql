-- Ngân hàng câu và bốc đề (Nhóm 11, K5b). Giáo viên gắn THẺ nhóm cho từng bài tập của đề và đặt luật bốc ("lấy n câu từ nhóm này") ở cấu hình đề (không đụng vào bài tập), nên đề
-- có thể chứa nhiều câu hơn số câu mỗi lần thi. Bài không gắn thẻ luôn có mặt. Mỗi lần thi bốc ngẫu nhiên MỘT lần lúc bắt đầu và lưu danh sách câu đã bốc (activity_ids): mở lại,
-- lưu nháp và chấm đều theo danh sách này. activity_ids null: lần thi cũ hay đề không có luật bốc, mọi bài của đề.
ALTER TABLE lessons ADD COLUMN exam_draw jsonb;
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_exam_draw CHECK (exam_draw IS NULL OR kind = 'EXAM');
ALTER TABLE exam_attempts ADD COLUMN activity_ids jsonb;
COMMENT ON COLUMN lessons.exam_draw IS 'Luật bốc đề: {tags: {<id bài tập>: <thẻ>}, rules: [{tag, count}]}. Bài không có thẻ luôn có mặt; thẻ không có luật thì lấy hết.';
COMMENT ON COLUMN exam_attempts.activity_ids IS 'Id các bài tập đã bốc cho lần thi này (mảng); null là mọi bài của đề.';
