-- V40: thời gian học, lịch sử học và cấp độ (plan GĐ2 mục 4, lát B11). Module learning.

-- ─── Thời gian đo ở app ────────────────────────────────────────────────────────────────────
-- active_ms: mili giây app đo lúc em đang mở bài tập (dừng khi rời tab). App gửi kèm lần nộp; server chặn trong khoảng
-- [0, learning.max_active_ms] vì con số do client đo nên không tin được. Lần gửi lại cùng client_attempt_id không cộng (chỉ
-- nhánh INSERT mới ghi). Lần nộp trong đề thi luôn 0: thời gian đề thi cộng một lần ở study_days lúc chấm.
ALTER TABLE activity_attempts ADD COLUMN active_ms integer DEFAULT 0 NOT NULL;
ALTER TABLE activity_attempts ADD CONSTRAINT ck_activity_attempts_active_ms CHECK (active_ms >= 0);

-- ─── Ngày học ──────────────────────────────────────────────────────────────────────────────
-- Một dòng cho mỗi (học sinh, trung tâm, ngày, bài học): cho màn lịch sử học và dashboard phụ huynh đọc thẳng, không SUM trên
-- activity_attempts (AGENTS.md, mục Hiệu năng). Cập nhật cùng transaction ghi lần nộp.
-- day: ngày theo múi giờ của trung tâm, lưu thẳng (đổi múi giờ sau này không làm ngày cũ nhảy sang ngày khác).
-- Các cột đếm chỉ tính lần làm ĐẦU của từng bài tập (như XP), để làm lại không làm số bài và điểm phình ra:
--   activities_done = số bài tập làm lần đầu (kể cả bài không chấm điểm: thẻ từ, bài đọc);
--   scored_done = trong số đó, số bài CÓ chấm điểm (điểm tối đa > 0): mẫu số của độ đúng, vì bài không chấm không bao giờ "đúng";
--   first_points / max_points = điểm đạt / điểm tối đa của các bài đó;
--   first_correct = số bài chấm điểm đúng hoàn toàn ngay lần đầu; xp = XP đã cộng.
-- active_ms là tổng thời gian đo được của MỌI lần nộp (kể cả làm lại), vì làm lại cũng là thời gian em bỏ ra. Lưu mili giây, không làm
-- tròn giây, để nhiều lần nộp ngắn không cộng ra 0; API đổi sang giây lúc trả.
-- course_id để lấy tên khoá lúc đọc; không có khoá ngoại tới courses và lessons (như activity_progress: giáo viên xoá bài là chuyện thường).
CREATE TABLE study_days (
    student_id      uuid        NOT NULL,
    center_id       uuid        NOT NULL,
    day             date        NOT NULL,
    lesson_id       uuid        NOT NULL,
    course_id       uuid        NOT NULL,
    activities_done integer     DEFAULT 0 NOT NULL,
    scored_done     integer     DEFAULT 0 NOT NULL,
    first_points    integer     DEFAULT 0 NOT NULL,
    max_points      integer     DEFAULT 0 NOT NULL,
    first_correct   integer     DEFAULT 0 NOT NULL,
    xp              integer     DEFAULT 0 NOT NULL,
    active_ms       integer     DEFAULT 0 NOT NULL,
    updated_at      timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_study_days PRIMARY KEY (student_id, center_id, day, lesson_id),
    CONSTRAINT fk_study_days_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_study_days_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_study_days_counts CHECK (activities_done >= 0 AND first_points >= 0 AND max_points >= first_points
                                           AND scored_done BETWEEN 0 AND activities_done AND first_correct BETWEEN 0 AND scored_done AND xp >= 0 AND active_ms >= 0)
);

-- ─── Setting ───────────────────────────────────────────────────────────────────────────────
-- Trần thời gian của một lần nộp: 10 phút. Em ngồi lâu hơn thì app vẫn gửi, server chỉ cộng tới trần.
INSERT INTO platform_settings (key, value) VALUES ('learning.max_active_ms', '600000');
-- Trần thời gian của một dòng ngày học (một bài học trong một ngày): 8 giờ. Số do client đo, hạn mức nộp bài (600 lần/giờ) cho phép
-- gửi 600.000 ms mỗi lần, nên cần thêm trần theo ngày để dashboard phụ huynh không hiện hàng chục giờ học trong một ngày.
INSERT INTO platform_settings (key, value) VALUES ('learning.max_active_ms_per_day', '28800000');
-- Số ngày tối đa của một lần hỏi lịch sử học (chặn câu SELECT rộng).
INSERT INTO platform_settings (key, value) VALUES ('learning.history_max_days', '92');
-- Cấp độ là hàm của xp_total: lên từ cấp n sang n+1 cần base + step * (n - 1) XP (cấp 1 tới 2: 100, 2 tới 3: 150, ...).
INSERT INTO platform_settings (key, value) VALUES ('gamification.level_base_xp', '100');
INSERT INTO platform_settings (key, value) VALUES ('gamification.level_step_xp', '50');
