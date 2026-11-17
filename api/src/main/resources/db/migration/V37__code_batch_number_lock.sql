-- Hàm gán số lô (V36) đọc max(number) + 1 mà không tự khoá: chỉ đúng khi người ghi đã giữ khoá dòng `centers` (tạo lô). Đường ghi khác
-- (script, công cụ quản trị, lần thêm sau này) có thể cùng thấy max cũ và va UNIQUE, mà `CodeBatchService.create` lại coi lỗi trùng khoá
-- là đua requestId nên trả 500. Khoá advisory theo trung tâm, giữ tới hết transaction, làm hai lần thêm song song đi lần lượt.
CREATE OR REPLACE FUNCTION code_batches_set_number() RETURNS trigger AS $$
BEGIN
    IF NEW.number IS NULL THEN
        PERFORM pg_advisory_xact_lock(hashtext('code_batches:' || NEW.center_id::text));
        NEW.number := (SELECT COALESCE(max(number), 0) + 1 FROM code_batches WHERE center_id = NEW.center_id);
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
