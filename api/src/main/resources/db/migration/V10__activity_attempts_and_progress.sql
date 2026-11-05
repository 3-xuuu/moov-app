-- V10: học sinh làm bài (plan mục 4.9, tuần 4). Module learning.
-- Không có khoá ngoại tới courses, lessons, activities: giáo viên xoá bài trong bản nháp là việc bình thường, và nó không
-- được bị chặn (hay kéo theo xoá tiến độ) vì có học sinh đã làm bài đó. Học sinh và trung tâm thì có khoá ngoại.

-- ─── Lần nộp bài (module learning) ─────────────────────────────────────────────────────────
-- Mỗi lần nộp một dòng, giữ nguyên để báo cáo (tuần 6) và để gỡ rối khi phụ huynh hỏi.
-- client_attempt_id do app sinh (uuid) và UNIQUE: mạng lỗi thì app gửi lại cùng id, nên không bị tính điểm hai lần (plan
-- mục 4.9). Gửi lại thì trả đúng kết quả đã lưu (cột result), không chấm lại.
-- answer là đáp án học sinh gửi; result là kết quả chấm kèm đáp án đúng và lời giải (chỉ lộ SAU khi nộp).
-- course_version: bản đã xuất bản lúc chấm. counted: lần nộp ĐẦU của học sinh cho bài tập đó, chỉ lần này tính điểm (tuần 6).
CREATE TABLE activity_attempts (
    id                uuid          DEFAULT gen_random_uuid() PRIMARY KEY,
    client_attempt_id uuid          NOT NULL,
    student_id        uuid          NOT NULL,
    center_id         uuid          NOT NULL,
    course_id         uuid          NOT NULL,
    course_version    integer       NOT NULL,
    lesson_id         uuid          NOT NULL,
    activity_id       uuid          NOT NULL,
    activity_type     varchar(16)   NOT NULL,
    answer            jsonb         NOT NULL,
    result            jsonb         NOT NULL,
    fraction          numeric(5, 4) NOT NULL,
    points_possible   integer       NOT NULL,
    points_earned     integer       NOT NULL,
    counted           boolean       NOT NULL,
    created_at        timestamptz   DEFAULT now() NOT NULL,
    CONSTRAINT fk_activity_attempts_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_activity_attempts_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ux_activity_attempts_client UNIQUE (client_attempt_id),
    CONSTRAINT ck_activity_attempts_fraction CHECK (fraction BETWEEN 0 AND 1),
    CONSTRAINT ck_activity_attempts_points CHECK (points_possible >= 0 AND points_earned BETWEEN 0 AND points_possible)
);

CREATE INDEX ix_activity_attempts_student ON activity_attempts (student_id, center_id, activity_id, created_at DESC);

-- ─── Tiến độ theo bài tập (module learning) ────────────────────────────────────────────────
-- Một dòng cho mỗi (học sinh, trung tâm, bài tập), tạo ở lần nộp đầu và cộng dồn sau đó. Bảng cộng dồn thay cho SUM trên
-- activity_attempts mỗi lần mở trang (AGENTS.md, mục Hiệu năng). Tiến độ bài học và khoá học tính từ đây (số bài tập đã làm
-- trên tổng số), không có bảng lesson_progress riêng.
-- Đã có dòng ở đây nghĩa là học sinh đã làm bài tập ít nhất một lần, đúng hay sai (xem kết quả rồi đi tiếp).
-- first_*: kết quả lần nộp đầu, là phần tính điểm. best_fraction: lần tốt nhất, để hiển thị.
-- Gia hạn bằng mã mới không đụng tới bảng này, nên tiến độ cũ giữ nguyên (Câu 11).
CREATE TABLE activity_progress (
    student_id     uuid          NOT NULL,
    center_id      uuid          NOT NULL,
    course_id      uuid          NOT NULL,
    lesson_id      uuid          NOT NULL,
    activity_id    uuid          NOT NULL,
    first_fraction numeric(5, 4) NOT NULL,
    first_points   integer       NOT NULL,
    best_fraction  numeric(5, 4) NOT NULL,
    attempts       integer       DEFAULT 1 NOT NULL,
    completed_at   timestamptz   DEFAULT now() NOT NULL,
    updated_at     timestamptz   DEFAULT now() NOT NULL,
    CONSTRAINT pk_activity_progress PRIMARY KEY (student_id, center_id, activity_id),
    CONSTRAINT fk_activity_progress_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_activity_progress_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_activity_progress_fraction CHECK (first_fraction BETWEEN 0 AND 1 AND best_fraction BETWEEN 0 AND 1),
    CONSTRAINT ck_activity_progress_attempts CHECK (attempts >= 1)
);

CREATE INDEX ix_activity_progress_course ON activity_progress (student_id, center_id, course_id);

-- Hạn mức nộp bài mỗi giờ của một học sinh: một em học bình thường nộp mỗi 15 đến 20 giây (tối đa khoảng 240 lần/giờ).
INSERT INTO platform_settings (key, value) VALUES ('learning.attempts_per_hour', '1000');
