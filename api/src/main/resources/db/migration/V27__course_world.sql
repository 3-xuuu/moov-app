-- Thế giới của khoá học (plan mục "Web công khai", "Còn lại"): app học sinh vẽ hành tinh và bản đồ theo thế giới.
-- Chỉ là giao diện, không đổi cách học hay chấm điểm. NULL = trung tâm chưa chọn: app tự chọn một thế giới cố định theo id
-- khoá. Danh sách khớp `WORLDS` ở web/src/features/public-site/worlds.ts; thêm thế giới thì sửa cả hai nơi.
-- Học sinh đọc giá trị này từ bản đã xuất bản (snapshot schema 4), như tên khoá: đổi thế giới phải xuất bản lại.
ALTER TABLE courses ADD COLUMN world varchar(20);
ALTER TABLE courses ADD CONSTRAINT ck_courses_world
    CHECK (world IS NULL OR world IN ('sky', 'jungle', 'ocean', 'pyramid', 'space', 'robot', 'ice', 'castle'));

COMMENT ON COLUMN courses.world IS 'Thế giới hiển thị trong app học sinh (sky, jungle, ocean, pyramid, space, robot, ice, castle). NULL: app tự chọn theo id khoá.';
