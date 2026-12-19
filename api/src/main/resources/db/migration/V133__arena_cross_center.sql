-- Đấu trường mở cho mọi trung tâm: một trận có thể có em của nhiều trung tâm. Điểm hạng, thưởng năng lượng và bảng tuần vẫn tính theo trung tâm của TỪNG em,
-- nên mỗi dòng người chơi ghi trung tâm em chơi từ đó (arena_matches.center_id chỉ còn là trung tâm của người xếp hàng đầu tiên).
ALTER TABLE arena_match_players ADD COLUMN center_id uuid;
UPDATE arena_match_players p SET center_id = m.center_id FROM arena_matches m WHERE m.id = p.match_id;
ALTER TABLE arena_match_players ALTER COLUMN center_id SET NOT NULL;
ALTER TABLE arena_match_players ADD CONSTRAINT fk_arena_match_players_center FOREIGN KEY (center_id) REFERENCES centers(id);
CREATE INDEX ix_arena_match_players_center ON arena_match_players (center_id, match_id);
COMMENT ON COLUMN arena_match_players.center_id IS 'Trung tâm em chơi trận này (điểm hạng, năng lượng, bảng tuần theo đây). Khác arena_matches.center_id khi trận ghép em của nhiều trung tâm.';

-- Thách đấu bằng mã cũng mở cho mọi trung tâm: mã là duy nhất trong các thách đấu đang mở (không còn theo trung tâm) và thách đấu ghi thêm trung tâm của bạn.
ALTER TABLE arena_challenges ADD COLUMN opponent_center_id uuid;
ALTER TABLE arena_challenges ADD CONSTRAINT fk_arena_challenges_opponent_center FOREIGN KEY (opponent_center_id) REFERENCES centers(id);
UPDATE arena_challenges SET opponent_center_id = center_id WHERE opponent_id IS NOT NULL;
DROP INDEX ux_arena_challenges_open_code;
CREATE UNIQUE INDEX ux_arena_challenges_open_code ON arena_challenges (code) WHERE status = 'OPEN';
COMMENT ON COLUMN arena_challenges.opponent_center_id IS 'Trung tâm của bạn vào bằng mã (center_id là trung tâm của người tạo). Điểm hạng của mỗi em tính theo trung tâm của em.';
