-- B23 (plan GĐ3, mục 4.1): thách đấu bằng mã và mời bạn.

-- ─── Trận giao hữu ─────────────────────────────────────────────────────────────────────────
-- Trận từ thách đấu bằng mã là GIAO HỮU (ranked = false): không đổi điểm hạng, không thưởng năng lượng, không vào bảng tuần. Hai tài khoản quen nhau thách đấu qua lại
-- sẽ cày được điểm hạng và năng lượng nếu trận tính (cùng lý do trận không em nào trả lời bị coi là không có trận). Trận ghép từ hàng chờ vẫn tính (ranked = true).
ALTER TABLE arena_matches ADD COLUMN ranked boolean DEFAULT true NOT NULL;
COMMENT ON COLUMN arena_matches.ranked IS 'false: trận giao hữu (thách đấu bằng mã). Không đổi điểm hạng, không thưởng năng lượng, không vào bảng tuần.';

-- ─── Thách đấu bằng mã ─────────────────────────────────────────────────────────────────────
-- Một em tạo thách đấu (mã 6 ký tự, sống arena.challenge_minutes phút), bạn CÙNG TRUNG TÂM nhập mã để vào, cả hai bấm sẵn sàng thì trận bắt đầu (ArenaEngine.startFriendly).
-- OPEN: đang chờ bạn hoặc chờ sẵn sàng. STARTED: đã tạo trận. CANCELLED: người tạo huỷ, hết hạn, hoặc không bắt đầu được.
-- Hết hạn tính lúc đọc (expires_at); job dọn (ArenaChallengePurger) đánh dấu CANCELLED và xoá dòng cũ.
CREATE TABLE arena_challenges (
    id             uuid        DEFAULT gen_random_uuid() NOT NULL,
    center_id      uuid        NOT NULL,
    code           varchar(6)  NOT NULL,
    creator_id     uuid        NOT NULL,
    opponent_id    uuid,
    topic_id       uuid        NOT NULL,
    status         varchar(9)  DEFAULT 'OPEN' NOT NULL,
    creator_ready  boolean     DEFAULT false NOT NULL,
    opponent_ready boolean     DEFAULT false NOT NULL,
    match_id       uuid,
    expires_at     timestamptz NOT NULL,
    started_at     timestamptz,
    created_at     timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_arena_challenges PRIMARY KEY (id),
    CONSTRAINT fk_arena_challenges_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_arena_challenges_creator FOREIGN KEY (creator_id) REFERENCES students(id),
    CONSTRAINT fk_arena_challenges_opponent FOREIGN KEY (opponent_id) REFERENCES students(id),
    CONSTRAINT fk_arena_challenges_topic FOREIGN KEY (topic_id) REFERENCES arena_topics(id),
    CONSTRAINT ck_arena_challenges_status CHECK (status IN ('OPEN', 'STARTED', 'CANCELLED')),
    CONSTRAINT ck_arena_challenges_code CHECK (code ~ '^[A-Z2-9]{6}$'),
    CONSTRAINT ck_arena_challenges_opponent CHECK (opponent_id IS NULL OR opponent_id <> creator_id),
    CONSTRAINT ck_arena_challenges_ready CHECK (NOT opponent_ready OR opponent_id IS NOT NULL)
);
-- Mã duy nhất trong số thách đấu đang mở của một trung tâm (mã của thách đấu đã xong dùng lại được).
CREATE UNIQUE INDEX ux_arena_challenges_open_code ON arena_challenges (center_id, code) WHERE status = 'OPEN';
-- Mỗi em chỉ là người tạo của một thách đấu mở, và chỉ là bạn của một thách đấu mở.
CREATE UNIQUE INDEX ux_arena_challenges_open_creator ON arena_challenges (creator_id) WHERE status = 'OPEN';
CREATE UNIQUE INDEX ux_arena_challenges_open_opponent ON arena_challenges (opponent_id) WHERE status = 'OPEN' AND opponent_id IS NOT NULL;
CREATE INDEX ix_arena_challenges_created ON arena_challenges (created_at);
COMMENT ON TABLE arena_challenges IS 'Thách đấu bằng mã (B23). Mã 6 ký tự sống arena.challenge_minutes phút; chỉ bạn cùng trung tâm vào được; cả hai bấm sẵn sàng thì tạo trận giao hữu.';

-- ─── Mời bạn ───────────────────────────────────────────────────────────────────────────────
-- Mã mời của một em ở một trung tâm (sinh lúc em mở màn mời bạn lần đầu). Link <slug>.app.moovpark.com/moi/<mã>. Mã duy nhất trong trung tâm.
CREATE TABLE referral_codes (
    student_id uuid        NOT NULL,
    center_id  uuid        NOT NULL,
    code       varchar(8)  NOT NULL,
    created_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_referral_codes PRIMARY KEY (student_id, center_id),
    CONSTRAINT fk_referral_codes_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_referral_codes_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ux_referral_codes_code UNIQUE (center_id, code),
    CONSTRAINT ck_referral_codes_code CHECK (code ~ '^[A-Z2-9]{8}$')
);
COMMENT ON TABLE referral_codes IS 'Mã mời bạn của một em ở một trung tâm. Dòng này cũng là khoá để tuần tự hoá việc đếm trần lượt mời mỗi tháng của em đó.';

-- Một lượt mời: PENDING từ lúc bạn dùng mã (sau khi bạn đã kích hoạt mã khoá học ở trung tâm và chưa học gì); COMPLETED khi bạn học xong bài học đầu tiên, lúc đó cả hai nhận
-- referral.energy (khoá sổ referral:<id>). Một bạn chỉ được mời một lần ở mỗi trung tâm.
CREATE TABLE referrals (
    id           uuid        DEFAULT gen_random_uuid() NOT NULL,
    center_id    uuid        NOT NULL,
    inviter_id   uuid        NOT NULL,
    invitee_id   uuid        NOT NULL,
    status       varchar(9)  DEFAULT 'PENDING' NOT NULL,
    energy       integer     DEFAULT 0 NOT NULL,
    created_at   timestamptz DEFAULT now() NOT NULL,
    completed_at timestamptz,
    CONSTRAINT pk_referrals PRIMARY KEY (id),
    CONSTRAINT fk_referrals_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_referrals_inviter FOREIGN KEY (inviter_id) REFERENCES students(id),
    CONSTRAINT fk_referrals_invitee FOREIGN KEY (invitee_id) REFERENCES students(id),
    CONSTRAINT ux_referrals_invitee UNIQUE (center_id, invitee_id),
    CONSTRAINT ck_referrals_status CHECK (status IN ('PENDING', 'COMPLETED')),
    CONSTRAINT ck_referrals_not_self CHECK (inviter_id <> invitee_id),
    CONSTRAINT ck_referrals_completed CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL)),
    CONSTRAINT ck_referrals_energy CHECK (energy >= 0)
);
CREATE INDEX ix_referrals_inviter ON referrals (center_id, inviter_id, created_at DESC);
COMMENT ON TABLE referrals IS 'Lượt mời bạn (B23). Thưởng cho cả hai chỉ cộng một lần, ở câu UPDATE PENDING thành COMPLETED (Referrals.complete).';

-- ─── Sổ năng lượng: nguồn mới ──────────────────────────────────────────────────────────────
ALTER TABLE energy_ledger DROP CONSTRAINT ck_energy_ledger_kind;
ALTER TABLE energy_ledger ADD CONSTRAINT ck_energy_ledger_kind CHECK (kind IN ('QUEST', 'WEEK_CHEST', 'MODULE_CHEST', 'SHOP', 'ARENA', 'REFERRAL'));

-- ─── Setting ───────────────────────────────────────────────────────────────────────────────
-- Thách đấu: mã sống bao nhiêu phút, hạn mức tạo và nhập mã (chống dò mã: 6 ký tự trên 31 chữ cái và số), thời gian giữ dòng đã xong trước khi dọn.
INSERT INTO platform_settings (key, value) VALUES ('arena.challenge_minutes', '10');
INSERT INTO platform_settings (key, value) VALUES ('arena.challenge_creates_per_hour', '30');
INSERT INTO platform_settings (key, value) VALUES ('arena.challenge_joins_per_minute', '10');
INSERT INTO platform_settings (key, value) VALUES ('arena.challenge_keep_days', '7');
-- Mời bạn: năng lượng mỗi bên nhận, trần số lượt mời mỗi tháng của một em (tính theo lúc bạn dùng mã, theo giờ trung tâm), hạn mức dùng mã mỗi giờ của một em.
INSERT INTO platform_settings (key, value) VALUES ('referral.energy', '100');
INSERT INTO platform_settings (key, value) VALUES ('referral.max_per_month', '10');
INSERT INTO platform_settings (key, value) VALUES ('referral.claims_per_hour', '20');
