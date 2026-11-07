-- V16: XP, streak, huy hiệu, bảng xếp hạng tuần (plan mục 4.9, tuần 6, lát B5). Module learning; cột bật tắt bảng xếp hạng thuộc `center`.
-- Số liệu tổng hợp nằm ở các bảng cộng dồn, cập nhật ngay lúc ghi lần nộp (cùng transaction với activity_progress): mở trang chủ
-- hay bảng xếp hạng không bao giờ SUM trên activity_attempts (AGENTS.md, mục Hiệu năng).

-- ─── Thống kê của học sinh ở một trung tâm ─────────────────────────────────────────────────
-- xp_total: tổng điểm của lần làm ĐẦU mỗi bài tập (first_points), không tính làm lại.
-- streak_current: số ngày liên tiếp có ít nhất một lần nộp bài, ngày tính theo múi giờ của trung tâm; last_active_date là ngày gần
-- nhất theo múi giờ đó. Streak đã đứt (last_active_date trước hôm qua) vẫn nằm ở đây tới lần học tiếp theo: khi đọc thì tính lại.
-- nickname: tên hiện trên bảng xếp hạng (không bao giờ tên thật hay SĐT). NULL là không hiện: học sinh phải tự đặt biệt danh mới
-- vào bảng xếp hạng (dữ liệu của trẻ em). Biệt danh duy nhất trong một trung tâm, không phân biệt hoa thường.
CREATE TABLE student_stats (
    student_id           uuid        NOT NULL,
    center_id            uuid        NOT NULL,
    xp_total             integer     DEFAULT 0 NOT NULL,
    activities_completed integer     DEFAULT 0 NOT NULL,
    streak_current       integer     DEFAULT 0 NOT NULL,
    streak_best          integer     DEFAULT 0 NOT NULL,
    last_active_date     date,
    nickname             varchar(20),
    updated_at           timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_stats PRIMARY KEY (student_id, center_id),
    CONSTRAINT fk_student_stats_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_student_stats_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_student_stats_counts CHECK (xp_total >= 0 AND activities_completed >= 0 AND streak_current >= 0 AND streak_best >= streak_current),
    CONSTRAINT ck_student_stats_nickname CHECK (nickname IS NULL OR length(btrim(nickname)) >= 2)
);

CREATE UNIQUE INDEX ux_student_stats_nickname ON student_stats (center_id, lower(nickname)) WHERE nickname IS NOT NULL;

-- ─── Huy hiệu ──────────────────────────────────────────────────────────────────────────────
-- Luật mở huy hiệu viết trong code (Badge). scope: id khoá học (huy hiệu theo khoá), id bài thi (đề thi điểm tuyệt đối), hoặc chuỗi
-- rỗng. Đã có thì không mở lại (khoá chính chặn), nên chạy lại hay song song đều an toàn.
CREATE TABLE student_badges (
    student_id uuid        NOT NULL,
    center_id  uuid        NOT NULL,
    badge      varchar(32) NOT NULL,
    scope      varchar(40) DEFAULT '' NOT NULL,
    earned_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_student_badges PRIMARY KEY (student_id, center_id, badge, scope),
    CONSTRAINT fk_student_badges_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_student_badges_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_student_badges_badge CHECK (badge IN ('FIRST_ACTIVITY', 'STREAK_3', 'STREAK_7', 'STREAK_30', 'COURSE_25', 'COURSE_50', 'COURSE_100', 'EXAM_PERFECT'))
);

-- ─── XP theo tuần ──────────────────────────────────────────────────────────────────────────
-- Một dòng cho mỗi (trung tâm, tuần, học sinh, khoá học): bảng xếp hạng của khoá đọc thẳng, bảng xếp hạng cả trung tâm cộng các khoá.
-- week_start là thứ Hai của tuần theo múi giờ của trung tâm. Không có khoá ngoại tới courses (như activity_progress). Dòng của tuần
-- cũ giữ lại (lịch sử); job dọn là việc sau pilot.
CREATE TABLE weekly_xp (
    center_id  uuid    NOT NULL,
    week_start date    NOT NULL,
    student_id uuid    NOT NULL,
    course_id  uuid    NOT NULL,
    xp         integer NOT NULL,
    CONSTRAINT pk_weekly_xp PRIMARY KEY (center_id, week_start, student_id, course_id),
    CONSTRAINT fk_weekly_xp_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_weekly_xp_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_weekly_xp CHECK (xp >= 0)
);

CREATE INDEX ix_weekly_xp_course ON weekly_xp (center_id, week_start, course_id);

-- Trung tâm tắt được bảng xếp hạng (plan mục 2, điểm 5). Mặc định bật.
ALTER TABLE centers ADD COLUMN leaderboard_enabled boolean DEFAULT true NOT NULL;
