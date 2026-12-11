-- V114: ví Kim cương (AI Credit) theo HỌC SINH, dùng chung mọi trung tâm (Nhóm 12, lát W1; chủ dự án chốt 11/12).
-- Lý do V46 đặt ví theo (học sinh, trung tâm) là trung tâm được chia 20% tiền nạp; phần chia đã bỏ ở V74 (Moov giữ 100%), nên không còn lý do giữ ví tách.

-- Bảng mới thay cho student_ai_wallets. KHÔNG đổi khoá chính của bảng cũ tại chỗ: student_ai_wallets giữ nguyên làm lịch sử (như center_ai_revenue ở V74),
-- không còn code nào ghi. Số dư chỉ đổi bằng MỘT câu UPDATE có điều kiện không âm, kèm dòng sổ có balance_after (AiWalletService).
CREATE TABLE student_ai_balances (
    student_id  uuid        NOT NULL,
    balance     integer     DEFAULT 0 NOT NULL,
    created_at  timestamptz DEFAULT now() NOT NULL,
    updated_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_ai_balances PRIMARY KEY (student_id),
    CONSTRAINT fk_student_ai_balances_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_student_ai_balances_balance CHECK (balance >= 0)
);
COMMENT ON TABLE student_ai_balances IS 'Ví Kim cương của học sinh, MỘT ví dùng ở mọi trung tâm (V114). Thay student_ai_wallets, bảng cũ giữ làm lịch sử.';

-- Sổ: center_id giữ NOT NULL nhưng nghĩa mới là "phát sinh ở trung tâm nào" (nơi mua, nơi dùng AI), không còn là khoá ví.
-- scope: CENTER = dòng cũ (số dư của ví theo trung tâm); STUDENT = dòng mới (số dư của ví chung). balance_after chỉ so sánh được trong cùng scope.
ALTER TABLE ai_credit_ledger ADD COLUMN scope varchar(8) DEFAULT 'CENTER' NOT NULL;
ALTER TABLE ai_credit_ledger ADD CONSTRAINT ck_ai_credit_ledger_scope CHECK (scope IN ('CENTER', 'STUDENT'));
ALTER TABLE ai_credit_ledger ALTER COLUMN scope SET DEFAULT 'STUDENT';

-- MERGE: dòng gộp số dư của một ví cũ vào ví chung (delta dương, khoá ai-merge:<trung tâm>).
ALTER TABLE ai_credit_ledger DROP CONSTRAINT ck_ai_credit_ledger_type;
ALTER TABLE ai_credit_ledger ADD CONSTRAINT ck_ai_credit_ledger_type CHECK (entry_type IN ('PURCHASE', 'USE', 'REFUND', 'ADJUST', 'MERGE'));
ALTER TABLE ai_credit_ledger DROP CONSTRAINT ck_ai_credit_ledger_sign;
ALTER TABLE ai_credit_ledger ADD CONSTRAINT ck_ai_credit_ledger_sign CHECK (
    (entry_type IN ('PURCHASE', 'REFUND', 'MERGE') AND delta > 0) OR (entry_type = 'USE' AND delta < 0) OR (entry_type = 'ADJUST' AND delta <> 0));

-- Khoá chống lặp của ví chung là theo HỌC SINH (không theo trung tâm). Chỉ mục duy nhất TỪNG PHẦN vì khoá cũ có thể lặp giữa các trung tâm
-- (ai-use:<requestId> với cùng requestId ở hai trung tâm); từ nay khoá dùng id dòng ai_requests nên không lặp.
CREATE UNIQUE INDEX ux_ai_credit_ledger_student_key ON ai_credit_ledger (student_id, idempotency_key) WHERE scope = 'STUDENT';
-- Sổ của một em ở mọi trung tâm (phụ huynh xem), mới nhất trước.
CREATE INDEX ix_ai_credit_ledger_student_all ON ai_credit_ledger (student_id, id DESC);

-- Gộp số dư: mỗi ví cũ có số dư > 0 thành một dòng MERGE. balance_after là tổng cộng dồn theo center_id nên sổ scope STUDENT liền mạch;
-- dòng cuối của một em bằng đúng số dư mới. Ví số dư 0 không cần dòng (không có gì để gộp).
INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, ref_type, ref_id, idempotency_key, scope)
SELECT student_id, center_id, 'MERGE', balance,
       (sum(balance) OVER (PARTITION BY student_id ORDER BY center_id))::integer,
       'wallet_merge', center_id::text, 'ai-merge:' || center_id::text, 'STUDENT'
  FROM student_ai_wallets
 WHERE balance > 0;

INSERT INTO student_ai_balances (student_id, balance)
SELECT student_id, sum(balance)::integer FROM student_ai_wallets GROUP BY student_id HAVING sum(balance) > 0;

-- KHÔNG chạy cuốn chiếu và KHÔNG rollback về bản trước V114: instance cũ ghi vào bảng cũ sẽ lỗi (IPN thanh toán trả 500 tới khi cổng gọi lại), và bản cũ không thấy số dư đã gộp.
-- Chống tình huống một instance cũ còn ghi vào bảng cũ sau khi gộp (mất Kim cương): bảng cũ không còn nhận ghi.
-- Trigger chặn INSERT/UPDATE (DELETE vẫn cho phép để dọn dữ liệu test); instance mới không ghi vào đây.
CREATE FUNCTION student_ai_wallets_frozen() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'student_ai_wallets đã đóng băng từ V114: dùng student_ai_balances';
END;
$$;
CREATE TRIGGER trg_student_ai_wallets_frozen BEFORE INSERT OR UPDATE ON student_ai_wallets
    FOR EACH STATEMENT EXECUTE FUNCTION student_ai_wallets_frozen();
COMMENT ON TABLE student_ai_wallets IS 'ĐÓNG BĂNG từ V114 (chỉ đọc, lịch sử). Ví hiện hành: student_ai_balances.';

-- Trần ngày và thời gian chờ AI tính chung mọi trung tâm: "ngày" theo múi giờ này (không theo múi giờ từng trung tâm, nếu không một em có thể
-- dùng hai lần trần quanh nửa đêm bằng cách đổi trung tâm).
INSERT INTO platform_settings (key, value) VALUES ('ai.daily_cap_zone', '"Asia/Ho_Chi_Minh"') ON CONFLICT (key) DO NOTHING;
