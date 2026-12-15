-- Hành trình của bé (Nhóm 13, P2): khoá có độ tuổi, thời lượng và lời mở đầu kể chuyện. Tất cả nullable: khoá cũ không có thì app không hiện (không có số liệu bịa).
-- Mọi cột chỉ là thông tin hiển thị, không ảnh hưởng quyền học hay chấm điểm. Chúng vào bản xuất bản (snapshot 17) để học sinh luôn thấy đúng bản đã xuất bản.
ALTER TABLE courses
    ADD COLUMN age_min        smallint,
    ADD COLUMN age_max        smallint,
    ADD COLUMN duration_weeks smallint,
    ADD COLUMN intro          jsonb;

-- Độ tuổi là một khoảng: có cả hai đầu hoặc không có gì (không có "từ 5 tuổi" lơ lửng), 3 đến 18 tuổi, đầu dưới không lớn hơn đầu trên.
ALTER TABLE courses
    ADD CONSTRAINT ck_courses_age CHECK (
        (age_min IS NULL AND age_max IS NULL)
        OR (age_min IS NOT NULL AND age_max IS NOT NULL AND age_min BETWEEN 3 AND 18 AND age_max BETWEEN 3 AND 18 AND age_min <= age_max)),
    ADD CONSTRAINT ck_courses_duration_weeks CHECK (duration_weeks IS NULL OR duration_weeks BETWEEN 1 AND 104),
    ADD CONSTRAINT ck_courses_intro CHECK (intro IS NULL OR (jsonb_typeof(intro) = 'array' AND jsonb_array_length(intro) BETWEEN 1 AND 4));

-- Bản dịch của phần lời mở đầu: chỉ chữ ({"say": ...} theo đúng thứ tự khung của bản gốc); ảnh và cảm xúc luôn lấy từ bản gốc. Dòng course_texts chỉ có khi đã dịch tên khoá.
ALTER TABLE course_texts
    ADD COLUMN intro jsonb,
    ADD CONSTRAINT ck_course_texts_intro CHECK (intro IS NULL OR (jsonb_typeof(intro) = 'array' AND jsonb_array_length(intro) BETWEEN 1 AND 4));

COMMENT ON COLUMN courses.age_min IS 'Tuổi nhỏ nhất của khoá (3 đến 18), cùng age_max; để hiện "5-8 tuổi" ở thẻ khoá. Null là không ghi.';
COMMENT ON COLUMN courses.age_max IS 'Tuổi lớn nhất của khoá, luôn có cùng lúc với age_min (ck_courses_age).';
COMMENT ON COLUMN courses.duration_weeks IS 'Thời lượng gợi ý của cả khoá, tính bằng tuần (1 đến 104). Null là không ghi.';
COMMENT ON COLUMN courses.intro IS 'Lời mở đầu kể chuyện của khoá: mảng 1 đến 4 khung {say (tối đa 160 ký tự), imageMediaId (tuỳ chọn), mood}. Null là dùng lời mở đầu chung của thế giới ở app.';
COMMENT ON COLUMN course_texts.intro IS 'Bản dịch lời mở đầu: mảng {say} cùng số khung với courses.intro; khác số khung thì không dùng (phát chữ gốc).';
