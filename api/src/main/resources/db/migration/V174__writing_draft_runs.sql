-- Giáo viên bấm "AI chấm nháp" thì trung tâm trả bằng lượt mua bằng code (chủ dự án chốt 26/12). Không có phần miễn phí, lượt không hết hạn.
-- Sổ credit dùng lại loại dòng AI_PACK; quota_purchases.kind = 'WRITING' phân biệt gói này với gói soạn bài.
ALTER TABLE quota_ai_balances ADD COLUMN writing_runs integer DEFAULT 0 NOT NULL;
ALTER TABLE quota_ai_balances DROP CONSTRAINT ck_quota_ai_balances_runs;
ALTER TABLE quota_ai_balances ADD CONSTRAINT ck_quota_ai_balances_runs CHECK (lesson_runs >= 0 AND course_runs >= 0 AND writing_runs >= 0);

ALTER TABLE quota_purchases ADD COLUMN writing_runs integer DEFAULT 0 NOT NULL;
ALTER TABLE quota_purchases DROP CONSTRAINT ck_quota_purchases_kind;
ALTER TABLE quota_purchases ADD CONSTRAINT ck_quota_purchases_kind CHECK (
    (kind = 'AI' AND lesson_runs >= 0 AND course_runs >= 0 AND lesson_runs + course_runs > 0 AND writing_runs = 0 AND storage_bytes = 0 AND expires_at IS NULL)
    OR (kind = 'WRITING' AND writing_runs > 0 AND lesson_runs = 0 AND course_runs = 0 AND storage_bytes = 0 AND expires_at IS NULL)
    OR (kind = 'STORAGE' AND storage_bytes > 0 AND expires_at IS NOT NULL AND lesson_runs = 0 AND course_runs = 0 AND writing_runs = 0));

-- Vốn một lượt chấm tối đa: IELTS 150đ, Cambridge 87đ, TOEIC khoảng 50đ một câu. 1 code 25.000đ = 45 lượt nên tiền AI luôn dưới 10% tiền thu (QuotaPackIT khoá).
INSERT INTO platform_settings (key, value) VALUES
    ('quota.writing_pack_credits', '1'),
    ('quota.writing_pack_runs', '45'),
    ('ai.writing_grade_runs_ielts', '3'),
    ('ai.writing_grade_runs_cambridge', '2'),
    ('ai.writing_grade_runs_toeic', '1');
