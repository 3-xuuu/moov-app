-- Dự án tốt nghiệp (Nhóm 11, K5c). Mỗi khoá có tối đa MỘT bài học đánh dấu "dự án tốt nghiệp" (lessons.capstone), chứa một bài dự án (Sân khấu Bé, Sân khấu Khối hay Xưởng App). Em nộp
-- dự án kèm mô tả ngắn; giáo viên của trung tâm chấm theo 4 tiêu chí (ý tưởng, kỹ thuật, sáng tạo, trình bày), duyệt hay trả về sửa, trong hạn vài ngày làm việc. Chứng chỉ (K6) chỉ cấp khi
-- thi chứng chỉ đạt VÀ dự án tốt nghiệp được duyệt. Mỗi (học sinh, trung tâm, khoá) một dòng: nộp lại sau khi bị trả về là cập nhật dòng đó và tăng revision.
ALTER TABLE lessons ADD COLUMN capstone boolean NOT NULL DEFAULT false;
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_capstone CHECK (NOT capstone OR kind <> 'EXAM');
CREATE UNIQUE INDEX ux_lessons_capstone ON lessons (course_id) WHERE capstone;
COMMENT ON COLUMN lessons.capstone IS 'Bài học này là dự án tốt nghiệp của khoá (tối đa một mỗi khoá). Không áp cho đề thi.';

CREATE TABLE capstone_submissions (
    id              uuid         DEFAULT gen_random_uuid() NOT NULL,
    student_id      uuid         NOT NULL,
    center_id       uuid         NOT NULL,
    course_id       uuid         NOT NULL,
    lesson_id       uuid         NOT NULL,
    activity_id     uuid         NOT NULL,
    activity_type   varchar(20)  NOT NULL,
    description     varchar(600) NOT NULL,
    project_version integer      NOT NULL,
    status          varchar(10)  DEFAULT 'SUBMITTED' NOT NULL,
    revision        integer      DEFAULT 1 NOT NULL,
    submitted_at    timestamptz  DEFAULT now() NOT NULL,
    due_at          timestamptz  NOT NULL,
    graded_at       timestamptz,
    graded_by       uuid,
    scores          jsonb,
    comment         varchar(2000),
    CONSTRAINT pk_capstone_submissions PRIMARY KEY (id),
    CONSTRAINT ux_capstone_submissions_student UNIQUE (student_id, center_id, course_id),
    CONSTRAINT fk_capstone_submissions_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_capstone_submissions_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_capstone_submissions_staff FOREIGN KEY (graded_by) REFERENCES staff_users(id),
    CONSTRAINT ck_capstone_submissions_status CHECK (status IN ('SUBMITTED', 'APPROVED', 'REVISION')),
    CONSTRAINT ck_capstone_submissions_graded CHECK ((status = 'SUBMITTED') = (graded_at IS NULL)),
    CONSTRAINT ck_capstone_submissions_scores CHECK (status = 'SUBMITTED' OR scores IS NOT NULL)
);
CREATE INDEX ix_capstone_submissions_queue ON capstone_submissions (center_id, status, submitted_at);
COMMENT ON TABLE capstone_submissions IS 'Bài nộp dự án tốt nghiệp. scores: {idea, technique, creativity, presentation} mỗi tiêu chí 1 đến 5. project_version: version của dự án lúc nộp (giáo viên xem dự án đang lưu qua màn xem chỉ đọc của từng loại).';

INSERT INTO platform_settings (key, value) VALUES
    ('capstone.working_days', '3'),
    ('capstone.submits_per_hour', '10');
