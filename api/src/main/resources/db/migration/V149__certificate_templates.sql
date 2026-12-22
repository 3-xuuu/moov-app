-- Mẫu chứng chỉ của trung tâm (12/2026). V147 thuộc nhánh giọng đọc AI trả phí.

CREATE TABLE certificate_templates (
    center_id       uuid         NOT NULL,
    title_en        varchar(60),
    title_vi        varchar(60),
    statement_en    varchar(120),
    statement_vi    varchar(120),
    primary_color   varchar(7),
    accent_color    varchar(7),
    show_logo       boolean      NOT NULL DEFAULT false,
    show_score      boolean      NOT NULL DEFAULT true,
    signer_name     varchar(80),
    signer_title    varchar(80),
    signature_key   varchar(200),
    stamp_key       varchar(200),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_certificate_templates PRIMARY KEY (center_id),
    CONSTRAINT fk_certificate_templates_center_id FOREIGN KEY (center_id) REFERENCES centers (id) ON DELETE CASCADE,
    CONSTRAINT ck_certificate_templates_primary_color CHECK (primary_color ~ '^#[0-9a-f]{6}$'),
    CONSTRAINT ck_certificate_templates_accent_color CHECK (accent_color ~ '^#[0-9a-f]{6}$')
);
COMMENT ON TABLE certificate_templates IS 'Mẫu chứng chỉ, một mẫu mỗi trung tâm, bố cục cố định. Trung tâm chưa lưu mẫu thì dùng mẫu mặc định. Ảnh chữ ký và con dấu nằm ở bucket riêng tư, không xoá khi thay: chứng chỉ đã cấp còn trỏ tới';

ALTER TABLE certificates ADD COLUMN template jsonb;
COMMENT ON COLUMN certificates.template IS 'Mẫu chụp lúc cấp (kèm key logo, chữ ký, con dấu): đổi mẫu sau này không đổi chứng chỉ đã phát. NULL là mẫu mặc định';

-- Dựng PDF giải mã tới ba ảnh: hạn mức mỗi học sinh (tải) và mỗi trung tâm (xem thử).
INSERT INTO platform_settings (key, value) VALUES ('certificate.pdfs_per_hour', '60');

-- Đề chứng chỉ là bài cuối khoá (chủ dự án chốt 22/12): mở khi em xong mọi bài học và nộp mọi đề khác, nên mức "16 bài" không còn dùng.
DELETE FROM platform_settings WHERE key = 'exam.cert_min_lessons_done';

-- Chữ điều kiện nhận chứng chỉ đã seed ở V141: chỉ đổi đúng hai tiêu đề cũ, chữ giáo viên đã sửa giữ nguyên.
UPDATE courses SET overview = replace(replace(overview::text,
        'Hoàn thành ≥ {minLessons}/{lessonsTotal} bài', 'Hoàn thành cả {minLessons} bài học'),
        'Làm ít nhất 1 bài thi thử', 'Làm hết các bài thi trước đó')::jsonb
 WHERE overview::text LIKE '%{minLessons}/{lessonsTotal}%' OR overview::text LIKE '%Làm ít nhất 1 bài thi thử%';

UPDATE course_texts SET overview = replace(replace(overview::text,
        'Finish at least {minLessons} of {lessonsTotal} lessons', 'Finish all {minLessons} lessons'),
        'Take at least 1 mock exam', 'Take every earlier exam')::jsonb
 WHERE overview::text LIKE '%Finish at least {minLessons} of%' OR overview::text LIKE '%Take at least 1 mock exam%';
