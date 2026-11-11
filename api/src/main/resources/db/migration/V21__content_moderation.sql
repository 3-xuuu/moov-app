-- V21: Moov admin gỡ nội dung khi có khiếu nại (B10, plan mục 4.8 và 4.10).
-- Khoá học bị gỡ là xoá MỀM: còn bản xuất bản, mã đã phát và báo cáo cũ, nên không xoá dòng. Các truy vấn phát khoá,
-- phát mã và danh sách Studio phải lọc removed_at IS NULL. Media bị gỡ là xoá thật (dòng + file + quota), xem
-- MediaStore.removeForModeration.
ALTER TABLE courses ADD COLUMN removed_at timestamptz;

-- Lọc khoá đã gỡ khỏi Studio và kho; partial index chỉ chứa khoá còn dùng.
CREATE INDEX ix_courses_live ON courses (center_id) WHERE removed_at IS NULL;
