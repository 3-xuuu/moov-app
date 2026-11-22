-- V42: cửa hàng vật phẩm ảo và huy hiệu WEEK_TOP3 (plan GĐ2 mục 4, lát B13, Figma V2-04). Module learning.

-- ─── Sổ năng lượng: thêm nguồn tiêu ────────────────────────────────────────────────────────
-- SHOP: mua vật phẩm (delta âm, khoá shop:<vật phẩm>). Chỉ EnergyLedger ghi sổ này.
ALTER TABLE energy_ledger DROP CONSTRAINT ck_energy_ledger_kind;
ALTER TABLE energy_ledger ADD CONSTRAINT ck_energy_ledger_kind CHECK (kind IN ('QUEST', 'WEEK_CHEST', 'MODULE_CHEST', 'SHOP'));

-- ─── Huy hiệu top 3 tuần ───────────────────────────────────────────────────────────────────
-- WEEK_TOP3: scope là thứ Hai của tuần (yyyy-MM-dd), nên mỗi tuần một huy hiệu. Mở "Khung Rồng Lửa".
ALTER TABLE student_badges DROP CONSTRAINT ck_student_badges_badge;
ALTER TABLE student_badges ADD CONSTRAINT ck_student_badges_badge CHECK (badge IN
    ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3'));

-- Đã trao huy hiệu cho (trung tâm, tuần) nào: dòng ở đây là câu CHIẾM của job (WeekTopAwarder), nên chạy lại hay hai instance
-- chạy cùng lúc không trao hai lần. Không có khoá ngoại tới student_badges: tuần không ai có biệt danh vẫn được đánh dấu đã xét.
CREATE TABLE week_top_awards (
    center_id  uuid        NOT NULL,
    week_start date        NOT NULL,
    awarded_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_week_top_awards PRIMARY KEY (center_id, week_start),
    CONSTRAINT fk_week_top_awards_center FOREIGN KEY (center_id) REFERENCES centers(id)
);

-- Mấy người đứng đầu tuần được huy hiệu (Figma V2-04: "Top 3 tuần").
INSERT INTO platform_settings (key, value) VALUES ('leaderboard.week_top_count', '3');

-- ─── Danh mục vật phẩm ─────────────────────────────────────────────────────────────────────
-- Do Moov seed bằng migration (như daily_quests); app học sinh chỉ đọc. Tên hiển thị nằm ở web (i18n theo key), api chỉ trả key.
-- category: OUTFIT trang phục Robot, FRAME khung avatar, THEME theme phòng học. Mỗi loại em chỉ dùng MỘT món cùng lúc.
-- required_badge: huy hiệu phải có để được mua (null là ai cũng mua được); chỉ nhận tên ở ck_student_badges_badge.
-- enabled = false: ẩn khỏi cửa hàng nhưng em đã mua vẫn giữ (và vẫn mặc được).
-- Có UNIQUE (key, category) để student_items trỏ khoá ngoại ghép: category của món em sở hữu không thể lệch khỏi danh mục.
CREATE TABLE shop_items (
    key            varchar(40) PRIMARY KEY,
    category       varchar(12) NOT NULL,
    price_energy   integer     NOT NULL,
    required_badge varchar(32),
    position       integer     NOT NULL,
    enabled        boolean     DEFAULT true NOT NULL,
    CONSTRAINT ux_shop_items_category UNIQUE (key, category),
    CONSTRAINT ck_shop_items_category CHECK (category IN ('OUTFIT', 'FRAME', 'THEME')),
    CONSTRAINT ck_shop_items_price CHECK (price_energy >= 1),
    CONSTRAINT ck_shop_items_badge CHECK (required_badge IS NULL OR required_badge IN
        ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT', 'WEEK_TOP3'))
);

-- Giá theo Figma V2-04. Tab "Rương" (hộp quà ngẫu nhiên) ngoài GĐ2.
INSERT INTO shop_items (key, category, price_energy, required_badge, position) VALUES
    ('outfit-knight',     'OUTFIT', 600, NULL,        1),
    ('outfit-explorer',   'OUTFIT', 450, NULL,        2),
    ('outfit-dj',         'OUTFIT', 250, NULL,        3),
    ('frame-neon',        'FRAME',  300, NULL,        4),
    ('frame-fire-dragon', 'FRAME',  900, 'WEEK_TOP3', 5),
    ('theme-ocean',       'THEME',  500, NULL,        6),
    ('theme-space',       'THEME',  500, NULL,        7);

-- ─── Vật phẩm em sở hữu ────────────────────────────────────────────────────────────────────
-- Một dòng cho mỗi (học sinh, trung tâm, vật phẩm): năng lượng là của MỘT trung tâm nên đồ cũng vậy. Khoá chính là câu CHIẾM của
-- lệnh mua (INSERT ... ON CONFLICT DO NOTHING), nên mua hai lần chỉ có một dòng và một lần trừ.
-- category chép từ danh mục (khoá ngoại ghép giữ cho khớp) để unique index một phần bên dưới chặn hai món cùng loại cùng "đang dùng".
CREATE TABLE student_items (
    student_id uuid        NOT NULL,
    center_id  uuid        NOT NULL,
    item_key   varchar(40) NOT NULL,
    category   varchar(12) NOT NULL,
    equipped   boolean     DEFAULT false NOT NULL,
    bought_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_items PRIMARY KEY (student_id, center_id, item_key),
    CONSTRAINT fk_student_items_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_student_items_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_student_items_item FOREIGN KEY (item_key, category) REFERENCES shop_items (key, category)
);

CREATE UNIQUE INDEX ux_student_items_equipped ON student_items (student_id, center_id, category) WHERE equipped;
