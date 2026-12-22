-- Thông báo cho đường dự án tốt nghiệp và chứng chỉ (22/12): em và phụ huynh có chuông (thêm loại mới), trung tâm nhận thư gộp và chưa báo bài nào thì staff_notified_at còn null.
ALTER TABLE student_notifications DROP CONSTRAINT ck_student_notifications_kind;
ALTER TABLE student_notifications ADD CONSTRAINT ck_student_notifications_kind CHECK (kind IN ('CONTENT_NEW', 'RANK_UP', 'COURSE_EXPIRING', 'STREAK_REMINDER',
    'CAPSTONE_SUBMITTED', 'CAPSTONE_APPROVED', 'CAPSTONE_RETURNED', 'CERTIFICATE_ELIGIBLE', 'CERTIFICATE_ISSUED', 'CERTIFICATE_RETURNED', 'CERTIFICATE_REVOKED'));

ALTER TABLE capstone_submissions ADD COLUMN staff_notified_at timestamptz;
-- Bài đã có từ trước không gửi bù.
UPDATE capstone_submissions SET staff_notified_at = now();
ALTER TABLE certificate_requests ADD COLUMN staff_notified_at timestamptz;
