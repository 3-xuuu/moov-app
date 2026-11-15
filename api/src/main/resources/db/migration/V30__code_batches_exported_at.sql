-- Lần cuối tải Excel hay PDF thẻ in của lô (A3). Mã trong file có thể đã phát tay cho phụ huynh mà activation_codes không biết
-- (sent_at chỉ ghi khi gửi email), nên màn gửi mã qua email cảnh báo và bắt xác nhận khi lô đã xuất file: gửi email mã đã phát
-- tay là hai nhà cầm một mã. Chỉ là mốc thời gian, không ghi ai tải (đã có audit_log code.export).
ALTER TABLE code_batches ADD COLUMN exported_at timestamptz;

COMMENT ON COLUMN code_batches.exported_at IS 'Lần cuối tải Excel hoặc PDF thẻ in. Màn gửi mã qua email cảnh báo mã có thể đã phát tay.';
