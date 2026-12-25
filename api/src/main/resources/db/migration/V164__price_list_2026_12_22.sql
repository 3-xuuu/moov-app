-- Bảng giá 22/12/2026 (bản v5, chủ dự án chốt 25/12). Đơn, link trả tiền và gói đã mua giữ nguyên giá đã chụp lúc tạo.
-- WHY ghi đè không điều kiện (khác V81): giá đang chạy do Moov admin nhập tay ở /moov-admin/settings, bảng giá mới thay chính các giá đó.

-- Kim cương phụ huynh mua cho con: 299.000đ, 599.000đ, 999.000đ (11,99, 23,99, 39,99 USD).
UPDATE platform_settings
   SET value = '[{"credits": 2000, "vnd": 299000, "usd_cents": 1199}, {"credits": 5000, "vnd": 599000, "usd_cents": 2399}, {"credits": 10000, "vnd": 999000, "usd_cents": 3999}]'::jsonb
 WHERE key = 'ai.packs';

-- Gói lượt AI soạn bài: 10 code (250.000đ hoặc 10 USD).
UPDATE platform_settings SET value = '10' WHERE key = 'quota.ai_pack_credits';
-- Gói 1 GB dùng 12 tháng: 20 code (500.000đ hoặc 20 USD).
UPDATE platform_settings SET value = '20' WHERE key = 'quota.storage_pack_credits';
