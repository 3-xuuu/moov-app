-- Trang tìm khoá học (chủ dự án chốt 23/12): khoá chia 6 phân hệ theo spec mục 4 và chọn được nước hiện, bán.

-- Ba môn mới cho ba phân hệ chưa có môn: Kinh doanh, Kỹ năng, Gym & Thể thao. Ngoại ngữ, Lập trình dùng môn sẵn có; Toán và Khoa học
-- chung phân hệ STEM; GENERAL không thuộc phân hệ nào.
ALTER TABLE courses DROP CONSTRAINT ck_courses_subject;
ALTER TABLE courses ADD CONSTRAINT ck_courses_subject
    CHECK (subject IN ('LANGUAGE', 'MATH', 'SCIENCE', 'CODING', 'BUSINESS', 'SKILLS', 'SPORTS', 'GENERAL'));
ALTER TABLE course_templates DROP CONSTRAINT ck_course_templates_subject;
ALTER TABLE course_templates ADD CONSTRAINT ck_course_templates_subject
    CHECK (subject IN ('LANGUAGE', 'MATH', 'SCIENCE', 'CODING', 'BUSINESS', 'SKILLS', 'SPORTS', 'GENERAL'));
COMMENT ON COLUMN courses.subject IS
    'Môn: LANGUAGE (ngoại ngữ), MATH, SCIENCE, CODING (lập trình), BUSINESS (kinh doanh), SKILLS (kỹ năng), SPORTS (thể chất), GENERAL (tổng hợp). Gợi ý dạng bài, cho AI, và xếp phân hệ trên trang tìm khoá; không vào bản xuất bản.';

-- NULL là mọi nước: khoá đã có giữ nguyên nơi đang bán. Khoá mới do api đặt nước của trung tâm. Mảng rỗng (không nước nào) không có nghĩa,
-- muốn ngừng bán thì tắt sản phẩm.
ALTER TABLE courses ADD COLUMN sale_countries text[];
ALTER TABLE courses ADD CONSTRAINT ck_courses_sale_countries CHECK (sale_countries IS NULL OR cardinality(sale_countries) > 0);
COMMENT ON COLUMN courses.sale_countries IS
    'Nước (mã ISO 3166-1 alpha-2) khoá được hiện và bán trên trang tìm khoá và cửa hàng; NULL là mọi nước. Không ảnh hưởng học sinh đã có quyền học.';

-- Ba khoá lập trình của trung tâm bán lẻ Moov được tạo trước khi có môn (GENERAL) nên không vào phân hệ nào. Id khớp
-- web/src/features/public-site/courses/data.ts; DB khác prod không có ba id này, câu lệnh không làm gì.
UPDATE courses SET subject = 'CODING'
 WHERE subject = 'GENERAL'
   AND id IN ('1fdd60f2-1d1b-4ba9-b66e-f030eafaceb9', '1a39ac7e-b31d-466b-a027-c25d0c88791d', '8db60e79-5408-453f-ac56-d7252e01d3f0');
