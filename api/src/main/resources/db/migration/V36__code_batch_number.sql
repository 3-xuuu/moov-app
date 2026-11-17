-- Số thứ tự của lô trong trung tâm (#0145 ở Figma V5-05, V5-06): người dùng gọi lô bằng số, không bằng uuid.
-- Gán lúc thêm lô bằng trigger (max + 1 theo trung tâm): tạo lô đã chạy dưới khoá dòng `centers` nên không có hai lô cùng số;
-- UNIQUE chặn nếu có đường ghi khác lách khoá. Lô cũ đánh số theo thời gian tạo.
ALTER TABLE code_batches ADD COLUMN number integer;

UPDATE code_batches b SET number = n.rn
  FROM (SELECT id, row_number() OVER (PARTITION BY center_id ORDER BY created_at, id) AS rn FROM code_batches) n
 WHERE n.id = b.id;

ALTER TABLE code_batches ALTER COLUMN number SET NOT NULL;
ALTER TABLE code_batches ADD CONSTRAINT ux_code_batches_number UNIQUE (center_id, number);
ALTER TABLE code_batches ADD CONSTRAINT ck_code_batches_number CHECK (number > 0);

CREATE FUNCTION code_batches_set_number() RETURNS trigger AS $$
BEGIN
    IF NEW.number IS NULL THEN
        NEW.number := (SELECT COALESCE(max(number), 0) + 1 FROM code_batches WHERE center_id = NEW.center_id);
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_code_batches_number BEFORE INSERT ON code_batches
    FOR EACH ROW EXECUTE FUNCTION code_batches_set_number();

COMMENT ON COLUMN code_batches.number IS 'Số thứ tự của lô trong trung tâm, từ 1 (hiện #0001). Gán bằng trigger lúc thêm lô.';
