-- V5: khoá học tối thiểu và Code Engine: lô mã, mã kích hoạt (plan mục 4.7, lộ trình tuần 2).
-- Học sinh, thiết bị, kích hoạt và enrollments thêm ở migration sau.

-- ─── Khoá học (module content) ─────────────────────────────────────────────────────────────
-- Tuần 2 chỉ cần tên để gắn mã (Câu 6: 1 mã mở 1 khoá). Studio (tuần 3) thêm module, bài học, trạng thái xuất bản.
-- Khoá luôn thuộc một trung tâm; khoá kho Moov thuộc trung tâm MOOV (mục 4.8), cờ kho thêm khi làm kho.
CREATE TABLE courses (
    id         uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id  uuid         NOT NULL,
    title      varchar(200) NOT NULL,
    created_by uuid         NOT NULL,
    created_at timestamptz  DEFAULT now() NOT NULL,
    updated_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_courses_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_courses_created_by FOREIGN KEY (created_by) REFERENCES staff_users(id),
    CONSTRAINT ck_courses_title CHECK (length(btrim(title)) > 0)
);

CREATE INDEX ix_courses_center ON courses (center_id, created_at DESC);

-- ─── Lô mã (module code) ───────────────────────────────────────────────────────────────────
-- Một lần bấm "Tạo mã" = một lô = một dòng sổ CODE_ISSUE (idempotency_key 'code-issue:<id>').
-- request_id do giao diện sinh mỗi lần mở form: bấm đúp hay mạng lỗi gửi lại thì UNIQUE chặn tạo lô thứ hai.
-- validity_from: ACTIVATION = hạn tính từ lúc kích hoạt (mặc định, Câu 8), mã chưa dùng không hết hạn (Câu 9);
-- ISSUE = hạn tính từ ngày cấp, expires_at cố định lúc tạo lô (mục 2, điểm 2).
-- credit_per_code chụp lại giá lúc tạo: Moov đổi giá sau đó thì hoàn credit khi huỷ vẫn đúng số đã trừ.
-- course_source chụp nguồn khoá (OWN, LIBRARY) vì giá theo nguồn (setting code.credit_cost).
CREATE TABLE code_batches (
    id              uuid         NOT NULL,
    center_id       uuid         NOT NULL,
    course_id       uuid         NOT NULL,
    request_id      uuid         NOT NULL,
    label           varchar(100),
    quantity        integer      NOT NULL,
    duration_months integer      NOT NULL,
    validity_from   varchar(16)  NOT NULL,
    expires_at      timestamptz,
    course_source   varchar(16)  NOT NULL,
    credit_per_code integer      NOT NULL,
    created_by      uuid         NOT NULL,
    created_at      timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_code_batches PRIMARY KEY (id),
    CONSTRAINT fk_code_batches_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_code_batches_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT fk_code_batches_created_by FOREIGN KEY (created_by) REFERENCES staff_users(id),
    CONSTRAINT ux_code_batches_request UNIQUE (center_id, request_id),
    CONSTRAINT ck_code_batches_quantity CHECK (quantity > 0),
    CONSTRAINT ck_code_batches_duration CHECK (duration_months IN (3, 6, 12)),
    CONSTRAINT ck_code_batches_validity CHECK (validity_from IN ('ACTIVATION', 'ISSUE')),
    CONSTRAINT ck_code_batches_expires CHECK ((validity_from = 'ISSUE') = (expires_at IS NOT NULL)),
    CONSTRAINT ck_code_batches_source CHECK (course_source IN ('OWN', 'LIBRARY')),
    CONSTRAINT ck_code_batches_credit CHECK (credit_per_code >= 0)
);

CREATE INDEX ix_code_batches_center ON code_batches (center_id, created_at DESC);

-- ─── Mã kích hoạt (module code) ────────────────────────────────────────────────────────────
-- code: 16 ký tự từ 23456789ABCDEFGHJKLMNPQRSTUVWXYZ (80 bit, SecureRandom), lưu dạng đã chuẩn hoá, không gạch.
-- Lưu bản gốc, không hash: trung tâm cần xuất lại Excel, PDF thẻ và gửi lại mã cho phụ huynh (Câu 14).
-- UNIQUE trên toàn hệ thống (không theo trung tâm) để tra một mã ra đúng một dòng.
-- seq: số thứ tự trong lô (1..quantity), để danh sách, Excel và PDF in cùng một thứ tự.
-- Đổi trạng thái bằng UPDATE ... WHERE status = 'AVAILABLE' (AGENTS.md, quy tắc 5). EXPIRED không lưu, tính lúc đọc (quy tắc 9).
CREATE TABLE activation_codes (
    id           uuid        NOT NULL,
    center_id    uuid        NOT NULL,
    batch_id     uuid        NOT NULL,
    seq          integer     NOT NULL,
    code         varchar(16) NOT NULL,
    status       varchar(16) DEFAULT 'AVAILABLE' NOT NULL,
    activated_at timestamptz,
    cancelled_at timestamptz,
    cancelled_by uuid,
    CONSTRAINT pk_activation_codes PRIMARY KEY (id),
    CONSTRAINT fk_activation_codes_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_activation_codes_batch FOREIGN KEY (batch_id) REFERENCES code_batches(id),
    CONSTRAINT fk_activation_codes_cancelled_by FOREIGN KEY (cancelled_by) REFERENCES staff_users(id),
    CONSTRAINT ux_activation_codes_code UNIQUE (code),
    CONSTRAINT ux_activation_codes_batch_seq UNIQUE (batch_id, seq),
    CONSTRAINT ck_activation_codes_format CHECK (code ~ '^[2-9A-HJ-NP-Z]{16}$'),
    CONSTRAINT ck_activation_codes_status CHECK (status IN ('AVAILABLE', 'ACTIVATED', 'CANCELLED')),
    CONSTRAINT ck_activation_codes_activated CHECK ((status = 'ACTIVATED') = (activated_at IS NOT NULL)),
    CONSTRAINT ck_activation_codes_cancelled CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL))
);

-- Danh sách mã của một lô theo thứ tự in, và đếm theo trạng thái cho trang danh sách lô.
CREATE INDEX ix_activation_codes_batch ON activation_codes (center_id, batch_id, seq);
