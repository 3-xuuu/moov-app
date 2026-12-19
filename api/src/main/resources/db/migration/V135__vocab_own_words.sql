-- Từ em tự thêm vào Sổ tay (vocab_entries.course_id = UUID toàn số không, xem Vocab.OWN_COURSE): trần số từ tự thêm của một em ở một trung tâm.
-- Từ tự thêm không tính vào nhiệm vụ "ôn từ hay sai" (em tự thêm rồi cố tình trả lời sai sẽ cày được thưởng).
INSERT INTO platform_settings (key, value) VALUES ('vocab.own_max', '200');
-- Số lần thêm, sửa, xoá từ tự thêm mỗi giờ của một em (chặn tự động hoá).
INSERT INTO platform_settings (key, value) VALUES ('vocab.own_writes_per_hour', '60');
