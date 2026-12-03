-- V85: trung tâm lưu trữ (ẩn) khoá học của mình.
-- Khác removed_at (V21, Moov admin gỡ vì khiếu nại): lưu trữ là việc của chính trung tâm và hoàn tác được. Khoá lưu trữ biến khỏi
-- danh sách Studio và form tạo lô mã, không phát mã mới và không sửa được (lockCourse từ chối), nhưng học sinh đã kích hoạt vẫn học
-- tới hết hạn mã, mã đã phát vẫn kích hoạt được (CourseCatalog.isLive không xét cột này), báo cáo cũ vẫn còn.
ALTER TABLE courses ADD COLUMN archived_at timestamptz;

CREATE INDEX ix_courses_archived ON courses (center_id) WHERE archived_at IS NOT NULL AND removed_at IS NULL;
