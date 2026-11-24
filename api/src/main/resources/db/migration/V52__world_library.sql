CREATE TABLE worlds (
    slug varchar(20) PRIMARY KEY,
    name_vi varchar(100) NOT NULL,
    name_en varchar(100) NOT NULL,
    description_vi text NOT NULL DEFAULT '',
    description_en text NOT NULL DEFAULT '',
    planet_image_url varchar(2048),
    map_image_url varchar(2048),
    print_image_url varchar(2048),
    planet_image_key varchar(512),
    map_image_key varchar(512),
    print_image_key varchar(512),
    active boolean NOT NULL DEFAULT true,
    position integer NOT NULL,
    CONSTRAINT ck_worlds_slug CHECK (slug ~ '^[a-z][a-z0-9-]{1,19}$'),
    CONSTRAINT ck_worlds_position CHECK (position >= 0)
);

COMMENT ON TABLE worlds IS 'Thư viện thế giới dùng chung cho khoá học, trang công khai và thẻ in; slug được giữ để bảo toàn snapshot.';

INSERT INTO worlds (slug, name_vi, name_en, position) VALUES
    ('sky', 'Bầu trời', 'Sky', 0),
    ('jungle', 'Rừng xanh', 'Jungle', 1),
    ('ocean', 'Đại dương', 'Ocean', 2),
    ('pyramid', 'Kim tự tháp', 'Pyramid', 3),
    ('space', 'Không gian', 'Space', 4),
    ('robot', 'Robot', 'Robot', 5),
    ('ice', 'Băng giá', 'Ice', 6),
    ('castle', 'Lâu đài', 'Castle', 7);

ALTER TABLE courses DROP CONSTRAINT ck_courses_world;
ALTER TABLE courses ADD CONSTRAINT fk_courses_world FOREIGN KEY (world) REFERENCES worlds(slug);
