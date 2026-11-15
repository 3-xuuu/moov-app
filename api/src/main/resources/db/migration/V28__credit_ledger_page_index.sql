-- Sổ credit của trung tâm (màn Ví, A4) xếp theo id giảm dần: id là thứ tự ghi sổ thật (balance_after nối tiếp theo id).
-- created_at là giờ bắt đầu transaction nên không dùng để xếp được. Không có index này thì mỗi trang sổ phải đọc và sắp
-- lại mọi dòng của trung tâm.
CREATE INDEX ix_credit_ledger_center_id ON credit_ledger (center_id, id DESC);
