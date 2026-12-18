-- Avatar chọn miễn phí (khác trang phục ở cửa hàng, phải mua): em chọn một trong bộ avatar có sẵn lúc mới vào, đổi lúc nào cũng được, không cần cấp độ hay XP.
-- Khoá avatar kiểm ở api (Gamification.AVATARS), không CHECK ở DB để thêm avatar mới không phải làm migration.
ALTER TABLE student_stats ADD COLUMN avatar varchar(32);
COMMENT ON COLUMN student_stats.avatar IS 'Khoá avatar miễn phí em đã chọn (vd kid-girl-pigtails); NULL là chưa chọn.';
