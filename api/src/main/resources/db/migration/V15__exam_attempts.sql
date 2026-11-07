-- V15: làm bài thi (plan mục 4.9, tuần 5, lát B4b). Module learning.
-- Một lần thi là một dòng. Giờ tính ở server: deadline_at đặt lúc bắt đầu và không đổi; đáp án lưu nháp trong answers
-- (activityId -> câu trả lời, chưa chấm, KHÔNG trả đáp án đúng giữa lúc thi); nộp (hay hết giờ) mới chấm cả đề một lần.
-- version_id: bản đề (course_versions.id) lúc bắt đầu thi. Chấm theo bản này, nên giáo viên xuất bản lại giữa chừng không làm đổi đề
-- đang thi. Không có khoá ngoại tới courses, lessons, course_versions (giáo viên xoá bài trong bản nháp là việc bình thường,
-- như activity_attempts); học sinh và trung tâm thì có.
-- auto_submitted: hết giờ mà chưa nộp, server tự nộp những gì đã lưu (chấm lười khi học sinh quay lại, không có job nền).
-- result: kết quả chấm kèm đáp án đúng, điểm theo phần; chỉ có khi SUBMITTED.
-- ux_exam_attempts_open: mỗi (học sinh, trung tâm, bài thi) chỉ một lần thi đang mở; thi lại là một dòng mới sau khi nộp.
CREATE TABLE exam_attempts (
    id             uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    student_id     uuid        NOT NULL,
    center_id      uuid        NOT NULL,
    course_id      uuid        NOT NULL,
    lesson_id      uuid        NOT NULL,
    version_id     uuid        NOT NULL,
    status         varchar(16) DEFAULT 'IN_PROGRESS' NOT NULL,
    started_at     timestamptz DEFAULT clock_timestamp() NOT NULL,
    deadline_at    timestamptz NOT NULL,
    submitted_at   timestamptz,
    auto_submitted boolean     DEFAULT false NOT NULL,
    answers        jsonb       DEFAULT '{}'::jsonb NOT NULL,
    result         jsonb,
    points_earned  integer,
    points_possible integer,
    CONSTRAINT fk_exam_attempts_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_exam_attempts_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_exam_attempts_status CHECK (status IN ('IN_PROGRESS', 'SUBMITTED')),
    CONSTRAINT ck_exam_attempts_submitted CHECK ((status = 'SUBMITTED') = (submitted_at IS NOT NULL AND result IS NOT NULL)),
    CONSTRAINT ck_exam_attempts_deadline CHECK (deadline_at > started_at)
);

CREATE UNIQUE INDEX ux_exam_attempts_open ON exam_attempts (student_id, center_id, lesson_id) WHERE status = 'IN_PROGRESS';
-- Lần thi mới nhất của học sinh ở một bài thi, và báo cáo của giáo viên theo bài thi (tuần 6).
CREATE INDEX ix_exam_attempts_student ON exam_attempts (student_id, center_id, lesson_id, started_at DESC);
CREATE INDEX ix_exam_attempts_lesson ON exam_attempts (center_id, lesson_id, started_at DESC);

INSERT INTO platform_settings (key, value) VALUES
    -- Số lần bắt đầu hoặc mở lại bài thi mỗi giờ của một học sinh.
    ('exam.starts_per_hour', '20'),
    -- Dung sai (giây) sau deadline cho lần lưu và nộp cuối, bù độ trễ mạng. Quá mức này server tự nộp phần đã lưu.
    ('exam.grace_seconds', '30'),
    -- Lần lưu nháp mỗi giờ của một học sinh: app tự lưu khi học sinh gõ bài viết hay đổi đáp án, nên rộng hơn nhiều so với
    -- learning.attempts_per_hour (mỗi lần nộp một bài tập).
    ('exam.saves_per_hour', '3000');
