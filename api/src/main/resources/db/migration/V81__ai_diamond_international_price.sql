-- Kim cương bán được ở nước ngoài bằng PayPal (USD). Trung tâm có billing_country VN trả VNPAY (VND), nước khác trả PayPal (USD), như nạp credit của trung tâm.

-- Gói Kim cương có thêm giá USD (usd_cents, tuỳ chọn): gói không có usd_cents thì chưa bán ở nước ngoài. Chỉ thêm giá cho bộ gói mặc định của V46 còn nguyên:
-- gói Moov admin đã tự chỉnh thì giữ nguyên (không âm thầm ghi đè).
UPDATE platform_settings
   SET value = '[{"credits": 100, "vnd": 79000, "usd_cents": 349}, {"credits": 300, "vnd": 219000, "usd_cents": 899}, {"credits": 1000, "vnd": 649000, "usd_cents": 2599}]'::jsonb
 WHERE key = 'ai.packs'
   AND value = '[{"credits": 100, "vnd": 79000}, {"credits": 300, "vnd": 219000}, {"credits": 1000, "vnd": 649000}]'::jsonb;

-- Link trả tiền chụp cả giá USD lúc tạo (cổng nào dùng do nước của trung tâm lúc bấm "Trả tiền"). Null nếu gói chưa có giá USD.
ALTER TABLE ai_pay_links ADD COLUMN amount_usd_cents bigint;
ALTER TABLE ai_pay_links ADD CONSTRAINT ck_ai_pay_links_usd CHECK (amount_usd_cents IS NULL OR amount_usd_cents > 0);

-- Ngoại lệ có chủ đích của "sổ chỉ ghi thêm": UPDATE dưới đây chỉ điền hai cột MỚI cho dòng PURCHASE cũ (amount_minor = amount_vnd x 100), không đổi delta,
-- số dư hay khoá chống lặp của dòng nào.
-- Sổ Kim cương ghi số tiền thật đã thu theo tiền tệ của đơn: amount_minor (VND x 100, hoặc cent USD) và currency. amount_vnd chỉ còn có ở đơn VND.
ALTER TABLE ai_credit_ledger ADD COLUMN currency varchar(3);
ALTER TABLE ai_credit_ledger ADD COLUMN amount_minor bigint;
UPDATE ai_credit_ledger SET currency = 'VND', amount_minor = amount_vnd * 100 WHERE entry_type = 'PURCHASE';
ALTER TABLE ai_credit_ledger DROP CONSTRAINT ck_ai_credit_ledger_amount;
ALTER TABLE ai_credit_ledger ADD CONSTRAINT ck_ai_credit_ledger_amount CHECK (
    (entry_type = 'PURCHASE') = (amount_minor IS NOT NULL)
    AND (currency IS NULL) = (amount_minor IS NULL)
    AND (amount_minor IS NULL OR amount_minor > 0)
    AND (currency IS NULL OR currency IN ('VND', 'USD'))
    AND ((currency = 'VND') = (amount_vnd IS NOT NULL) OR currency IS NULL)
    AND (amount_vnd IS NULL OR amount_vnd > 0));
