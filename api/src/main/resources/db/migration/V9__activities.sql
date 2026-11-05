-- V9: bài tập (Activity, cấp 4) trong Studio, tuần 4 (plan mục 4.8). Mới có phần soạn; học sinh làm bài (activity_attempts,
-- lesson_progress) thêm ở migration sau.

-- ─── Activity (module content) ─────────────────────────────────────────────────────────────
-- type chọn schema của content (mỗi loại một record Java, kiểm tra ở ActivityValidator). Đổi loại bài = xoá rồi tạo lại,
-- vì nội dung của hai loại không dùng lại được cho nhau.
-- content là JSONB đã kiểm tra và chuẩn hoá lúc lưu: KHÔNG chứa đường dẫn hay URL media, chỉ chứa id của media_assets.
-- points: điểm tối đa của bài (XP tính từ đây, tuần 6). 0 là bài không chấm (CONTENT, FLASHCARD).
-- UNIQUE (lesson_id, position) hoãn tới cuối transaction để đổi thứ tự bằng một câu UPDATE, giống module và bài học.
CREATE TABLE activities (
    id         uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id  uuid         NOT NULL,
    course_id  uuid         NOT NULL,
    lesson_id  uuid         NOT NULL,
    type       varchar(16)  NOT NULL,
    title      varchar(200) NOT NULL,
    points     integer      NOT NULL,
    position   integer      NOT NULL,
    content    jsonb        NOT NULL,
    created_at timestamptz  DEFAULT now() NOT NULL,
    updated_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT fk_activities_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_activities_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT fk_activities_lesson FOREIGN KEY (lesson_id) REFERENCES lessons(id),
    CONSTRAINT ux_activities_position UNIQUE (lesson_id, position) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT ck_activities_type CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC')),
    CONSTRAINT ck_activities_title CHECK (length(btrim(title)) > 0),
    CONSTRAINT ck_activities_points CHECK (points BETWEEN 0 AND 1000),
    CONSTRAINT ck_activities_position CHECK (position > 0)
);

CREATE INDEX ix_activities_center ON activities (center_id, course_id);

-- ─── Media mà bài đang dùng (module content) ───────────────────────────────────────────────
-- Một dòng cho mỗi (bài, media) trong BẢN NHÁP. Có hai việc: xoá media đang dùng bị chặn (409 MEDIA_IN_USE) mà không phải
-- quét JSON của mọi bài, và khoá ngoại là lưới đỡ cuối nếu có đường nào quên kiểm tra. Xoá bài thì xoá theo (CASCADE).
CREATE TABLE activity_media (
    activity_id uuid NOT NULL,
    media_id    uuid NOT NULL,
    CONSTRAINT pk_activity_media PRIMARY KEY (activity_id, media_id),
    CONSTRAINT fk_activity_media_activity FOREIGN KEY (activity_id) REFERENCES activities(id) ON DELETE CASCADE,
    CONSTRAINT fk_activity_media_media FOREIGN KEY (media_id) REFERENCES media_assets(id)
);

CREATE INDEX ix_activity_media_media ON activity_media (media_id);

-- ─── Media mà bản đã xuất bản đang dùng (module content) ───────────────────────────────────
-- Ghi lúc xuất bản. Không có khoá ngoại tới media_assets: nếu có, media đã từng xuất bản sẽ không bao giờ xoá được và
-- quota không lấy lại được. Chỉ bản MỚI NHẤT của mỗi khoá tính là "đang dùng" (học sinh chỉ đọc bản đó).
CREATE TABLE course_version_media (
    version_id uuid NOT NULL,
    media_id   uuid NOT NULL,
    CONSTRAINT pk_course_version_media PRIMARY KEY (version_id, media_id),
    CONSTRAINT fk_course_version_media_version FOREIGN KEY (version_id) REFERENCES course_versions(id)
);

CREATE INDEX ix_course_version_media_media ON course_version_media (media_id);

INSERT INTO platform_settings (key, value) VALUES ('content.max_activities_per_lesson', '50');
