-- Khoá nhiều ngôn ngữ (3/12): MỘT khoá, cùng cấu trúc (chương, bài học, bài tập, đáp án, điểm, id), chỉ CHỮ có thêm bản theo ngôn ngữ. Thay cho "dịch ra khoá mới".
-- Ngôn ngữ gốc là courses.teaching_language; extra_languages là các ngôn ngữ thêm (không chứa ngôn ngữ gốc, kiểm ở service). Bản chữ của ngôn ngữ thêm nằm ở bốn bảng *_texts;
-- thiếu dòng nào thì phát bằng chữ gốc.
ALTER TABLE courses ADD COLUMN extra_languages text[] DEFAULT '{}' NOT NULL;
ALTER TABLE courses ADD CONSTRAINT ck_courses_extra_languages CHECK (extra_languages <@ ARRAY['en', 'vi']::text[]);

CREATE TABLE course_texts (
    course_id   uuid          NOT NULL,
    lang        varchar(2)    NOT NULL,
    title       varchar(200)  NOT NULL,
    description varchar(2000),
    updated_at  timestamptz   DEFAULT now() NOT NULL,
    CONSTRAINT pk_course_texts PRIMARY KEY (course_id, lang),
    CONSTRAINT fk_course_texts_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT ck_course_texts_lang CHECK (lang IN ('en', 'vi')),
    CONSTRAINT ck_course_texts_title CHECK (length(btrim(title)) > 0)
);

CREATE TABLE module_texts (
    module_id  uuid         NOT NULL,
    lang       varchar(2)   NOT NULL,
    title      varchar(200) NOT NULL,
    updated_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_module_texts PRIMARY KEY (module_id, lang),
    CONSTRAINT fk_module_texts_module FOREIGN KEY (module_id) REFERENCES course_modules(id) ON DELETE CASCADE,
    CONSTRAINT ck_module_texts_lang CHECK (lang IN ('en', 'vi')),
    CONSTRAINT ck_module_texts_title CHECK (length(btrim(title)) > 0)
);

CREATE TABLE lesson_texts (
    lesson_id  uuid         NOT NULL,
    lang       varchar(2)   NOT NULL,
    title      varchar(200) NOT NULL,
    updated_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_lesson_texts PRIMARY KEY (lesson_id, lang),
    CONSTRAINT fk_lesson_texts_lesson FOREIGN KEY (lesson_id) REFERENCES lessons(id) ON DELETE CASCADE,
    CONSTRAINT ck_lesson_texts_lang CHECK (lang IN ('en', 'vi')),
    CONSTRAINT ck_lesson_texts_title CHECK (length(btrim(title)) > 0)
);

-- Bản ngôn ngữ của một bài tập: tên và nội dung ĐẦY ĐỦ (qua ActivityCodec, và cùng "khung" với bản gốc: ActivitySkeletons). stale = bản gốc vừa đổi cấu trúc làm bản này lệch khung:
-- không phát, rơi về chữ gốc cho tới khi giáo viên sửa lại. source: AI (do AI dịch) hay TEACHER (giáo viên sửa).
CREATE TABLE activity_texts (
    activity_id uuid         NOT NULL,
    lang        varchar(2)   NOT NULL,
    title       varchar(200) NOT NULL,
    content     jsonb        NOT NULL,
    stale       boolean      DEFAULT false NOT NULL,
    source      varchar(8)   NOT NULL,
    follows_base boolean     DEFAULT false NOT NULL,
    updated_at  timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_activity_texts PRIMARY KEY (activity_id, lang),
    CONSTRAINT fk_activity_texts_activity FOREIGN KEY (activity_id) REFERENCES activities(id) ON DELETE CASCADE,
    CONSTRAINT ck_activity_texts_lang CHECK (lang IN ('en', 'vi')),
    CONSTRAINT ck_activity_texts_source CHECK (source IN ('AI', 'TEACHER'))
);

COMMENT ON COLUMN activity_texts.follows_base IS 'Khoá ngoại ngữ (chỉ dịch phần hướng dẫn): chữ em học đi theo bài gốc (sửa bài gốc thì bản này được dựng lại), chỉ tên và lời giải thích là của bản dịch.';
COMMENT ON TABLE course_texts IS 'Tên và mô tả của khoá ở ngôn ngữ thêm; thiếu dòng thì phát chữ gốc.';
COMMENT ON TABLE module_texts IS 'Tên chương ở ngôn ngữ thêm; thiếu dòng thì phát chữ gốc.';
COMMENT ON TABLE lesson_texts IS 'Tên bài học ở ngôn ngữ thêm; thiếu dòng thì phát chữ gốc.';
COMMENT ON TABLE activity_texts IS 'Bản chữ theo ngôn ngữ của bài tập (khoá nhiều ngôn ngữ): cùng khung với bài gốc, chỉ khác chữ.';
