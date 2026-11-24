-- V53: AI sinh bài cho Studio (B19, plan GĐ2 mục 4). Module ai.
-- Giáo viên đưa nguồn (chữ, PDF hay link) và danh sách loại bài muốn có; request chỉ ghi một dòng PENDING rồi trả 202. Worker (mẫu export_jobs: nhận việc
-- bằng FOR UPDATE SKIP LOCKED, gia hạn khoá, thử lại, quá số lần thì FAILED) gọi dịch vụ AI MỘT LẦN CHO MỖI BÀI. Chi phí do Moov trả, không trừ credit trung tâm
-- hay học sinh: hạn mức theo ngày ở ai.studio_jobs_per_day. Bảng này cũng là nhật ký của các lượt (ai_requests gắn với học sinh nên không dùng được).
-- source_text: chữ nguồn đã đọc xong (PDF đọc ngay trong request, chỉ giữ chữ). Xoá (NULL) ngay khi job kết thúc: đó là giáo trình của trung tâm, không giữ lâu.
-- result: tiến độ từng bài {items: [{type, status: PENDING|DONE|FAILED, errorCode, activity}]}. Lần thử lại chỉ gọi tiếp các bài chưa DONE nên không trả tiền AI hai lần.
-- Bản nháp nằm ở result.items[].activity tới khi giáo viên lưu (activities/batch) hoặc job bị dọn sau ai.studio_job_keep_days ngày.
-- last_error là chi tiết cho người vận hành, không bao giờ ra API; error_code là mã chung hiện cho giáo viên.
CREATE TABLE ai_studio_jobs (
    id              uuid         DEFAULT gen_random_uuid() NOT NULL,
    center_id       uuid         NOT NULL,
    requested_by    uuid         NOT NULL,
    course_id       uuid         NOT NULL,
    lesson_id       uuid         NOT NULL,
    kind            varchar(16)  DEFAULT 'GENERATE' NOT NULL,
    params          jsonb        DEFAULT '{}'::jsonb NOT NULL,
    source_text     text,
    status          varchar(16)  DEFAULT 'PENDING' NOT NULL,
    attempts        integer      DEFAULT 0 NOT NULL,
    next_attempt_at timestamptz  DEFAULT now() NOT NULL,
    locked_until    timestamptz,
    result          jsonb        DEFAULT '{"items": []}'::jsonb NOT NULL,
    error_code      varchar(32),
    last_error      varchar(500),
    created_at      timestamptz  DEFAULT now() NOT NULL,
    finished_at     timestamptz,
    CONSTRAINT pk_ai_studio_jobs PRIMARY KEY (id),
    CONSTRAINT fk_ai_studio_jobs_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_ai_studio_jobs_requested_by FOREIGN KEY (requested_by) REFERENCES staff_users(id),
    CONSTRAINT fk_ai_studio_jobs_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT fk_ai_studio_jobs_lesson FOREIGN KEY (lesson_id) REFERENCES lessons(id) ON DELETE CASCADE,
    CONSTRAINT ck_ai_studio_jobs_kind CHECK (kind IN ('GENERATE')),
    CONSTRAINT ck_ai_studio_jobs_status CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED')),
    CONSTRAINT ck_ai_studio_jobs_done CHECK ((status IN ('DONE', 'FAILED')) = (finished_at IS NOT NULL))
);

-- Mỗi trung tâm một job đang chờ hoặc chạy: bấm đúp không gọi AI (tốn tiền Moov) hai lần.
CREATE UNIQUE INDEX ux_ai_studio_jobs_active ON ai_studio_jobs (center_id) WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX ix_ai_studio_jobs_center ON ai_studio_jobs (center_id, created_at DESC);
CREATE INDEX ix_ai_studio_jobs_queue ON ai_studio_jobs (status, next_attempt_at) WHERE status IN ('PENDING', 'RUNNING');

INSERT INTO platform_settings (key, value) VALUES
    -- Số job sinh bài mỗi ngày của một trung tâm (Moov trả tiền AI).
    ('ai.studio_jobs_per_day', '20'),
    -- Số bài tối đa một job (mỗi bài một lần gọi AI).
    ('ai.studio_max_items', '10'),
    -- Trần số ký tự chữ nguồn (hợp đồng ai-service: 100.000).
    ('ai.studio_source_max_chars', '100000'),
    -- Giữ job đã xong bao nhiêu ngày (bản nháp chưa lưu mất theo).
    ('ai.studio_job_keep_days', '7');
