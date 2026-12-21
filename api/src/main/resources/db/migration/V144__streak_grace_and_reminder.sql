-- V144: chuỗi ngày học chịu được nghỉ tối đa `gamification.streak_grace_days` ngày (7) mới đứt, và mỗi ngày còn chuỗi mà em chưa học thì nhắc (thông báo trong app + email).
-- Trước đây chuỗi đứt ngay khi bỏ một ngày (tương đương grace = 1). `student_stats.streak_reminded_on` là ngày (theo múi giờ trung tâm) đã nhắc gần nhất:
-- job nhắc cập nhật nó bằng câu UPDATE có điều kiện nên chạy lại hay hai instance chạy cùng lúc cũng chỉ nhắc một lần mỗi ngày.
ALTER TABLE student_stats ADD COLUMN streak_reminded_on date;
COMMENT ON COLUMN student_stats.streak_reminded_on IS 'Ngày (múi giờ trung tâm) đã gửi nhắc giữ chuỗi gần nhất; NULL là chưa nhắc lần nào.';

ALTER TABLE student_notifications DROP CONSTRAINT ck_student_notifications_kind;
ALTER TABLE student_notifications ADD CONSTRAINT ck_student_notifications_kind CHECK (kind IN ('CONTENT_NEW', 'RANK_UP', 'COURSE_EXPIRING', 'STREAK_REMINDER'));

INSERT INTO platform_settings (key, value) VALUES
    ('gamification.streak_grace_days', '7'),
    ('gamification.streak_reminder_hour', '18');
