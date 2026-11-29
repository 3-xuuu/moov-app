-- V69 (B25): đề thi làm từng phần và chấm bài viết. Module learning.
--
-- sections_closed: phần nào học sinh đã bấm "sang phần kế" TRƯỚC khi hết giờ phần đó: {"0": "<giờ DB>", ...} (khoá là số thứ tự phần, bắt đầu từ 0). Phần hết giờ mà không ai
-- bấm thì không có dòng ở đây: server suy ra phần hiện tại lúc đọc từ giờ bắt đầu, giờ của từng phần và các dòng này (không có job nền, như hết giờ cả đề). Đề không chia phần
-- (đề cũ, hay không đặt giờ theo phần) luôn để `{}`.
ALTER TABLE exam_attempts ADD COLUMN sections_closed jsonb DEFAULT '{}'::jsonb NOT NULL;

-- Điểm bài viết (WRITING) do giáo viên chấm: một dòng cho mỗi (lần thi, bài viết). score theo thang của đề (IELTS band 0 đến 9 bước 0,5; thang khác 0 đến 495). Học sinh thấy
-- điểm và nhận xét trong kết quả. Khoá ngoại tới lần thi (xoá cùng lần thi), không tới bài tập (bài có thể bị xoá khỏi bản nháp). graded_by là nhân sự, không phải học sinh.
CREATE TABLE exam_writing_grades (
    attempt_id  uuid          NOT NULL,
    activity_id uuid          NOT NULL,
    score       numeric(5, 1) NOT NULL,
    comment     varchar(2000),
    graded_by   uuid          NOT NULL,
    graded_at   timestamptz   DEFAULT now() NOT NULL,
    CONSTRAINT pk_exam_writing_grades PRIMARY KEY (attempt_id, activity_id),
    CONSTRAINT fk_exam_writing_grades_attempt FOREIGN KEY (attempt_id) REFERENCES exam_attempts(id) ON DELETE CASCADE,
    CONSTRAINT ck_exam_writing_grades_score CHECK (score >= 0 AND score <= 495)
);
COMMENT ON TABLE exam_writing_grades IS 'Điểm và nhận xét của giáo viên cho bài viết trong đề thi. Một dòng mỗi (lần thi, bài viết); chấm lại thì ghi đè.';
