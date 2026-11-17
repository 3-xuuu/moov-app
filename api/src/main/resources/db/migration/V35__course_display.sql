-- Ngôn ngữ dạy và cấp độ hiển thị của khoá (Figma v3 V6-02, Studio). Chỉ là thông tin mô tả khoá do giáo viên đặt trong bản nháp:
-- chưa vào bản xuất bản (snapshot) và chưa hiện ở app học sinh; khi cần hiện thì thêm vào snapshot ở lần nâng schema sau.
-- teaching_language: tiếng của bài giảng (en hoặc vi), mặc định en vì hai template của giai đoạn 1 là English và STEAM.
-- levels: tối đa 6 nhãn ngắn kiểu "A1", "Movers" theo thứ tự giáo viên nhập; mảng rỗng là chưa đặt.
ALTER TABLE courses ADD COLUMN teaching_language varchar(2) DEFAULT 'en' NOT NULL;
ALTER TABLE courses ADD COLUMN levels text[] DEFAULT '{}' NOT NULL;
ALTER TABLE courses ADD CONSTRAINT ck_courses_teaching_language CHECK (teaching_language IN ('en', 'vi'));
ALTER TABLE courses ADD CONSTRAINT ck_courses_levels CHECK (cardinality(levels) <= 6);

COMMENT ON COLUMN courses.teaching_language IS 'Ngôn ngữ của bài giảng: en hoặc vi. Thông tin mô tả, chưa vào bản xuất bản.';
COMMENT ON COLUMN courses.levels IS 'Nhãn cấp độ hiển thị (tối đa 6, ví dụ A1, Movers). Thông tin mô tả, chưa vào bản xuất bản.';
