-- V145: thời gian đấu thực hành theo LOẠI bài dự án. Một con số chung 10 phút (V129) quá ngắn để dựng một dự án thật trong trình soạn: Sân khấu Khối và Xưởng App cho 25 phút,
-- Sân khấu Bé (ScratchJr, ít khối hơn) 15 phút. Moov admin đổi được từng loại.
DELETE FROM platform_settings WHERE key = 'arena.practice_minutes';
INSERT INTO platform_settings (key, value) VALUES
    ('arena.practice_minutes_stage', '25'),
    ('arena.practice_minutes_jr', '15'),
    ('arena.practice_minutes_app', '25');
