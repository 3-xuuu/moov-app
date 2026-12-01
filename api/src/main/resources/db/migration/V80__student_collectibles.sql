-- C7 (nhóm 6b): đồ sưu tầm giấu trong các phòng của bản đồ thế giới. Em chạm đúng đồ vật trong một phòng đã mở thì "tìm thấy" món đó; không thưởng năng lượng hay XP (chỉ để sưu tầm,
-- album ở Hồ sơ). Danh mục món nằm trong code (`Collectibles.CATALOG`), api có danh sách cho phép: world và item_key chỉ để lưu, kiểm ở service chứ không ràng buộc bằng bảng.
-- Của MỘT trung tâm (như XP và đồ cửa hàng): cùng một em ở hai trung tâm có hai album riêng.
CREATE TABLE student_collectibles (
    student_id uuid        NOT NULL,
    center_id  uuid        NOT NULL,
    world      varchar(20) NOT NULL,
    item_key   varchar(40) NOT NULL,
    found_at   timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_collectibles PRIMARY KEY (student_id, center_id, world, item_key),
    CONSTRAINT fk_student_collectibles_student FOREIGN KEY (student_id) REFERENCES students (id),
    CONSTRAINT fk_student_collectibles_center FOREIGN KEY (center_id) REFERENCES centers (id)
);
