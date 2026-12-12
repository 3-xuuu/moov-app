-- Học thử miễn phí: một lần MỖI CON (chủ dự án chốt 12/12), trước là một lần mỗi email.
-- Con được nhận ra bằng tên gõ ở form học thử (không phân biệt hoa thường và khoảng trắng hai đầu); để trống thì tính là một con không tên.
-- Mọi dòng cũ vẫn hợp lệ: khoá mới chỉ thêm một cột vào khoá cũ.
DROP INDEX ux_course_orders_trial;
CREATE UNIQUE INDEX ux_course_orders_trial ON course_orders (center_id, product_id, buyer_email_bi, lower(btrim(coalesce(child_name, ''))))
    WHERE kind = 'TRIAL' AND status <> 'CANCELLED';
