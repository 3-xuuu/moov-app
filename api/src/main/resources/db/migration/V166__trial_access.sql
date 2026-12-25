-- Quyền học từ mã HỌC THỬ không tính là "đã có khoá": từ 25/12 khoá còn hơn 7 ngày thì không mua lại, không kích hoạt thêm mã được (COURSE_ALREADY_OWNED),
-- nhưng em đang học thử một khoá phải mua được chính khoá đó. Module code không biết đơn hay sản phẩm, nên cờ đi theo lô mã tới quyền học, như ai_buddy_included.
ALTER TABLE code_batches ADD COLUMN trial boolean NOT NULL DEFAULT false;
ALTER TABLE enrollments ADD COLUMN trial boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN code_batches.trial IS 'Lô của đơn học thử (shop, kind TRIAL). Mã của nó cấp quyền học thử.';
COMMENT ON COLUMN enrollments.trial IS 'Lần cấp quyền gần nhất là mã học thử: còn hạn vẫn mua và kích hoạt gói trả tiền được. Kích hoạt mã thường thì về false.';

-- Đơn học thử đã có trước đây.
UPDATE code_batches b SET trial = true FROM course_orders o WHERE o.batch_id = b.id AND o.kind = 'TRIAL';
-- Quyền học: chỉ khi MỌI mã em đã kích hoạt cho khoá đó là mã học thử. Trước đây học thử cộng dồn được lên gói trả tiền còn hạn dài, nên không xét mỗi mã gần nhất.
UPDATE enrollments e SET trial = true
 WHERE (SELECT bool_and(b.trial) FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
         WHERE c.activated_by = e.student_id AND c.center_id = e.center_id AND c.status = 'ACTIVATED'
           AND (b.course_id = e.course_id OR EXISTS (SELECT 1 FROM code_batch_extra_courses x WHERE x.batch_id = b.id AND x.course_id = e.course_id)));
