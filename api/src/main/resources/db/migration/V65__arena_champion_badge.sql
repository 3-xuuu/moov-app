-- V65 (U14): huy hiệu ARENA_CHAMPION "Chiến Thần Đấu Trường". Trao khi em thắng đủ `arena.badge_wins` trận CÓ ĐIỂM HẠNG trong một mùa; scope là id mùa nên mỗi mùa một huy hiệu.
-- Trận giao hữu (thách đấu bằng mã) không tính: chúng không đổi `arena_ratings.wins`.
ALTER TABLE student_badges DROP CONSTRAINT ck_student_badges_badge;
ALTER TABLE student_badges ADD CONSTRAINT ck_student_badges_badge CHECK (badge IN
    ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3', 'ARENA_CHAMPION'));
ALTER TABLE shop_items DROP CONSTRAINT ck_shop_items_badge;
ALTER TABLE shop_items ADD CONSTRAINT ck_shop_items_badge CHECK (required_badge IS NULL OR required_badge IN
    ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3', 'ARENA_CHAMPION'));
INSERT INTO platform_settings (key, value) VALUES ('arena.badge_wins', '10');
