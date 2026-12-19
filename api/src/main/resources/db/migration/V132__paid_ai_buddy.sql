-- Từ 19/12, Buddy, gợi ý và tìm lỗi mã đều tính phí Kim cương.
-- Giữ lại quyền học và đơn cũ làm lịch sử; sản phẩm đang bán không còn kèm lượt miễn phí.
UPDATE course_products
SET ai_buddy_included = false, ai_buddy_daily_cap = NULL
WHERE ai_buddy_included OR ai_buddy_daily_cap IS NOT NULL;

-- Giữ giá đang cấu hình nếu lớn hơn 0, khôi phục giá mặc định với tính năng từng đặt miễn phí.
UPDATE platform_settings
SET value = CASE WHEN key = 'ai.cost_hint' THEN '1'::jsonb ELSE '2'::jsonb END
WHERE key IN ('ai.cost_hint', 'ai.cost_code_debug', 'ai.cost_buddy') AND value = '0'::jsonb;

DELETE FROM platform_settings WHERE key = 'ai.buddy_included_daily_cap';
