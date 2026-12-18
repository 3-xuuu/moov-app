-- Làm lại bài thì lấy điểm CAO NHẤT (lần 1, lần 2... đều được chấm và tính): `best_points` là số điểm cao nhất em từng đạt ở bài tập này.
-- XP của lần làm lại chỉ là phần chênh so với `best_points` cũ, nên làm đi làm lại cùng một điểm không cày được XP.
-- DEFAULT 0 chỉ để câu INSERT cũ (không nêu cột) không hỏng; code luôn ghi giá trị thật.
ALTER TABLE activity_progress ADD COLUMN best_points integer NOT NULL DEFAULT 0;

-- Dòng cũ: điểm cao nhất trong các lần nộp đã lưu; không có thì lấy điểm lần đầu.
UPDATE activity_progress p
   SET best_points = COALESCE((SELECT max(a.points_earned) FROM activity_attempts a
                                WHERE a.student_id = p.student_id AND a.center_id = p.center_id AND a.activity_id = p.activity_id), p.first_points);

ALTER TABLE activity_progress ADD CONSTRAINT ck_activity_progress_best_points CHECK (best_points >= 0);
COMMENT ON COLUMN activity_progress.best_points IS 'Điểm cao nhất em từng đạt ở bài tập này (mọi lần làm); XP lần làm lại = phần chênh so với giá trị này.';
