-- Gói nâng hạn mức, chủ trung tâm mua bằng credit (chủ dự án chốt 22/12). Phần miễn phí giữ nguyên: ai.studio_jobs_per_day, ai.studio_course_jobs_per_day, storage.quota_bytes.
-- AI_PACK: thêm LƯỢT soạn bài bằng AI, chỉ bị trừ khi lượt miễn phí trong ngày đã hết, không hết hạn (không nâng trần mỗi ngày: chi phí AI của một gói luôn có chặn trên).
-- STORAGE_PACK: thêm dung lượng thư viện trong một số tháng. Hết hạn thì file còn nguyên, chỉ không tải thêm được khi vượt trần.
ALTER TABLE credit_ledger DROP CONSTRAINT ck_credit_ledger_type;
ALTER TABLE credit_ledger ADD CONSTRAINT ck_credit_ledger_type
    CHECK (entry_type IN ('TOPUP', 'MANUAL_ADJUST', 'CODE_ISSUE', 'CODE_CANCEL_REFUND', 'AI_REVENUE', 'AI_VOICE', 'AI_VOICE_REFUND', 'AI_PACK', 'STORAGE_PACK'));
ALTER TABLE credit_ledger DROP CONSTRAINT ck_credit_ledger_sign;
ALTER TABLE credit_ledger ADD CONSTRAINT ck_credit_ledger_sign CHECK (
    (entry_type IN ('CODE_ISSUE', 'AI_VOICE', 'AI_PACK', 'STORAGE_PACK') AND delta < 0)
    OR (entry_type IN ('TOPUP', 'CODE_CANCEL_REFUND', 'AI_REVENUE', 'AI_VOICE_REFUND') AND delta > 0)
    OR (entry_type = 'MANUAL_ADJUST' AND delta <> 0 AND actor_staff_id IS NOT NULL AND note IS NOT NULL));

-- Mỗi lần mua một dòng, chụp lại những gì đã mua: đổi giá hay cỡ gói về sau không đụng tới gói đã bán.
CREATE TABLE quota_purchases (
    id            uuid        DEFAULT gen_random_uuid() NOT NULL,
    center_id     uuid        NOT NULL,
    request_id    uuid        NOT NULL,
    kind          varchar(16) NOT NULL,
    quantity      integer     NOT NULL,
    credits       integer     NOT NULL,
    lesson_runs   integer     DEFAULT 0 NOT NULL,
    course_runs   integer     DEFAULT 0 NOT NULL,
    storage_bytes bigint      DEFAULT 0 NOT NULL,
    expires_at    timestamptz,
    purchased_by  uuid        NOT NULL,
    created_at    timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_quota_purchases PRIMARY KEY (id),
    CONSTRAINT fk_quota_purchases_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_quota_purchases_purchased_by FOREIGN KEY (purchased_by) REFERENCES staff_users(id),
    CONSTRAINT ux_quota_purchases_request UNIQUE (center_id, request_id),
    CONSTRAINT ck_quota_purchases_amounts CHECK (quantity > 0 AND credits > 0),
    CONSTRAINT ck_quota_purchases_kind CHECK (
        (kind = 'AI' AND lesson_runs >= 0 AND course_runs >= 0 AND lesson_runs + course_runs > 0 AND storage_bytes = 0 AND expires_at IS NULL)
        OR (kind = 'STORAGE' AND storage_bytes > 0 AND expires_at IS NOT NULL AND lesson_runs = 0 AND course_runs = 0))
);
CREATE INDEX ix_quota_purchases_storage ON quota_purchases (center_id, expires_at) WHERE kind = 'STORAGE';
COMMENT ON TABLE quota_purchases IS 'Gói nâng hạn mức trung tâm đã mua. Đối soát với credit_ledger qua ref_type = quota_purchase.';

-- Lượt AI mua thêm còn lại. Chưa có dòng nghĩa là 0.
CREATE TABLE quota_ai_balances (
    center_id   uuid        NOT NULL,
    lesson_runs integer     DEFAULT 0 NOT NULL,
    course_runs integer     DEFAULT 0 NOT NULL,
    updated_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_quota_ai_balances PRIMARY KEY (center_id),
    CONSTRAINT fk_quota_ai_balances_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_quota_ai_balances_runs CHECK (lesson_runs >= 0 AND course_runs >= 0)
);

-- Job chạy bằng lượt mua thêm: hỏng hẳn (không phải do trung tâm bấm Dừng) thì trả lượt, và cờ về false để chỉ trả một lần.
ALTER TABLE ai_studio_jobs ADD COLUMN extra_run boolean DEFAULT false NOT NULL;
CREATE INDEX ix_ai_studio_jobs_extra_failed ON ai_studio_jobs (id) WHERE extra_run AND status = 'FAILED';

INSERT INTO platform_settings (key, value) VALUES
    -- Đo 22/12: khoá lớn khoảng 5.000đ tiền AI, một lượt soạn lẻ tối đa khoảng 500đ. Một gói dùng hết tối đa khoảng 100.000đ, bán 5 credit (125.000đ).
    ('quota.ai_pack_credits', '5'),
    ('quota.ai_pack_course_runs', '10'),
    ('quota.ai_pack_lesson_runs', '100'),
    -- Chủ dự án chốt 22/12: 1 GB một năm 12 credit. Vốn: lưu khoảng 0,24 USD/GB/năm; tải ra internet 0,12 USD/GB, mỗi học sinh xem hết 1 GB tốn khoảng 3.100đ.
    ('quota.storage_pack_credits', '12'),
    ('quota.storage_pack_bytes', '1073741824'),
    ('quota.storage_pack_months', '12'),
    ('quota.max_packs_per_purchase', '20');
