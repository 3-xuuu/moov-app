-- Đấu thực hành (Đấu trường): hai em cùng khoá nhận CÙNG MỘT bài dự án (Sân khấu Khối, Sân khấu Bé hay Xưởng App) và đua trong một khoảng thời gian. Mỗi em làm ở trình dựng
-- dự án quen thuộc và nộp như bài thường; trận chỉ ĐỌC các lần nộp từ lúc bắt đầu để so: nhiều tiêu chí rubric đạt hơn thắng, bằng nhau thì ai đạt sớm hơn thắng.
-- Giữ ở bảng riêng (không chung arena_matches) vì trận này không có câu hỏi, không tính điểm hạng và chạy hàng phút chứ không phải 10 giây một câu.
CREATE TABLE practice_duels (
    id                uuid         DEFAULT gen_random_uuid() NOT NULL,
    center_id         uuid         NOT NULL,
    code              varchar(6)   NOT NULL,
    course_id         uuid         NOT NULL,
    lesson_id         uuid         NOT NULL,
    activity_id       uuid         NOT NULL,
    task_title        varchar(200) NOT NULL,
    task_type         varchar(12)  NOT NULL,
    creator_id        uuid         NOT NULL,
    opponent_id       uuid,
    status            varchar(9)   DEFAULT 'WAITING' NOT NULL,
    created_at        timestamptz  DEFAULT now() NOT NULL,
    expires_at        timestamptz  NOT NULL,
    started_at        timestamptz,
    ends_at           timestamptz,
    finished_at       timestamptz,
    creator_fraction  numeric(5,4),
    opponent_fraction numeric(5,4),
    winner_id         uuid,
    creator_energy    integer      DEFAULT 0 NOT NULL,
    opponent_energy   integer      DEFAULT 0 NOT NULL,
    CONSTRAINT pk_practice_duels PRIMARY KEY (id),
    CONSTRAINT fk_practice_duels_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_practice_duels_creator FOREIGN KEY (creator_id) REFERENCES students(id),
    CONSTRAINT fk_practice_duels_opponent FOREIGN KEY (opponent_id) REFERENCES students(id),
    CONSTRAINT ck_practice_duels_status CHECK (status IN ('WAITING', 'RUNNING', 'DONE', 'CANCELLED')),
    CONSTRAINT ck_practice_duels_task_type CHECK (task_type IN ('BLOCK_STAGE', 'BLOCK_JR', 'APP_BUILDER')),
    CONSTRAINT ck_practice_duels_running CHECK (status NOT IN ('RUNNING', 'DONE') OR (opponent_id IS NOT NULL AND started_at IS NOT NULL AND ends_at IS NOT NULL))
);
-- Mã chỉ cần duy nhất giữa các trận còn mở của trung tâm; mỗi em chỉ tạo một trận chờ bạn một lúc.
CREATE UNIQUE INDEX ux_practice_duels_code ON practice_duels (center_id, code) WHERE status IN ('WAITING', 'RUNNING');
CREATE UNIQUE INDEX ux_practice_duels_waiting ON practice_duels (creator_id) WHERE status = 'WAITING';
CREATE INDEX ix_practice_duels_creator ON practice_duels (creator_id, created_at DESC);
CREATE INDEX ix_practice_duels_opponent ON practice_duels (opponent_id, created_at DESC) WHERE opponent_id IS NOT NULL;

INSERT INTO platform_settings (key, value) VALUES ('arena.practice_minutes', '10');
INSERT INTO platform_settings (key, value) VALUES ('arena.practice_wait_minutes', '15');
INSERT INTO platform_settings (key, value) VALUES ('arena.practice_energy_win', '30');
INSERT INTO platform_settings (key, value) VALUES ('arena.practice_energy_draw', '10');
INSERT INTO platform_settings (key, value) VALUES ('arena.practice_creates_per_hour', '10');
-- Kết quả trận vừa xong còn hiện ở màn thực hành chừng này phút.
INSERT INTO platform_settings (key, value) VALUES ('arena.practice_result_minutes', '10');
