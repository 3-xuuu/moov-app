-- V20: job mức nạp tối thiểu (B9, plan mục 4.10).
-- Job chạy hằng ngày, cộng dồn số credit đã nạp từ ngày tạo trung tâm. Mỗi kỳ (tháng/năm) đã hết hạn cộng
-- min_topup.grace_days thì trung tâm phải đã nạp đủ min_topup.credits cho kỳ đó. Thiếu thì bật code_issuing_blocked;
-- nạp đủ (hoặc được miễn) thì job tự gỡ. Học sinh vẫn học bình thường.
--
-- Lý do khoá: chỉ job này được gỡ cờ nó đặt. Nếu sau này Moov admin khoá tay với lý do khác, job không gỡ nhầm.
ALTER TABLE centers ADD COLUMN code_issuing_blocked_reason varchar(32);

ALTER TABLE centers ADD CONSTRAINT ck_centers_block_reason
    CHECK (code_issuing_blocked OR code_issuing_blocked_reason IS NULL);

-- Mỗi trung tâm chỉ nhắc MỘT lần cho mỗi kỳ. Khoá theo kỳ (period_kind + ngày bắt đầu kỳ) để đổi setting
-- MONTH <-> YEAR không làm mất dấu kỳ đã nhắc.
CREATE TABLE min_topup_reminders (
    center_id    uuid        NOT NULL,
    period_kind  varchar(8)  NOT NULL,
    period_start date        NOT NULL,
    reminded_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_min_topup_reminders PRIMARY KEY (center_id, period_kind, period_start),
    CONSTRAINT fk_min_topup_reminders_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_min_topup_reminders_period CHECK (period_kind IN ('MONTH', 'YEAR'))
);
