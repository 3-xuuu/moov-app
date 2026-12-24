-- Chủ dự án chốt 24/12: tiền Google TTS không quá 10% tiền thu từ trung tâm. Chirp 3 HD 30 USD / 1 triệu ký tự, nên 3.000 ký tự tốn 0,09 USD:
-- 9% của 1 credit nước ngoài (1 USD), khoảng 9,5% của 1 credit Việt Nam (25.000đ, tỷ giá 26.300). Giá cũ 10.000 ký tự / credit là khoảng 32%.
-- Đơn đã tạo giữ giá đã chụp (read_aloud_orders.chars_per_credit); ký tự dư đã trả vẫn dùng được nguyên số.
UPDATE platform_settings SET value = '3000' WHERE key = 'read_aloud.chars_per_credit';
-- Tra từ / dịch: 5 lượt miễn phí mỗi em mỗi ngày, sau đó mỗi lượt tốn ai.cost_lookup Kim cương.
UPDATE platform_settings SET value = '5' WHERE key = 'ai.lookup_free_daily';
