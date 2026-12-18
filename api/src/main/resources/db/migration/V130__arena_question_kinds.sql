-- Đấu trường: ngoài trắc nghiệm 4 lựa chọn còn có ba loại câu nữa, vẫn trả lời trong một lượt bấm và chấm bằng một số nguyên (mỗi ô trả lời là một "chữ số" trong hệ cơ số bằng số phần tử của `options`):
--   CHOICE  như trước: 4 lựa chọn, correct_index là đáp án.
--   ORDER   3 đến 5 mục (`options` theo THỨ TỰ ĐÚNG): em xếp các mục đã xáo về đúng thứ tự.
--   MATCH   3 đến 4 cặp: `lefts` là vế trái (giữ nguyên thứ tự), `options` là vế phải theo ĐÚNG hàng với vế trái; em nối mỗi vế trái với một vế phải đã xáo.
--   FILL    điền chỗ trống: câu có `slots` (1 đến 3) chỗ trống ghi là ___ ; `options` là kho từ, `slots` từ ĐẦU TIÊN là đáp án theo thứ tự chỗ trống, các từ sau là từ gây nhiễu.
-- correct_index chỉ dùng cho CHOICE (các loại khác để 0). `options` và `lefts` lưu theo thứ tự soạn; server xáo mỗi trận như câu trắc nghiệm nên em không đoán được từ trận trước.
ALTER TABLE arena_questions
    ADD COLUMN kind  varchar(6) DEFAULT 'CHOICE' NOT NULL,
    ADD COLUMN lefts jsonb,
    ADD COLUMN slots smallint;
ALTER TABLE arena_questions DROP CONSTRAINT ck_arena_questions_options;
ALTER TABLE arena_questions DROP CONSTRAINT ck_arena_questions_correct;
ALTER TABLE arena_questions ADD CONSTRAINT ck_arena_questions_kind CHECK (kind IN ('CHOICE', 'ORDER', 'MATCH', 'FILL'));
-- CASE để không bao giờ gọi jsonb_array_length trên giá trị không phải mảng; mỗi nhánh đòi đủ cột của loại đó (NOT NULL tường minh vì CHECK cho qua giá trị NULL).
ALTER TABLE arena_questions ADD CONSTRAINT ck_arena_questions_shape CHECK (
    CASE WHEN jsonb_typeof(options) <> 'array' THEN false
         WHEN kind = 'CHOICE' THEN jsonb_array_length(options) = 4 AND correct_index BETWEEN 0 AND 3 AND lefts IS NULL AND slots IS NULL
         WHEN kind = 'ORDER' THEN jsonb_array_length(options) BETWEEN 3 AND 5 AND correct_index = 0 AND lefts IS NULL AND slots IS NULL
         WHEN kind = 'MATCH' THEN jsonb_array_length(options) BETWEEN 3 AND 4 AND correct_index = 0 AND lefts IS NOT NULL AND jsonb_typeof(lefts) = 'array'
                                  AND jsonb_array_length(lefts) = jsonb_array_length(options) AND slots IS NULL
         WHEN kind = 'FILL' THEN jsonb_array_length(options) BETWEEN 3 AND 6 AND correct_index = 0 AND lefts IS NULL AND slots IS NOT NULL
                                 AND slots BETWEEN 1 AND 3 AND slots < jsonb_array_length(options)
         ELSE false END);
COMMENT ON COLUMN arena_questions.kind IS 'CHOICE, ORDER, MATCH hoặc FILL (xem đầu migration V130).';
