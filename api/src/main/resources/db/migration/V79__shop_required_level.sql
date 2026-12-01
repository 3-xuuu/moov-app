-- C6 (nhóm 6b): cấp mở khoá đồ ở cửa hàng. Món chưa đủ cấp thì hiện "Mở ở cấp N" và không mua được (ITEM_LOCKED). Cấp là hàm của XP (Gamification.levelOf).
-- Em đã mua rồi thì không còn khoá. Chỉ áp cho món CHƯA mua: đổi cấp ở đây không lấy lại đồ của em.
ALTER TABLE shop_items ADD COLUMN required_level integer DEFAULT 1 NOT NULL;
ALTER TABLE shop_items ADD CONSTRAINT ck_shop_items_level CHECK (required_level >= 1);

-- Cấp từng món (plan GĐ3 mục 8): đồ rẻ mở sớm, đồ đắt mở muộn; khung Rồng Lửa vẫn chỉ cần huy hiệu WEEK_TOP3.
UPDATE shop_items SET required_level = CASE key
    WHEN 'outfit-dj' THEN 2
    WHEN 'frame-neon' THEN 3
    WHEN 'outfit-explorer' THEN 4
    WHEN 'theme-ocean' THEN 5
    WHEN 'theme-space' THEN 6
    WHEN 'outfit-knight' THEN 8
    ELSE 1 END;
