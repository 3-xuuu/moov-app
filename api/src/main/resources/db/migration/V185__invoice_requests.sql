-- Yêu cầu xuất hoá đơn (docs/MOOV_APP_NHOM_16_MA_GIAM_GIA_HOA_DON.md, P2).

CREATE TABLE invoice_requests (
    id             uuid         DEFAULT gen_random_uuid() NOT NULL,
    seller         varchar(8)   NOT NULL,
    center_id      uuid         NOT NULL,
    order_kind     varchar(8)   NOT NULL,
    order_id       uuid         NOT NULL,
    order_ref      varchar(32)  NOT NULL,
    description    varchar(200) NOT NULL,
    currency       varchar(3)   NOT NULL,
    amount_minor   bigint       NOT NULL,
    discount_minor bigint       NOT NULL DEFAULT 0,
    buyer_type     varchar(8)   NOT NULL,
    country        varchar(2)   NOT NULL,
    locale         varchar(5)   NOT NULL,
    details_enc    bytea        NOT NULL,
    -- +1 mỗi lần người mua sửa: người bán xuất hay từ chối phải đúng bản đã xem.
    details_version integer     NOT NULL DEFAULT 1,
    status         varchar(10)  NOT NULL DEFAULT 'REQUESTED',
    paid_at        timestamptz,
    invoice_no     varchar(32),
    invoice_url    varchar(500),
    reject_reason  varchar(200),
    handled_by     uuid,
    handled_at     timestamptz,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_invoice_requests PRIMARY KEY (id),
    CONSTRAINT fk_invoice_requests_center_id FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_invoice_requests_handled_by FOREIGN KEY (handled_by) REFERENCES staff_users(id),
    CONSTRAINT ux_invoice_requests_order UNIQUE (order_kind, order_id),
    CONSTRAINT ck_invoice_requests_seller CHECK (seller IN ('MOOV', 'CENTER')),
    CONSTRAINT ck_invoice_requests_order_kind CHECK (order_kind IN ('TOPUP', 'COURSE')),
    CONSTRAINT ck_invoice_requests_owner CHECK ((seller = 'MOOV') = (order_kind = 'TOPUP')),
    CONSTRAINT ck_invoice_requests_currency CHECK (currency IN ('VND', 'USD')),
    CONSTRAINT ck_invoice_requests_buyer_type CHECK (buyer_type IN ('COMPANY', 'PERSONAL')),
    CONSTRAINT ck_invoice_requests_status CHECK (status IN ('REQUESTED', 'ISSUED', 'REJECTED')),
    CONSTRAINT ck_invoice_requests_issued CHECK (status <> 'ISSUED' OR (invoice_no IS NOT NULL AND paid_at IS NOT NULL))
);
-- Danh sách của người bán chỉ có đơn đã trả tiền.
CREATE INDEX ix_invoice_requests_seller ON invoice_requests (seller, center_id, paid_at DESC) WHERE paid_at IS NOT NULL;
COMMENT ON TABLE invoice_requests IS
    'Yêu cầu xuất hoá đơn, mỗi đơn hàng tối đa một. App chỉ nhận yêu cầu: người bán (Moov hay trung tâm) xuất ở phần mềm hoá đơn của họ rồi ghi số vào đây. '
    'Người bán chỉ thấy khi paid_at có giá trị. details_enc là JSON {name, taxCode, address, email, note} mã hoá AES-GCM (mã số thuế cá nhân là số định danh).';

CREATE TABLE invoice_center_settings (
    center_id  uuid        NOT NULL,
    enabled    boolean     NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_invoice_center_settings PRIMARY KEY (center_id),
    CONSTRAINT fk_invoice_center_settings_center_id FOREIGN KEY (center_id) REFERENCES centers(id)
);
COMMENT ON TABLE invoice_center_settings IS
    'Trung tâm có nhận yêu cầu xuất hoá đơn cho đơn mua khoá không. Không có dòng nào là đang nhận (mặc định bật).';

INSERT INTO platform_settings (key, value) VALUES
    ('invoice.enabled', 'true'),
    ('invoice.request_window_days', '7'),
    ('invoice.saves_per_hour', '10'),
    ('invoice.mails_per_recipient_per_hour', '10'),
    ('invoice.moov_notify_email', '""'),
    ('invoice.unpaid_keep_days', '30');
