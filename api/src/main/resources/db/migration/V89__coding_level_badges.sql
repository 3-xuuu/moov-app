-- Nhóm 10, L2: huy hiệu "cấp lập trình". Mỗi chặng của lộ trình lập trình (Robot, Sân khấu Khối, Xưởng App, Code chữ) có một huy hiệu, trao MỘT lần
-- khi em đạt điểm tối đa ở một bài loại đó (CODE_GRID, BLOCK_STAGE, APP_BUILDER, CODE_TEXT), ở lần nộp nào cũng được: bài dự án (Sân khấu Khối,
-- Xưởng App) em nộp lại để cải thiện tới khi đủ tiêu chí. Chặng "Sân khấu Bé" (BLOCK_JR) thêm cùng loại bài ở J1.
ALTER TABLE student_badges DROP CONSTRAINT ck_student_badges_badge;
ALTER TABLE student_badges ADD CONSTRAINT ck_student_badges_badge CHECK (badge IN
    ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3', 'ARENA_CHAMPION',
     'CODE_ROBOT', 'CODE_STAGE', 'CODE_APP', 'CODE_TEXT'));
ALTER TABLE shop_items DROP CONSTRAINT ck_shop_items_badge;
ALTER TABLE shop_items ADD CONSTRAINT ck_shop_items_badge CHECK (required_badge IS NULL OR required_badge IN
    ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3', 'ARENA_CHAMPION',
     'CODE_ROBOT', 'CODE_STAGE', 'CODE_APP', 'CODE_TEXT'));
