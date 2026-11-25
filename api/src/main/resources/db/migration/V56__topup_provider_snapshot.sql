-- V56: mỗi đơn nạp chụp cổng, tiền tệ và số tiền nhỏ nhất (B21).
-- amount_vnd giữ lại cho báo cáo lịch sử và đơn AI Credit hiện tại; amount_minor là số đem so với cổng.
ALTER TABLE topup_orders ADD COLUMN currency varchar(3) DEFAULT 'VND' NOT NULL;
ALTER TABLE topup_orders ADD COLUMN amount_minor bigint;
ALTER TABLE topup_orders ADD COLUMN provider_ref varchar(100);

-- Đơn AI Credit và fixture cũ vẫn INSERT theo hợp đồng V19. Trong lúc chúng chưa có cổng riêng, chụp cùng VNPAY/VND.
CREATE FUNCTION topup_orders_provider_snapshot_default() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.amount_minor := COALESCE(NEW.amount_minor, NEW.amount_vnd * 100);
    NEW.provider_ref := COALESCE(NEW.provider_ref, replace(NEW.id::text, '-', ''));
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_topup_orders_provider_snapshot_default
BEFORE INSERT ON topup_orders FOR EACH ROW EXECUTE FUNCTION topup_orders_provider_snapshot_default();

UPDATE topup_orders
   SET amount_minor = amount_vnd * 100,
       provider_ref = replace(id::text, '-', '')
 WHERE amount_minor IS NULL OR provider_ref IS NULL;

ALTER TABLE topup_orders ALTER COLUMN amount_minor SET NOT NULL;
ALTER TABLE topup_orders ALTER COLUMN provider_ref SET NOT NULL;
ALTER TABLE topup_orders DROP CONSTRAINT ck_topup_orders_provider;
ALTER TABLE topup_orders ADD CONSTRAINT ck_topup_orders_provider CHECK (provider IN ('VNPAY', 'PAYPAL'));
ALTER TABLE topup_orders ADD CONSTRAINT ck_topup_orders_currency CHECK (currency IN ('VND', 'USD'));
ALTER TABLE topup_orders ADD CONSTRAINT ck_topup_orders_amount_minor CHECK (amount_minor > 0);

INSERT INTO platform_settings (key, value) VALUES ('topup.usd_cents_per_credit', '5');
