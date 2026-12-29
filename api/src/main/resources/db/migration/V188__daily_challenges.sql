ALTER TABLE daily_quests DROP CONSTRAINT ck_daily_quests_kind;
ALTER TABLE daily_quests ADD CONSTRAINT ck_daily_quests_kind
    CHECK (kind IN ('LESSONS_DONE', 'CORRECT_STREAK', 'REVIEW_WRONG_WORDS', 'SPEAKING', 'DAILY_CHALLENGE'));

INSERT INTO daily_quests (key, kind, target, reward_energy, position, enabled)
VALUES ('challenge-5', 'DAILY_CHALLENGE', 5, 20, 5, true);

CREATE TABLE daily_challenges (
    student_id uuid NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    center_id uuid NOT NULL REFERENCES centers(id) ON DELETE CASCADE,
    day date NOT NULL,
    activity_ids uuid[] NOT NULL,
    done_ids uuid[] NOT NULL DEFAULT '{}',
    PRIMARY KEY (student_id, center_id, day)
);
