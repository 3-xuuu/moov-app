-- Tài khoản nhận tiền của trung tâm (Nhóm 11, K2). Hiện chỉ loại BANK_QR (chuyển khoản VietQR, xác nhận tay); VNPAY, PayPal, Stripe riêng của trung tâm
-- thêm ở K10 (cột khoá bí mật mã hoá thêm lúc đó, không đặt trước). Số tài khoản ngân hàng là thông tin CÔNG KHAI (hiện cho người trả tiền
-- ở trang thanh toán), không phải bí mật. Mỗi trung tâm tối đa một tài khoản mỗi loại.
CREATE TABLE center_payment_accounts (
    id             uuid        NOT NULL DEFAULT gen_random_uuid(),
    center_id      uuid        NOT NULL,
    kind           varchar(12) NOT NULL,
    bank_code      varchar(16),
    bank_bin       char(6),
    account_number varchar(19),
    account_name   varchar(60),
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_center_payment_accounts PRIMARY KEY (id),
    CONSTRAINT fk_center_payment_accounts_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ux_center_payment_accounts_kind UNIQUE (center_id, kind),
    CONSTRAINT ck_center_payment_accounts_kind CHECK (kind IN ('BANK_QR')),
    CONSTRAINT ck_center_payment_accounts_bank CHECK (kind <> 'BANK_QR' OR (
        bank_code IS NOT NULL AND bank_bin ~ '^[0-9]{6}$' AND account_number ~ '^[0-9]{6,19}$' AND account_name IS NOT NULL))
);
COMMENT ON TABLE center_payment_accounts IS 'Tài khoản nhận tiền của trung tâm cho cửa hàng khoá. BANK_QR: ngân hàng (bank_code, bank_bin của danh sách VietQR), số tài khoản và tên chủ tài khoản, công khai ở trang thanh toán.';

-- Đơn chuyển khoản CHỤP tài khoản nhận tiền lúc tạo: trung tâm đổi tài khoản sau đó thì QR của đơn đang chờ vẫn trỏ tới tài khoản người mua đã được thấy
-- (không âm thầm đổi nơi nhận tiền của một đơn đã hiện ra). Chỉ đơn BANK_QR có.
ALTER TABLE course_orders ADD COLUMN transfer_bank_name varchar(60);
ALTER TABLE course_orders ADD COLUMN transfer_bank_bin char(6);
ALTER TABLE course_orders ADD COLUMN transfer_account_no varchar(19);
ALTER TABLE course_orders ADD COLUMN transfer_account_name varchar(60);
ALTER TABLE course_orders ADD CONSTRAINT ck_course_orders_transfer CHECK (provider <> 'BANK_QR' OR (
    transfer_bank_name IS NOT NULL AND transfer_bank_bin IS NOT NULL AND transfer_account_no IS NOT NULL AND transfer_account_name IS NOT NULL)) NOT VALID;
-- NOT VALID: đơn BANK_QR tạo ở K1a (trước khi có chụp tài khoản) không có cột chụp; ràng buộc chỉ áp cho đơn mới, đơn cũ không hiện QR (pendingTransfer trả null).

INSERT INTO platform_settings (key, value) VALUES ('payment.bank_account_changes_per_hour', '10');
