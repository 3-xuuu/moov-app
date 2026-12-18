-- Nội dung riêng của trung tâm cho trang giới thiệu khoá (module shop): lời giới thiệu, liên hệ, giáo viên chấm bài, ảnh, cảm nhận phụ huynh.
-- Khoá thư viện của Moov dùng được ở nhiều trung tâm nên khoá chính là (trung tâm, khoá).
-- Trang vẫn tự dựng từ dữ liệu khoá (docs/MOOV_APP_TRANG_GIOI_THIEU_KHOA_PLAN.md); dòng này chỉ THÊM phần riêng. Không có dòng = trang bật, không có phần riêng.
CREATE TABLE course_landings (
    course_id     uuid          NOT NULL,
    center_id     uuid          NOT NULL,
    enabled       boolean       NOT NULL DEFAULT true,
    intro         varchar(300),
    phone         varchar(20),
    zalo_url      varchar(80),
    grader_name   varchar(80),
    grader_bio    varchar(200),
    testimonials  jsonb         NOT NULL DEFAULT '[]'::jsonb,
    blocked       boolean       NOT NULL DEFAULT false,
    blocked_reason varchar(200),
    updated_at    timestamptz   NOT NULL DEFAULT now(),
    updated_by    uuid,
    CONSTRAINT pk_course_landings PRIMARY KEY (center_id, course_id),
    CONSTRAINT fk_course_landings_course_id FOREIGN KEY (course_id) REFERENCES courses (id),
    CONSTRAINT fk_course_landings_center_id FOREIGN KEY (center_id) REFERENCES centers (id),
    CONSTRAINT ck_course_landings_testimonials CHECK (jsonb_typeof(testimonials) = 'array' AND jsonb_array_length(testimonials) <= 6)
);
CREATE INDEX ix_course_landings_center ON course_landings (center_id);
COMMENT ON TABLE course_landings IS
    'Phần riêng của trung tâm trên trang giới thiệu khoá cho phụ huynh. Chữ qua FreeTextPolicy (không số điện thoại, đường dẫn trong chữ tự do; liên hệ có ô riêng). blocked do Moov admin đặt: gỡ trang khỏi công khai.';
COMMENT ON COLUMN course_landings.testimonials IS 'Tối đa 6 mục {quote, author}: phụ huynh đồng ý cho đăng, do trung tâm tự chịu trách nhiệm; Moov không xác minh.';

CREATE TABLE course_landing_images (
    course_id   uuid         NOT NULL,
    slot        varchar(16)  NOT NULL,
    center_id   uuid         NOT NULL,
    url         text         NOT NULL,
    hash        varchar(16)  NOT NULL,
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_course_landing_images PRIMARY KEY (center_id, course_id, slot),
    CONSTRAINT fk_course_landing_images_course_id FOREIGN KEY (course_id) REFERENCES courses (id),
    CONSTRAINT fk_course_landing_images_center_id FOREIGN KEY (center_id) REFERENCES centers (id),
    CONSTRAINT ck_course_landing_images_slot CHECK (slot IN ('hero', 'grader', 'certificate', 'activity1', 'activity2', 'activity3', 'activity4'))
);
COMMENT ON TABLE course_landing_images IS 'Ảnh trang giới thiệu khoá: bucket công khai, URL có hash nội dung nên đổi ảnh ra URL mới. Ảnh vẽ lại từ đầu, không mang metadata.';

INSERT INTO platform_settings (key, value) VALUES ('shop.landing_edits_per_hour', '60'), ('shop.landing_uploads_per_hour', '20');
