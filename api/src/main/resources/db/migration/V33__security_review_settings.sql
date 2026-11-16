-- Hai setting từ rà soát bảo mật 16/11. Moov admin đổi được.
--
-- media.max_image_pixels: trần số điểm ảnh của ảnh tải lên Studio. Ảnh PNG khai 60.000×60.000 điểm nhưng nén còn vài MB lọt qua trần dung
-- lượng (media.max_image_bytes), rồi trình duyệt của học sinh phải giải mã cả ảnh khi hiện bài và hết RAM trên điện thoại. Api đọc kích
-- thước từ phần đầu file (không giải mã). 16 triệu điểm ảnh = 4000×4000 (cùng mức với trần của logo, hai hằng số riêng).
--
-- device.center_reset_hours: một học sinh chỉ được trung tâm reset thiết bị một lần mỗi ngần ấy giờ. Thiết bị gắn với tài khoản dùng
-- chung mọi trung tâm: lặp lại việc reset đá học sinh khỏi máy ở trung tâm khác và xoá bộ đếm giới hạn máy.
INSERT INTO platform_settings (key, value) VALUES
    ('media.max_image_pixels', '16000000'),
    ('device.center_reset_hours', '24');
