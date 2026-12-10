-- Cổng thanh toán RIÊNG của trung tâm cho cửa hàng khoá (Nhóm 11, K10): VNPAY, PayPal, Stripe của chính trung tâm; tiền về thẳng tài khoản của họ, không qua Moov.
-- Cổng của Moov (V96, topup_orders kind = 'COURSE') giữ nguyên cho trung tâm bán lẻ của Moov (centers.shop_credit_exempt).

-- 1. center_payment_accounts: thêm ba loại cổng. Thông tin CÔNG KHAI (TmnCode, PayPal client id) lưu bản rõ; khoá BÍ MẬT lưu mã hoá AES-GCM
-- (PiiCipher, AAD gồm id trung tâm và loại), chỉ giải mã trong bộ nhớ khi ký hay gọi cổng. Cột *_last4 là 4 ký tự cuối để màn quản trị hiện "đã đặt ••••1234".
-- secret_enc: HashSecret (VNPAY), client secret (PayPal), restricted key rk_... (Stripe). webhook_secret_enc: signing secret whsec_... (chỉ Stripe).
ALTER TABLE center_payment_accounts DROP CONSTRAINT ck_center_payment_accounts_kind;
ALTER TABLE center_payment_accounts ADD CONSTRAINT ck_center_payment_accounts_kind CHECK (kind IN ('BANK_QR', 'VNPAY', 'PAYPAL', 'STRIPE'));
ALTER TABLE center_payment_accounts ADD COLUMN tmn_code varchar(32);
ALTER TABLE center_payment_accounts ADD COLUMN paypal_client_id varchar(160);
ALTER TABLE center_payment_accounts ADD COLUMN secret_enc bytea;
ALTER TABLE center_payment_accounts ADD COLUMN secret_last4 varchar(4);
ALTER TABLE center_payment_accounts ADD COLUMN webhook_secret_enc bytea;
ALTER TABLE center_payment_accounts ADD COLUMN webhook_secret_last4 varchar(4);
ALTER TABLE center_payment_accounts ADD COLUMN updated_by uuid;
ALTER TABLE center_payment_accounts ADD CONSTRAINT fk_center_payment_accounts_updated_by FOREIGN KEY (updated_by) REFERENCES staff_users(id);
ALTER TABLE center_payment_accounts ADD CONSTRAINT ck_center_payment_accounts_gateway CHECK (
    (kind = 'BANK_QR' AND tmn_code IS NULL AND paypal_client_id IS NULL AND secret_enc IS NULL AND webhook_secret_enc IS NULL)
    OR (kind = 'VNPAY' AND tmn_code ~ '^[A-Za-z0-9]{4,32}$' AND secret_enc IS NOT NULL AND paypal_client_id IS NULL AND webhook_secret_enc IS NULL)
    OR (kind = 'PAYPAL' AND paypal_client_id IS NOT NULL AND secret_enc IS NOT NULL AND tmn_code IS NULL AND webhook_secret_enc IS NULL)
    -- STRIPE: restricted key có ngay; signing secret của webhook có sau khi chủ trung tâm đăng ký URL webhook ở Stripe (chưa có thì chưa nhận tiền).
    OR (kind = 'STRIPE' AND secret_enc IS NOT NULL AND tmn_code IS NULL AND paypal_client_id IS NULL));
COMMENT ON COLUMN center_payment_accounts.secret_enc IS 'Khoá bí mật của cổng, AES-GCM (PiiCipher). KHÔNG BAO GIỜ trả ra API, log hay audit_log.';
COMMENT ON COLUMN center_payment_accounts.webhook_secret_enc IS 'Stripe signing secret của webhook, AES-GCM (PiiCipher). KHÔNG BAO GIỜ trả ra API, log hay audit_log.';

-- 2. Đơn cổng của đơn mua khoá qua cổng RIÊNG của trung tâm. Khác topup_orders (đơn của cổng Moov): đường IPN và webhook riêng, có mã trung tâm trong đường dẫn,
-- kiểm chữ ký bằng khoá của đúng trung tâm đó. Một đơn mua có tối đa MỘT đơn cổng đang chờ.
CREATE TABLE center_gateway_payments (
    id              uuid         NOT NULL DEFAULT gen_random_uuid(),
    center_id       uuid         NOT NULL,
    course_order_id uuid         NOT NULL,
    provider        varchar(8)   NOT NULL,
    currency        char(3)      NOT NULL,
    amount_minor    bigint       NOT NULL,
    status          varchar(10)  NOT NULL DEFAULT 'PENDING',
    provider_ref    varchar(128),
    checkout_url    text,
    transaction_no  varchar(64),
    failure_code    varchar(16),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    expires_at      timestamptz  NOT NULL,
    paid_at         timestamptz,
    CONSTRAINT pk_center_gateway_payments PRIMARY KEY (id),
    CONSTRAINT fk_center_gateway_payments_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_center_gateway_payments_order FOREIGN KEY (course_order_id) REFERENCES course_orders(id),
    CONSTRAINT ck_center_gateway_payments_provider CHECK (provider IN ('VNPAY', 'PAYPAL', 'STRIPE')),
    CONSTRAINT ck_center_gateway_payments_status CHECK (status IN ('PENDING', 'PAID', 'FAILED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT ck_center_gateway_payments_currency CHECK ((provider = 'VNPAY' AND currency = 'VND') OR (provider <> 'VNPAY' AND currency = 'USD')),
    CONSTRAINT ck_center_gateway_payments_amount CHECK (amount_minor > 0)
);
CREATE UNIQUE INDEX ux_center_gateway_payments_pending ON center_gateway_payments (course_order_id) WHERE status = 'PENDING';
CREATE INDEX ix_center_gateway_payments_order ON center_gateway_payments (course_order_id, created_at DESC);
CREATE INDEX ix_center_gateway_payments_center_provider ON center_gateway_payments (center_id, provider, status);
COMMENT ON TABLE center_gateway_payments IS 'Đơn cổng của đơn mua khoá qua cổng riêng của trung tâm (VNPAY, PayPal, Stripe). id là mã gửi cổng (vnp_TxnRef, custom_id, client_reference_id). Tiền về tài khoản của trung tâm.';

-- Đơn mua nhớ cổng thuộc ai lúc tạo: MOOV (topup_orders, cổng Moov) hay CENTER (center_gateway_payments, cổng riêng). Gửi lặp cùng requestId đi đúng đường cũ
-- dù sau đó trung tâm được đổi cờ shop_credit_exempt. NULL với đơn chuyển khoản và học thử.
ALTER TABLE course_orders ADD COLUMN gateway_owner varchar(6);
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_gateway_owner CHECK (gateway_owner IN ('MOOV', 'CENTER'));
-- Đơn cổng của Moov tạo ở K1b có provider VNPAY hay PAYPAL: gán MOOV cho chúng.
UPDATE course_orders SET gateway_owner = 'MOOV' WHERE provider IN ('VNPAY', 'PAYPAL');
COMMENT ON COLUMN course_orders.gateway_owner IS 'MOOV: đơn cổng ở topup_orders (cổng của Moov). CENTER: đơn cổng ở center_gateway_payments (cổng riêng của trung tâm). NULL: chuyển khoản hay học thử.';

-- Hạn mức và thời gian (AGENTS.md quy tắc 8: không hardcode).
INSERT INTO platform_settings (key, value) VALUES ('payment.center_gateway_changes_per_hour', '10');
-- Cổng riêng cho khách trả bao lâu: Stripe không cho hạn Checkout Session dưới 30 phút nên dùng 30 phút cho cả ba cổng.
INSERT INTO platform_settings (key, value) VALUES ('payment.center_gateway_window_minutes', '30');
-- Đổi hay gỡ khoá cổng bị chặn khi còn đơn chờ trả của cổng đó, tới chừng này phút SAU hạn thanh toán của đơn (khách còn trả trên link cũ, PayPal duyệt được hàng giờ, Stripe gọi lại webhook tới 3 ngày): mặc định 4320 phút (3 ngày).
INSERT INTO platform_settings (key, value) VALUES ('payment.center_gateway_key_lock_grace_minutes', '4320');
-- IPN VNPAY và webhook Stripe công khai: hạn mức theo IP, mỗi lượt giả mạo tốn một lần giải mã khoá.
INSERT INTO platform_settings (key, value) VALUES ('payment.center_webhooks_per_minute', '300');
-- Webhook Stripe có dấu thời gian cũ hơn chừng này giây bị từ chối (chống phát lại); Stripe khuyên 5 phút.
INSERT INTO platform_settings (key, value) VALUES ('payment.stripe_webhook_tolerance_seconds', '300');
