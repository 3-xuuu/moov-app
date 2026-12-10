-- Nhóm 11, K9a: phụ huynh bật cảm biến cho Xưởng App (nghiêng, la bàn, đếm bước, vị trí, quét mã, giọng nói).
-- Mặc định TẮT: cảm biến, mic và vị trí chạy trên máy của em và là dữ liệu của trẻ em, nên chỉ chạy khi phụ huynh chủ động bật bằng PIN.
-- Dữ liệu cảm biến không bao giờ gửi về server; cột này chỉ là công tắc đồng ý.
ALTER TABLE student_parent_settings ADD COLUMN sensors_enabled boolean DEFAULT false NOT NULL;
COMMENT ON COLUMN student_parent_settings.sensors_enabled IS 'Phụ huynh cho phép Xưởng App của em dùng cảm biến (mặc định tắt)';
