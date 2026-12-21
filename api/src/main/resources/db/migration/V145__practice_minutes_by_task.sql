-- V145: thời gian đấu thực hành theo LOẠI bài dự án. Một con số chung 10 phút (V129) quá ngắn để dựng một dự án thật trong trình soạn: mặc định Sân khấu Khối và Xưởng App 25 phút,
-- Sân khấu Bé (ScratchJr, ít khối hơn) 15 phút. Moov admin đổi được từng loại. Nếu Moov admin đã đổi số chung khỏi 10 thì GIỮ số đó cho cả ba loại (không lặng lẽ đè lựa chọn của họ).
INSERT INTO platform_settings (key, value)
SELECT 'arena.practice_minutes_stage', CASE WHEN value = '10' THEN '25' ELSE value END FROM platform_settings WHERE key = 'arena.practice_minutes';
INSERT INTO platform_settings (key, value)
SELECT 'arena.practice_minutes_jr', CASE WHEN value = '10' THEN '15' ELSE value END FROM platform_settings WHERE key = 'arena.practice_minutes';
INSERT INTO platform_settings (key, value)
SELECT 'arena.practice_minutes_app', CASE WHEN value = '10' THEN '25' ELSE value END FROM platform_settings WHERE key = 'arena.practice_minutes';
DELETE FROM platform_settings WHERE key = 'arena.practice_minutes';
