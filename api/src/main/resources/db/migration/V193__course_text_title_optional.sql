-- Tên khoá và tên chương ở ngôn ngữ thêm được để trống: trống là phát tên gốc. Trước đây cột bắt buộc nên lưu mô tả hay giới thiệu khoá phải chép tên gốc vào,
-- AI dịch khoá thấy ô đã có chữ và bỏ qua. CHECK length(btrim(title)) > 0 giữ nguyên: NULL qua được, chuỗi rỗng thì không.
-- KHÔNG sửa dữ liệu cũ: khoá seed có tên thương hiệu tiếng Anh cố ý giống nhau ở vi và en, nên tên trùng tên gốc không phân biệt được với bản chép do lỗi.
ALTER TABLE course_texts ALTER COLUMN title DROP NOT NULL;
ALTER TABLE module_texts ALTER COLUMN title DROP NOT NULL;

COMMENT ON TABLE course_texts IS 'Chữ của khoá ở ngôn ngữ thêm (tên, mô tả, lời mở đầu, giới thiệu); ô nào trống thì phát chữ gốc. Không giữ dòng trống hết.';
COMMENT ON TABLE module_texts IS 'Chữ của chương ở ngôn ngữ thêm (tên, chủ đề, sau chặng này); ô nào trống thì phát chữ gốc. Không giữ dòng trống hết.';
COMMENT ON COLUMN course_texts.title IS 'Tên khoá đã dịch; trống là chưa dịch, phát tên gốc.';
COMMENT ON COLUMN module_texts.title IS 'Tên chương đã dịch; trống là chưa dịch, phát tên gốc.';
