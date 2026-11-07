-- V17: xuất báo cáo giáo viên ra Excel bằng job nền (plan mục 4.9, 4.12, tuần 6, lát B6b). Module report.
-- Báo cáo lớn không dựng trong request (VM 1 vCPU, hết RAM là api tắt, AGENTS.md mục Hiệu năng): request chỉ ghi một dòng PENDING,
-- worker nhận việc bằng FOR UPDATE SKIP LOCKED (như email_outbox), dựng file ra thư mục tạm rồi đẩy lên storage riêng tư.
-- ux_export_jobs_active: mỗi trung tâm chỉ một job đang chờ hoặc đang chạy; bấm lần hai thì UNIQUE chặn (409), không dựng hai file.
-- locked_until: job RUNNING mà worker chết thì sau hạn này job khác nhận lại. attempts tối đa 3, rồi FAILED.
-- file_key: key trong bucket riêng tư, tải bằng URL ký ngắn hạn dựng lúc đọc (không lưu). expires_at: sau hạn này purger xoá file và
-- đặt EXPIRED (báo cáo có dữ liệu học sinh, không giữ lâu).
-- error_code là mã chung hiện cho giáo viên (TOO_LARGE, FAILED); last_error là chi tiết cho người vận hành, không bao giờ ra API.
CREATE TABLE export_jobs (
    id              uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id       uuid         NOT NULL,
    requested_by    uuid         NOT NULL,
    kind            varchar(32)  NOT NULL,
    params          jsonb        DEFAULT '{}'::jsonb NOT NULL,
    status          varchar(16)  DEFAULT 'PENDING' NOT NULL,
    attempts        integer      DEFAULT 0 NOT NULL,
    next_attempt_at timestamptz  DEFAULT now() NOT NULL,
    locked_until    timestamptz,
    file_key        varchar(200),
    file_bytes      bigint,
    row_count       integer,
    error_code      varchar(32),
    last_error      varchar(500),
    created_at      timestamptz  DEFAULT now() NOT NULL,
    finished_at     timestamptz,
    expires_at      timestamptz,
    CONSTRAINT fk_export_jobs_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_export_jobs_requested_by FOREIGN KEY (requested_by) REFERENCES staff_users(id),
    CONSTRAINT ck_export_jobs_kind CHECK (kind IN ('STUDENT_REPORT')),
    CONSTRAINT ck_export_jobs_status CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED', 'EXPIRED')),
    CONSTRAINT ck_export_jobs_done CHECK ((status = 'DONE') = (file_key IS NOT NULL AND finished_at IS NOT NULL AND expires_at IS NOT NULL))
);

CREATE UNIQUE INDEX ux_export_jobs_active ON export_jobs (center_id) WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX ix_export_jobs_center ON export_jobs (center_id, created_at DESC);
CREATE INDEX ix_export_jobs_queue ON export_jobs (status, next_attempt_at) WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX ix_export_jobs_expiry ON export_jobs (expires_at) WHERE status = 'DONE';

INSERT INTO platform_settings (key, value) VALUES
    -- Số lần yêu cầu xuất mỗi giờ của một trung tâm.
    ('report.exports_per_hour', '10'),
    -- Số dòng học sinh tối đa của một file (quá thì job FAILED với mã TOO_LARGE: lọc theo khoá). Trần để file dựng trong vài chục MB.
    ('report.max_export_rows', '50000'),
    -- File xuất sống bao lâu (giờ) trước khi bị xoá.
    ('report.export_ttl_hours', '24');
