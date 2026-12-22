-- Giọng đọc AI cho mọi khoá, trung tâm trả bằng credit (docs/MOOV_APP_GIONG_DOC_AI_TINH_PHI.md). Trước đây (V111) khoá đọc to tự dựng audio sau mỗi lần xuất bản và Moov trả tiền; từ đây
-- audio chỉ được dựng theo một ĐƠN: chủ trung tâm xác nhận giá, hoặc phần ký tự dư của trung tâm đủ trả.

-- Bật theo khoá, KHÔNG ghi vào snapshot (snapshot bất biến): khoá đã xuất bản bật được ngay, không phải xuất bản lại. Bật không mất phí. read_aloud_languages là các ngôn ngữ trung tâm chọn tạo giọng.
-- Khoá có cờ readAloud trong snapshot (Sân khấu Bé, khoá có dẫn chuyện) vẫn đọc to như trước dù chưa bật.
ALTER TABLE courses ADD COLUMN read_aloud_enabled boolean DEFAULT false NOT NULL;
ALTER TABLE courses ADD COLUMN read_aloud_languages varchar(16)[] DEFAULT '{}' NOT NULL;
COMMENT ON COLUMN courses.read_aloud_enabled IS 'Trung tâm đã bật Giọng đọc AI cho khoá: học sinh có nút loa ở mọi bài học thường. Không tính là thay đổi chưa xuất bản.';

-- Tên giọng của audio TTS, để biết đoạn nào còn giọng cũ khi trung tâm chọn "Tạo lại toàn bộ bằng giọng mới". NULL: dựng trước V147 (giọng DashScope mặc định), hoặc không phải TTS.
ALTER TABLE media_assets ADD COLUMN voice varchar(80);
COMMENT ON COLUMN media_assets.voice IS 'Giọng TTS đã dùng (source = TTS); NULL là audio dựng trước V147 hoặc media khác.';

-- Hai loại dòng sổ mới. AI_VOICE (-): trả tiền một đơn giọng đọc. AI_VOICE_REFUND (+): đơn hỏng cả lượt.
ALTER TABLE credit_ledger DROP CONSTRAINT ck_credit_ledger_type;
ALTER TABLE credit_ledger ADD CONSTRAINT ck_credit_ledger_type
    CHECK (entry_type IN ('TOPUP', 'MANUAL_ADJUST', 'CODE_ISSUE', 'CODE_CANCEL_REFUND', 'AI_REVENUE', 'AI_VOICE', 'AI_VOICE_REFUND'));
ALTER TABLE credit_ledger DROP CONSTRAINT ck_credit_ledger_sign;
ALTER TABLE credit_ledger ADD CONSTRAINT ck_credit_ledger_sign CHECK (
    (entry_type IN ('CODE_ISSUE', 'AI_VOICE') AND delta < 0)
    OR (entry_type IN ('TOPUP', 'CODE_CANCEL_REFUND', 'AI_REVENUE', 'AI_VOICE_REFUND') AND delta > 0)
    OR (entry_type = 'MANUAL_ADJUST' AND delta <> 0 AND actor_staff_id IS NOT NULL AND note IS NOT NULL));

-- Ký tự dư của trung tâm: phần đã trả mà chưa dùng (giá làm tròn lên theo credit), dùng được cho mọi khoá. Chưa có dòng nghĩa là 0.
CREATE TABLE read_aloud_balances (
    center_id      uuid        NOT NULL,
    leftover_chars bigint      DEFAULT 0 NOT NULL,
    updated_at     timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_read_aloud_balances PRIMARY KEY (center_id),
    CONSTRAINT fk_read_aloud_balances_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_read_aloud_balances_leftover CHECK (leftover_chars >= 0)
);

-- Đơn tạo giọng: MỘT lần trả tiền cho MỘT job TTS của MỘT bản xuất bản. Lúc xác nhận chỉ lấy credits và leftover_used; phần làm tròn dư và phần không dựng được chỉ cộng vào ký tự dư khi đơn
-- KẾT THÚC (leftover_returned). Cộng ngay lúc trả tiền thì phần dư có thể đã tiêu ở đơn khác trước khi đơn này hỏng và phải hoàn, làm ký tự dư âm.
-- credits = 0 là đơn trả hoàn toàn bằng ký tự dư (không có dòng sổ credit); request_id NULL là đơn tự tạo sau khi xuất bản hoặc nút "Dựng lại".
-- job_id SET NULL: job AI bị dọn sau vài ngày, đơn giữ lại để đối soát.
CREATE TABLE read_aloud_orders (
    id                uuid         DEFAULT gen_random_uuid() NOT NULL,
    center_id         uuid         NOT NULL,
    course_id         uuid         NOT NULL,
    version_id        uuid         NOT NULL,
    job_id            uuid,
    request_id        uuid,
    confirmed_by      uuid         NOT NULL,
    languages         varchar(16)[] NOT NULL,
    renew             boolean      DEFAULT false NOT NULL,
    chars             integer      NOT NULL,
    chars_per_credit  integer      NOT NULL,
    credits           integer      NOT NULL,
    leftover_used     integer      NOT NULL,
    status            varchar(16)  DEFAULT 'PENDING' NOT NULL,
    chars_created     integer      DEFAULT 0 NOT NULL,
    credits_refunded  integer      DEFAULT 0 NOT NULL,
    leftover_returned integer      DEFAULT 0 NOT NULL,
    created_at        timestamptz  DEFAULT now() NOT NULL,
    settled_at        timestamptz,
    CONSTRAINT pk_read_aloud_orders PRIMARY KEY (id),
    CONSTRAINT fk_read_aloud_orders_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_read_aloud_orders_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT fk_read_aloud_orders_version FOREIGN KEY (version_id) REFERENCES course_versions(id),
    CONSTRAINT fk_read_aloud_orders_job FOREIGN KEY (job_id) REFERENCES ai_studio_jobs(id) ON DELETE SET NULL,
    CONSTRAINT fk_read_aloud_orders_confirmed_by FOREIGN KEY (confirmed_by) REFERENCES staff_users(id),
    CONSTRAINT ux_read_aloud_orders_request UNIQUE (center_id, request_id),
    CONSTRAINT ck_read_aloud_orders_status CHECK (status IN ('PENDING', 'DONE', 'REFUNDED')),
    CONSTRAINT ck_read_aloud_orders_settled CHECK ((status = 'PENDING') = (settled_at IS NULL)),
    CONSTRAINT ck_read_aloud_orders_amounts CHECK (chars > 0 AND chars_per_credit > 0 AND credits >= 0 AND leftover_used >= 0 AND leftover_used <= chars
        AND chars_created BETWEEN 0 AND chars AND credits_refunded BETWEEN 0 AND credits AND leftover_returned >= 0)
);
CREATE INDEX ix_read_aloud_orders_course ON read_aloud_orders (course_id, created_at DESC);
CREATE INDEX ix_read_aloud_orders_pending ON read_aloud_orders (created_at) WHERE status = 'PENDING';
CREATE INDEX ix_read_aloud_orders_job ON read_aloud_orders (job_id);
COMMENT ON TABLE read_aloud_orders IS 'Đơn tạo Giọng đọc AI của trung tâm: một lần trả tiền, một job TTS. Đối soát với credit_ledger qua ref_type = read_aloud_order.';

INSERT INTO platform_settings (key, value) VALUES
    -- Giá: số ký tự được tạo giọng cho 1 credit của trung tâm, làm tròn lên (22/12: vốn Google Chirp 3 HD 30 USD cho 1 triệu ký tự).
    ('read_aloud.chars_per_credit', '10000'),
    -- Giọng theo ngôn ngữ của khoá. Ngôn ngữ không có ở đây thì không báo giá và không tạo giọng (máy đọc thay).
    ('read_aloud.voices', '{"vi": "vi-VN-Chirp3-HD-Despina", "en": "en-US-Chirp3-HD-Aoede"}');

-- Trần cũ đặt cho khoá Sân khấu Bé do Moov trả tiền, không đủ cho khoá thật (khoá dài nhất khoảng 346.000 ký tự). Chỉ đổi giá trị còn là mặc định: Moov admin đã chỉnh thì giữ.
UPDATE platform_settings SET value = '1000' WHERE key = 'read_aloud.max_chars_per_text' AND value = '400';
UPDATE platform_settings SET value = '2000' WHERE key = 'read_aloud.max_texts_per_course' AND value = '300';
UPDATE platform_settings SET value = '400000' WHERE key = 'read_aloud.max_chars_per_course' AND value = '30000';
-- Gấp đôi trần cả khoá như V111: tính cả ký tự của những lần gọi lỗi, nên bằng đúng trần cả khoá thì một chữ lỗi ở khoá dài đã làm job dừng.
UPDATE platform_settings SET value = '800000' WHERE key = 'read_aloud.max_chars_per_job' AND value = '60000';
