-- B22 (plan GĐ3, mục 4.1): lõi Đấu trường. Trận chạy trong RAM của MỘT instance api (ArenaEngine); DB giữ mùa, chủ đề, bộ câu, kết quả và điểm hạng.
-- Trận đang dở lúc api khởi động bị đánh dấu ABANDONED (không cộng hay trừ điểm hạng).

-- ─── Mùa ───────────────────────────────────────────────────────────────────────────────────
-- Điểm hạng tính theo (học sinh, trung tâm, mùa): sang mùa mới là bảng điểm mới. Mùa hiện tại là mùa chứa thời điểm bây giờ; không có mùa nào thì không xếp hàng được.
-- Không có ràng buộc loại trừ chồng lấn (cần extension btree_gist): màn quản lý mùa (A10) tự kiểm.
CREATE TABLE arena_seasons (
    id         uuid         DEFAULT gen_random_uuid() NOT NULL,
    name       varchar(60)  NOT NULL,
    starts_at  timestamptz  NOT NULL,
    ends_at    timestamptz  NOT NULL,
    created_at timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_arena_seasons PRIMARY KEY (id),
    CONSTRAINT ck_arena_seasons_range CHECK (ends_at > starts_at)
);
COMMENT ON TABLE arena_seasons IS 'Mùa Đấu trường. Điểm hạng tính riêng mỗi mùa. Mùa hiện tại là mùa chứa thời điểm bây giờ; A10 (Moov admin) quản lý.';

-- ─── Chủ đề và bộ câu ──────────────────────────────────────────────────────────────────────
-- kind GENERATED: câu do server sinh theo cấp độ (Toán nhanh, không cần soạn). BANK: Moov soạn trong arena_questions.
CREATE TABLE arena_topics (
    id         uuid        DEFAULT gen_random_uuid() NOT NULL,
    key        varchar(30) NOT NULL,
    name       varchar(60) NOT NULL,
    kind       varchar(10) NOT NULL,
    enabled    boolean     DEFAULT true NOT NULL,
    sort_order integer     DEFAULT 0 NOT NULL,
    created_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_arena_topics PRIMARY KEY (id),
    CONSTRAINT ux_arena_topics_key UNIQUE (key),
    CONSTRAINT ck_arena_topics_kind CHECK (kind IN ('GENERATED', 'BANK')),
    CONSTRAINT ck_arena_topics_key CHECK (key ~ '^[a-z0-9-]{1,30}$')
);
COMMENT ON TABLE arena_topics IS 'Chủ đề Đấu trường. GENERATED: server sinh câu (Toán nhanh). BANK: lấy từ arena_questions. Tên hiển thị do Moov đặt, em chỉ thấy key và tên.';

-- Mọi câu là trắc nghiệm 4 lựa chọn. correct_index là ĐÁP ÁN: chỉ api đọc, không bao giờ gửi cho em trước khi câu hết giờ.
CREATE TABLE arena_questions (
    id            uuid          DEFAULT gen_random_uuid() NOT NULL,
    topic_id      uuid          NOT NULL,
    prompt        varchar(300)  NOT NULL,
    options       jsonb         NOT NULL,
    correct_index smallint      NOT NULL,
    enabled       boolean       DEFAULT true NOT NULL,
    created_at    timestamptz   DEFAULT now() NOT NULL,
    CONSTRAINT pk_arena_questions PRIMARY KEY (id),
    CONSTRAINT fk_arena_questions_topic FOREIGN KEY (topic_id) REFERENCES arena_topics(id),
    CONSTRAINT ck_arena_questions_options CHECK (jsonb_typeof(options) = 'array' AND jsonb_array_length(options) = 4),
    CONSTRAINT ck_arena_questions_correct CHECK (correct_index BETWEEN 0 AND 3)
);
CREATE INDEX ix_arena_questions_topic ON arena_questions (topic_id) WHERE enabled;
COMMENT ON TABLE arena_questions IS 'Bộ câu của chủ đề BANK. options là mảng đúng 4 chuỗi; correct_index là đáp án (không lộ trước khi câu hết giờ).';

-- ─── Trận ──────────────────────────────────────────────────────────────────────────────────
-- Một dòng cho mỗi trận, tạo lúc ghép xong (LIVE). questions giữ bộ câu ĐÃ XÁO của trận (có đáp án) để đối chiếu về sau; không bao giờ ra API.
-- DUEL: 2 em. GROUP: 2 đến 4 em (nhóm 4 bắt đầu khi đủ 4 em hoặc hết giờ chờ mà đã có từ 2 em).
CREATE TABLE arena_matches (
    id             uuid        DEFAULT gen_random_uuid() NOT NULL,
    center_id      uuid        NOT NULL,
    season_id      uuid        NOT NULL,
    topic_id       uuid        NOT NULL,
    mode           varchar(5)  NOT NULL,
    status         varchar(9)  DEFAULT 'LIVE' NOT NULL,
    question_count smallint    NOT NULL,
    questions      jsonb       NOT NULL,
    started_at     timestamptz DEFAULT now() NOT NULL,
    finished_at    timestamptz,
    CONSTRAINT pk_arena_matches PRIMARY KEY (id),
    CONSTRAINT fk_arena_matches_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_arena_matches_season FOREIGN KEY (season_id) REFERENCES arena_seasons(id),
    CONSTRAINT fk_arena_matches_topic FOREIGN KEY (topic_id) REFERENCES arena_topics(id),
    CONSTRAINT ck_arena_matches_mode CHECK (mode IN ('DUEL', 'GROUP')),
    CONSTRAINT ck_arena_matches_status CHECK (status IN ('LIVE', 'DONE', 'ABANDONED')),
    CONSTRAINT ck_arena_matches_finished CHECK ((status = 'LIVE') = (finished_at IS NULL))
);
CREATE INDEX ix_arena_matches_center_finished ON arena_matches (center_id, finished_at) WHERE status = 'DONE';
CREATE INDEX ix_arena_matches_live ON arena_matches (status) WHERE status = 'LIVE';
COMMENT ON TABLE arena_matches IS 'Trận Đấu trường. Trạng thái trận sống trong RAM của một instance api; dòng này là bản ghi bền (LIVE lúc ghép, DONE khi xong, ABANDONED khi api khởi động lại giữa trận).';

-- Chỉ trận DONE có dòng người chơi. placement 1 là hạng nhất; hai em bằng điểm cùng hạng (result DRAW nếu cùng hạng nhất, hoặc LOSS nếu không phải hạng nhất).
-- rating_after đã tính sàn 0. energy là năng lượng thật sự cộng (đã tính trần mỗi ngày).
CREATE TABLE arena_match_players (
    match_id       uuid        NOT NULL,
    student_id     uuid        NOT NULL,
    seat           smallint    NOT NULL,
    score          integer     NOT NULL,
    correct_count  smallint    NOT NULL,
    placement      smallint    NOT NULL,
    result         varchar(4)  NOT NULL,
    rating_before  integer     NOT NULL,
    rating_after   integer     NOT NULL,
    energy         integer     DEFAULT 0 NOT NULL,
    CONSTRAINT pk_arena_match_players PRIMARY KEY (match_id, student_id),
    CONSTRAINT fk_arena_match_players_match FOREIGN KEY (match_id) REFERENCES arena_matches(id),
    CONSTRAINT fk_arena_match_players_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_arena_match_players_result CHECK (result IN ('WIN', 'DRAW', 'LOSS')),
    CONSTRAINT ck_arena_match_players_values CHECK (score >= 0 AND correct_count >= 0 AND placement >= 1 AND rating_before >= 0 AND rating_after >= 0 AND energy >= 0)
);
CREATE INDEX ix_arena_match_players_student ON arena_match_players (student_id, match_id);
COMMENT ON TABLE arena_match_players IS 'Kết quả từng em trong một trận DONE. Bảng xếp hạng tuần cộng rating_after - rating_before của các trận trong tuần.';

-- ─── Điểm hạng ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE arena_ratings (
    student_id uuid        NOT NULL,
    center_id  uuid        NOT NULL,
    season_id  uuid        NOT NULL,
    rating     integer     DEFAULT 0 NOT NULL,
    wins       integer     DEFAULT 0 NOT NULL,
    losses     integer     DEFAULT 0 NOT NULL,
    draws      integer     DEFAULT 0 NOT NULL,
    updated_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_arena_ratings PRIMARY KEY (student_id, center_id, season_id),
    CONSTRAINT fk_arena_ratings_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_arena_ratings_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_arena_ratings_season FOREIGN KEY (season_id) REFERENCES arena_seasons(id),
    CONSTRAINT ck_arena_ratings_values CHECK (rating >= 0 AND wins >= 0 AND losses >= 0 AND draws >= 0)
);
COMMENT ON TABLE arena_ratings IS 'Điểm hạng của một em ở một trung tâm trong một mùa. Chỉ đổi ở ArenaStore.finish (một câu UPSERT, sàn 0).';

-- ─── Sổ năng lượng: nguồn mới ──────────────────────────────────────────────────────────────
ALTER TABLE energy_ledger DROP CONSTRAINT ck_energy_ledger_kind;
ALTER TABLE energy_ledger ADD CONSTRAINT ck_energy_ledger_kind CHECK (kind IN ('QUEST', 'WEEK_CHEST', 'MODULE_CHEST', 'SHOP', 'ARENA'));

-- ─── Seed ──────────────────────────────────────────────────────────────────────────────────
-- Toán nhanh: chủ đề duy nhất không cần soạn câu. Các bộ câu khác do Moov thêm (A10).
INSERT INTO arena_topics (key, name, kind, sort_order) VALUES ('quick-math', 'Toán nhanh', 'GENERATED', 0);
-- Mùa đầu: từ đầu tháng này, 3 tháng. A10 tạo các mùa sau; hết mùa mà chưa có mùa mới thì sảnh báo "chưa có mùa" và không xếp hàng được.
INSERT INTO arena_seasons (name, starts_at, ends_at)
VALUES ('Mùa 1', date_trunc('month', now()), date_trunc('month', now()) + interval '3 months');

-- ─── Setting (mọi con số của Đấu trường; quy tắc 8 của AGENTS.md) ──────────────────────────
-- Luật trận.
INSERT INTO platform_settings (key, value) VALUES ('arena.questions_per_match', '10');
INSERT INTO platform_settings (key, value) VALUES ('arena.question_seconds', '10');
-- Đếm ngược trước câu đầu (để các em kịp nối luồng) và thời gian xem đáp án giữa hai câu.
INSERT INTO platform_settings (key, value) VALUES ('arena.countdown_seconds', '3');
INSERT INTO platform_settings (key, value) VALUES ('arena.reveal_seconds', '2');
-- Điểm trong trận: đúng được points_correct, cộng thêm tối đa points_speed_max theo phần thời gian còn lại; từ câu đúng liên tiếp thứ combo_streak trở đi
-- mỗi câu đúng được thêm combo_bonus (V2-12: "đúng 3 câu liền thì có combo").
INSERT INTO platform_settings (key, value) VALUES ('arena.points_correct', '100');
INSERT INTO platform_settings (key, value) VALUES ('arena.points_speed_max', '50');
INSERT INTO platform_settings (key, value) VALUES ('arena.combo_streak', '3');
INSERT INTO platform_settings (key, value) VALUES ('arena.combo_bonus', '50');
-- Bậc: mỗi bậc con (I, II, III) rộng tier_points điểm hạng; 4 bậc (Đồng, Bạc, Vàng, Kim cương) x 3 = 12 bậc con.
INSERT INTO platform_settings (key, value) VALUES ('arena.tier_points', '100');
-- Điểm hạng cộng hoặc trừ theo hạng trong trận, theo số người chơi: [hạng nhất, hạng nhì, ...]. Em bằng điểm nhau chia đều phần của các hạng chúng chiếm.
INSERT INTO platform_settings (key, value) VALUES ('arena.rating_deltas', '{"2": [25, -15], "3": [25, 5, -15], "4": [25, 10, -5, -15]}');
-- Ghép trận: chênh điểm hạng tối đa lúc đầu; sau widen_after_seconds thì ghép với bất kỳ ai cùng trung tâm. Nhóm: chờ tối đa group_wait_seconds để đủ 4 em.
INSERT INTO platform_settings (key, value) VALUES ('arena.band_points', '200');
INSERT INTO platform_settings (key, value) VALUES ('arena.widen_after_seconds', '20');
INSERT INTO platform_settings (key, value) VALUES ('arena.group_wait_seconds', '20');
-- Thưởng năng lượng mỗi trận theo kết quả và trần mỗi ngày (theo giờ trung tâm).
INSERT INTO platform_settings (key, value) VALUES ('arena.energy_win', '20');
INSERT INTO platform_settings (key, value) VALUES ('arena.energy_draw', '10');
INSERT INTO platform_settings (key, value) VALUES ('arena.energy_loss', '5');
INSERT INTO platform_settings (key, value) VALUES ('arena.energy_daily_cap', '100');
-- Hạ tầng: trần số em đang chơi hoặc xếp hàng trên một instance (mỗi em giữ một kết nối SSE), hạn mức, thời gian giữ trận đã xong trong RAM, cỡ danh sách.
INSERT INTO platform_settings (key, value) VALUES ('arena.max_live_players', '200');
INSERT INTO platform_settings (key, value) VALUES ('arena.queue_per_minute', '20');
INSERT INTO platform_settings (key, value) VALUES ('arena.answers_per_minute', '120');
INSERT INTO platform_settings (key, value) VALUES ('arena.result_keep_seconds', '120');
INSERT INTO platform_settings (key, value) VALUES ('arena.recent_matches', '10');
INSERT INTO platform_settings (key, value) VALUES ('arena.board_size', '20');
