-- Cửa hàng khoá (Nhóm 11, K1; docs/MOOV_APP_NHOM_11_BAN_KHOA_LAP_TRINH.md mục 3.2 và 3.3).
-- Phụ huynh mua khoá của một trung tâm; đơn đã trả tiền tự tạo một mã kích hoạt và gửi qua email.

-- Trung tâm bán lẻ của Moov không trừ credit khi mã được tạo từ đơn đã thu tiền. Chỉ Moov admin đặt cờ này
-- (PATCH /api/moov-admin/centers/{id}/shop-credit-exempt); mặc định mọi trung tâm trả credit như mã thường.
ALTER TABLE centers ADD COLUMN shop_credit_exempt boolean DEFAULT false NOT NULL;
COMMENT ON COLUMN centers.shop_credit_exempt IS
    'Trung tâm bán lẻ của Moov: mã tạo từ đơn mua khoá KHÔNG trừ credit (credit_per_code của lô là 0). Chỉ Moov admin đặt.';

-- Lô tạo tự động từ đơn mua không có nhân viên tạo: created_by trống, thay bằng source_ref ("shop-order:<id>").
-- Không có khoá ngoại tới bảng của module shop: code không biết gì về cửa hàng, chỉ giữ chuỗi nguồn để truy vết.
ALTER TABLE code_batches ALTER COLUMN created_by DROP NOT NULL;
ALTER TABLE code_batches ADD COLUMN source_ref varchar(80);
ALTER TABLE code_batches ADD CONSTRAINT ck_code_batches_creator CHECK (created_by IS NOT NULL OR source_ref IS NOT NULL);
COMMENT ON COLUMN code_batches.source_ref IS 'Nguồn của lô khi không có nhân viên tạo, ví dụ shop-order:<uuid>. Truy vết, không phải khoá ngoại.';

-- Lô nhiều khoá (Combo): course_id của lô là khoá chính (hiện ở danh sách lô), các khoá còn lại nằm ở đây.
-- Kích hoạt mã của lô này cấp quyền học cho TẤT CẢ khoá (ActivationService), cùng một hạn.
CREATE TABLE code_batch_extra_courses (
    batch_id  uuid NOT NULL,
    course_id uuid NOT NULL,
    CONSTRAINT pk_code_batch_extra_courses PRIMARY KEY (batch_id, course_id),
    CONSTRAINT fk_code_batch_extra_courses_batch FOREIGN KEY (batch_id) REFERENCES code_batches(id),
    CONSTRAINT fk_code_batch_extra_courses_course FOREIGN KEY (course_id) REFERENCES courses(id)
);
COMMENT ON TABLE code_batch_extra_courses IS 'Các khoá phụ của lô nhiều khoá (Combo). Khoá chính ở code_batches.course_id.';

CREATE TABLE course_products (
    id               uuid         DEFAULT gen_random_uuid() NOT NULL,
    center_id        uuid         NOT NULL,
    sku              varchar(40)  NOT NULL,
    kind             varchar(8)   NOT NULL,
    name             varchar(120) NOT NULL,
    description      varchar(500),
    duration_months  integer      NOT NULL,
    price_vnd        bigint       NOT NULL,
    list_price_vnd   bigint,
    price_usd_cents  integer,
    active           boolean      DEFAULT false NOT NULL,
    sort_order       integer      DEFAULT 0 NOT NULL,
    created_at       timestamptz  DEFAULT now() NOT NULL,
    updated_at       timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_course_products PRIMARY KEY (id),
    CONSTRAINT fk_course_products_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ux_course_products_sku UNIQUE (center_id, sku),
    CONSTRAINT ck_course_products_kind CHECK (kind IN ('SINGLE', 'COMBO')),
    CONSTRAINT ck_course_products_sku CHECK (sku ~ '^[A-Za-z0-9_-]{1,40}$'),
    CONSTRAINT ck_course_products_duration CHECK (duration_months IN (1, 3, 6, 9, 12)),
    CONSTRAINT ck_course_products_price CHECK (price_vnd BETWEEN 5000 AND 500000000),
    CONSTRAINT ck_course_products_list CHECK (list_price_vnd IS NULL OR list_price_vnd >= price_vnd),
    CONSTRAINT ck_course_products_usd CHECK (price_usd_cents IS NULL OR price_usd_cents BETWEEN 100 AND 10000000)
);
CREATE INDEX ix_course_products_center ON course_products (center_id, active, sort_order);
COMMENT ON TABLE course_products IS
    'Sản phẩm trung tâm bán cho phụ huynh: một khoá (SINGLE) hoặc nhiều khoá (COMBO) với một giá và một thời hạn.';
COMMENT ON COLUMN course_products.list_price_vnd IS 'Giá niêm yết (gạch ngang), chỉ để hiện; giá thu là price_vnd.';

CREATE TABLE course_product_items (
    product_id uuid    NOT NULL,
    course_id  uuid    NOT NULL,
    position   integer NOT NULL,
    CONSTRAINT pk_course_product_items PRIMARY KEY (product_id, course_id),
    CONSTRAINT fk_course_product_items_product FOREIGN KEY (product_id) REFERENCES course_products(id),
    CONSTRAINT fk_course_product_items_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT ux_course_product_items_position UNIQUE (product_id, position) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT ck_course_product_items_position CHECK (position >= 0)
);
COMMENT ON TABLE course_product_items IS 'Các khoá của sản phẩm theo thứ tự. Khoá đầu (position 0) là khoá chính của lô mã.';

-- Đơn mua. Email người mua là dữ liệu của gia đình học sinh: mã hoá AES-GCM, tra bằng blind index (AGENTS.md, quy tắc 7).
-- Giá, tên, thời hạn và danh sách khoá được CHỤP vào đơn lúc tạo: sửa sản phẩm sau đó không đổi đơn đã tạo.
CREATE TABLE course_orders (
    id                uuid         DEFAULT gen_random_uuid() NOT NULL,
    center_id         uuid         NOT NULL,
    product_id        uuid         NOT NULL,
    request_id        uuid         NOT NULL,
    ref               varchar(10)  NOT NULL,
    status            varchar(12)  DEFAULT 'PENDING' NOT NULL,
    provider          varchar(12)  NOT NULL,
    currency          varchar(3)   NOT NULL,
    amount_minor      bigint       NOT NULL,
    product_name      varchar(120) NOT NULL,
    duration_months   integer      NOT NULL,
    course_ids        jsonb        NOT NULL,
    buyer_email_enc   bytea        NOT NULL,
    buyer_email_bi    varchar(64)  NOT NULL,
    child_name        varchar(60),
    locale            varchar(5)   NOT NULL,
    access_token_hash varchar(64)  NOT NULL,
    terms_accepted_at timestamptz  NOT NULL,
    expires_at        timestamptz  NOT NULL,
    paid_at           timestamptz,
    confirmed_by      uuid,
    batch_id          uuid,
    code_id           uuid,
    created_at        timestamptz  DEFAULT now() NOT NULL,
    updated_at        timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_course_orders PRIMARY KEY (id),
    CONSTRAINT fk_course_orders_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_course_orders_product FOREIGN KEY (product_id) REFERENCES course_products(id),
    CONSTRAINT fk_course_orders_confirmed_by FOREIGN KEY (confirmed_by) REFERENCES staff_users(id),
    CONSTRAINT fk_course_orders_batch FOREIGN KEY (batch_id) REFERENCES code_batches(id),
    CONSTRAINT fk_course_orders_code FOREIGN KEY (code_id) REFERENCES activation_codes(id),
    CONSTRAINT ux_course_orders_request UNIQUE (center_id, request_id),
    CONSTRAINT ux_course_orders_ref UNIQUE (center_id, ref),
    CONSTRAINT ck_course_orders_status CHECK (status IN ('PENDING', 'PAID', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_course_orders_provider CHECK (provider IN ('BANK_QR', 'VNPAY', 'PAYPAL', 'STRIPE')),
    CONSTRAINT ck_course_orders_currency CHECK (currency IN ('VND', 'USD')),
    CONSTRAINT ck_course_orders_amount CHECK (amount_minor > 0),
    CONSTRAINT ck_course_orders_paid CHECK ((status = 'PAID') = (paid_at IS NOT NULL)),
    CONSTRAINT ck_course_orders_code CHECK (status = 'PAID' OR (code_id IS NULL AND batch_id IS NULL))
);
CREATE INDEX ix_course_orders_center ON course_orders (center_id, created_at DESC);
CREATE INDEX ix_course_orders_pending ON course_orders (expires_at) WHERE status = 'PENDING';
CREATE INDEX ix_course_orders_email ON course_orders (center_id, buyer_email_bi);
COMMENT ON TABLE course_orders IS
    'Đơn phụ huynh mua khoá. Đơn PAID có đúng một lô mã (batch_id) và một mã (code_id); khoá chống tạo mã thứ hai là request_id của lô = id đơn.';
COMMENT ON COLUMN course_orders.ref IS 'Mã đơn ngắn phụ huynh thấy và ghi vào nội dung chuyển khoản (6 ký tự, bỏ chữ dễ nhầm).';
COMMENT ON COLUMN course_orders.access_token_hash IS 'SHA-256 của token trình duyệt đã tạo đơn; token chỉ có ở cookie và ở response tạo đơn.';

-- Giới hạn của cửa hàng (platform_settings, Moov admin đổi được; AGENTS.md quy tắc 8).
INSERT INTO platform_settings (key, value) VALUES
    ('shop.max_products_per_center', '20'),
    ('shop.orders_per_hour_per_ip', '10'),
    ('shop.orders_per_day_per_email', '5'),
    ('shop.pending_order_hours', '72'),
    ('shop.public_reads_per_minute', '120');
