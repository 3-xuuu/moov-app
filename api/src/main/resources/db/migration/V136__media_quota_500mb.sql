-- Hạn mức ảnh và audio mỗi trung tâm giảm từ 2GB xuống 500MB (chủ dự án yêu cầu 19/12).
-- Chỉ đổi khi còn đúng giá trị mặc định cũ: nếu Moov admin đã tự đặt một mức khác thì giữ nguyên mức đó.
-- Trung tâm đang dùng quá 500MB không mất file nào; họ chỉ không tải thêm được tới khi xoá bớt (MediaStore chặn khi used + size > quota).
UPDATE platform_settings SET value = '524288000' WHERE key = 'storage.quota_bytes' AND value = '2147483648';
