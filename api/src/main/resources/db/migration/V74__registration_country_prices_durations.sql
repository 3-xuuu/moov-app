-- C1 (nhóm 6b, chủ dự án chốt 30/11): giá credit theo thị trường, thời hạn mã 1/3/6/9/12 tháng, bỏ chia doanh thu Kim cương.

-- Giá nạp credit: Việt Nam 25.000đ, nước khác 1 USD (100 cent). Chỉ thay giá còn là placeholder của V19 (1.000đ) và V56 (5 cent): giá Moov admin đã
-- tự chỉnh thì giữ nguyên (không âm thầm ghi đè).
UPDATE platform_settings SET value = '25000' WHERE key = 'topup.vnd_per_credit' AND value = '1000';
UPDATE platform_settings SET value = '100' WHERE key = 'topup.usd_cents_per_credit' AND value = '5';

-- Mã vẫn 1 credit cho mọi thời hạn. Chỉ THÊM hai mốc mới (1 và 9 tháng, 1 credit): giá đã có của 3, 6, 12 tháng giữ nguyên (vế phải của || thắng).
-- Lô cũ giữ giá đã chụp ở code_batches.credit_per_code.
UPDATE platform_settings
SET value = jsonb_build_object(
        'OWN', '{"1": 1, "9": 1}'::jsonb || (value -> 'OWN'),
        'LIBRARY', '{"1": 1, "9": 1}'::jsonb || (value -> 'LIBRARY'))
WHERE key = 'code.credit_cost';

ALTER TABLE code_batches DROP CONSTRAINT ck_code_batches_duration;
ALTER TABLE code_batches ADD CONSTRAINT ck_code_batches_duration CHECK (duration_months IN (1, 3, 6, 9, 12));

-- Moov giữ 100% tiền phụ huynh nạp Kim cương: không còn tỉ lệ chia. Các bảng doanh thu AI (center_ai_revenue, center_ai_revenue_ledger,
-- ai_payout_requests) KHÔNG xoá: sổ chỉ ghi thêm, giữ lịch sử. Đơn mới ghi center_share_percent = 0.
DELETE FROM platform_settings WHERE key IN ('ai.center_share_percent', 'ai.payout_min_vnd', 'ai.revenue_actions_per_hour');
