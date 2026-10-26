-- V1: bảng lõi của Moov App — docs/MOOV_APP_GIAI_DOAN_1_PLAN.md (repo moovpark) mục 4.
-- Trung tâm, nhân sự, setting của Moov, sổ credit, nhật ký thao tác.
-- Bảng mã kích hoạt, học sinh, nội dung thêm ở migration của tuần tương ứng.

-- ─── Trung tâm ─────────────────────────────────────────────────────────────────────────────
-- kind = MOOV: bản ghi của chính Moov, dùng Studio soạn kho giáo trình (mục 4.8).
-- credit_balance là số dư hiện tại. credit_ledger là sổ chi tiết, mỗi dòng ghi số dư sau giao dịch.
-- Credit là số nguyên, không phải tiền. Quy đổi tiền ra credit nằm trong platform_settings.
CREATE TABLE centers (
    id                   uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    kind                 varchar(16)  DEFAULT 'CENTER' NOT NULL,
    slug                 varchar(40)  NOT NULL,
    name                 varchar(200) NOT NULL,
    app_name             varchar(100),
    logo_url             text,
    primary_color        varchar(7),
    locale               varchar(5)   DEFAULT 'vi' NOT NULL,
    timezone             varchar(64)  DEFAULT 'Asia/Ho_Chi_Minh' NOT NULL,
    status               varchar(16)  DEFAULT 'ACTIVE' NOT NULL,
    credit_balance       integer      DEFAULT 0 NOT NULL,
    code_issuing_blocked boolean      DEFAULT false NOT NULL,
    min_topup_exempt     boolean      DEFAULT false NOT NULL,
    terms_version        varchar(32),
    terms_accepted_at    timestamptz,
    created_at           timestamptz  DEFAULT now() NOT NULL,
    updated_at           timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT ux_centers_slug UNIQUE (slug),
    -- Slug là subdomain: chữ thường, số, gạch ngang, 3–40 ký tự, không bắt đầu/kết thúc bằng gạch.
    CONSTRAINT ck_centers_slug CHECK (slug ~ '^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$'),
    CONSTRAINT ck_centers_kind CHECK (kind IN ('CENTER', 'MOOV')),
    CONSTRAINT ck_centers_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    CONSTRAINT ck_centers_locale CHECK (locale IN ('vi', 'en')),
    CONSTRAINT ck_centers_color CHECK (primary_color IS NULL OR primary_color ~ '^#[0-9a-fA-F]{6}$'),
    CONSTRAINT ck_centers_credit CHECK (credit_balance >= 0)
);

-- Chỉ có một bản ghi MOOV.
CREATE UNIQUE INDEX ux_centers_single_moov ON centers (kind) WHERE kind = 'MOOV';

-- ─── Nhân sự (chủ trung tâm, giáo viên, nhân viên Moov) ────────────────────────────────────
-- email lưu chữ thường. platform_role = MOOV_ADMIN mới vào được /moov-admin.
CREATE TABLE staff_users (
    id                uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    email             varchar(254) NOT NULL,
    password_hash     varchar(100) NOT NULL,
    full_name         varchar(120) NOT NULL,
    locale            varchar(5)   DEFAULT 'vi' NOT NULL,
    platform_role     varchar(16)  DEFAULT 'NONE' NOT NULL,
    email_verified_at timestamptz,
    disabled_at       timestamptz,
    created_at        timestamptz  DEFAULT now() NOT NULL,
    updated_at        timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT ux_staff_users_email UNIQUE (email),
    CONSTRAINT ck_staff_users_email_lower CHECK (email = lower(email)),
    CONSTRAINT ck_staff_users_locale CHECK (locale IN ('vi', 'en')),
    CONSTRAINT ck_staff_users_platform_role CHECK (platform_role IN ('NONE', 'MOOV_ADMIN'))
);

-- Một người có thể thuộc nhiều trung tâm. Mỗi trung tâm có đúng một chủ.
CREATE TABLE center_members (
    center_id     uuid        NOT NULL,
    staff_user_id uuid        NOT NULL,
    role          varchar(16) NOT NULL,
    status        varchar(16) DEFAULT 'INVITED' NOT NULL,
    invited_at    timestamptz DEFAULT now() NOT NULL,
    joined_at     timestamptz,
    CONSTRAINT pk_center_members PRIMARY KEY (center_id, staff_user_id),
    CONSTRAINT fk_center_members_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_center_members_staff FOREIGN KEY (staff_user_id) REFERENCES staff_users(id),
    CONSTRAINT ck_center_members_role CHECK (role IN ('OWNER', 'TEACHER')),
    CONSTRAINT ck_center_members_status CHECK (status IN ('INVITED', 'ACTIVE', 'DISABLED'))
);

CREATE UNIQUE INDEX ux_center_members_one_owner ON center_members (center_id) WHERE role = 'OWNER';
CREATE INDEX ix_center_members_staff ON center_members (staff_user_id);

-- ─── Setting của Moov ──────────────────────────────────────────────────────────────────────
-- Mọi con số Moov cấu hình trong trang quản trị (mục 1 và 4.10 của plan).
CREATE TABLE platform_settings (
    key        varchar(100) PRIMARY KEY,
    value      jsonb        NOT NULL,
    updated_by uuid,
    updated_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_platform_settings_staff FOREIGN KEY (updated_by) REFERENCES staff_users(id)
);

-- Mặc định theo chốt của sếp. Moov admin đổi được sau.
INSERT INTO platform_settings (key, value) VALUES
    -- Credit cho 1 mã, theo nguồn khoá (khoá của trung tâm / kho Moov) và số tháng.
    ('code.credit_cost', '{"OWN": {"3": 1, "6": 1, "12": 1}, "LIBRARY": {"3": 1, "6": 1, "12": 1}}'),
    ('code.max_per_batch', '1000'),
    -- credits = 0 là tắt quy định mức nạp tối thiểu.
    ('min_topup', '{"period": "MONTH", "credits": 0, "grace_days": 30}'),
    ('storage.quota_bytes', '2147483648'),
    ('device.max_active', '2'),
    ('device.self_remove_per_year', '3');

-- ─── Sổ credit (chỉ ghi thêm) ──────────────────────────────────────────────────────────────
-- TOPUP (+, nạp qua cổng thanh toán) | MANUAL_ADJUST (+/−, Moov admin, bắt buộc note)
-- CODE_ISSUE (−, tạo lô mã) | CODE_CANCEL_REFUND (+, huỷ mã chưa kích hoạt).
-- idempotency_key UNIQUE chặn ghi trùng khi IPN gọi lặp hoặc bấm huỷ 2 lần.
-- ref_id không FK: sổ là sổ tiền, xoá đối tượng gốc không được kéo theo dòng sổ.
CREATE TABLE credit_ledger (
    id              bigint       GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    center_id       uuid         NOT NULL,
    entry_type      varchar(24)  NOT NULL,
    delta           integer      NOT NULL,
    balance_after   integer      NOT NULL,
    ref_type        varchar(32),
    ref_id          varchar(64),
    idempotency_key varchar(100) NOT NULL,
    actor_staff_id  uuid,
    note            text,
    created_at      timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_credit_ledger_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_credit_ledger_actor FOREIGN KEY (actor_staff_id) REFERENCES staff_users(id),
    CONSTRAINT ux_credit_ledger_idempotency UNIQUE (idempotency_key),
    CONSTRAINT ck_credit_ledger_type CHECK (entry_type IN ('TOPUP', 'MANUAL_ADJUST', 'CODE_ISSUE', 'CODE_CANCEL_REFUND')),
    CONSTRAINT ck_credit_ledger_sign CHECK (
        (entry_type = 'CODE_ISSUE' AND delta < 0)
        OR (entry_type IN ('TOPUP', 'CODE_CANCEL_REFUND') AND delta > 0)
        OR (entry_type = 'MANUAL_ADJUST' AND delta <> 0 AND actor_staff_id IS NOT NULL AND note IS NOT NULL)),
    CONSTRAINT ck_credit_ledger_balance CHECK (balance_after >= 0)
);

CREATE INDEX ix_credit_ledger_center ON credit_ledger (center_id, created_at DESC);

-- ─── Nhật ký thao tác ──────────────────────────────────────────────────────────────────────
-- Cộng credit tay, đổi trạng thái trung tâm, gỡ nội dung, reset thiết bị, huỷ mã...
-- actor_id không FK: actor có thể là nhân sự hoặc học sinh (actor_type).
CREATE TABLE audit_log (
    id          bigint      GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    actor_type  varchar(16) NOT NULL,
    actor_id    uuid,
    center_id   uuid,
    action      varchar(64) NOT NULL,
    target_type varchar(32),
    target_id   varchar(64),
    payload     jsonb,
    ip          varchar(45),
    created_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT fk_audit_log_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_audit_log_actor_type CHECK (actor_type IN ('STAFF', 'STUDENT', 'SYSTEM'))
);

CREATE INDEX ix_audit_log_center ON audit_log (center_id, created_at DESC);
CREATE INDEX ix_audit_log_action ON audit_log (action, created_at DESC);
