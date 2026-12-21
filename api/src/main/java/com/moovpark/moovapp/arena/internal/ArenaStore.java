package com.moovpark.moovapp.arena.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.learning.BadgeGrants;
import com.moovpark.moovapp.learning.EnergyGrants;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bản ghi bền của Đấu trường (V62): mùa, chủ đề, bộ câu, trận, kết quả và điểm hạng. Trạng thái trận đang chạy KHÔNG nằm ở đây ({@link ArenaEngine}). */
@Service
class ArenaStore {

    record Season(UUID id, String name, Instant startsAt, Instant endsAt) {
    }

    /** @param questions số câu đang bật của chủ đề BANK (0 với GENERATED, không cần) */
    record Topic(UUID id, String key, String name, String kind, int questions) {
        boolean playable(int needed) {
            return "GENERATED".equals(kind) || questions >= needed;
        }
    }

    record Standing(int rating, int wins, int losses, int draws) {
    }

    record Recent(UUID matchId, String topicKey, String topicName, String mode, boolean ranked, int placement, String result, int score, int ratingDelta, int energy, Instant finishedAt) {
    }

    record WeekRow(UUID studentId, long gained, long wins, long played) {
    }

    /** Kết quả cần lưu của một em: {@code energyWanted} chưa tính trần mỗi ngày (do {@link EnergyGrants} áp). */
    record Outcome(LiveMatch.Standing standing, int seat, int ratingDelta, int energyWanted, UUID centerId) {
        /** Em chơi ở trung tâm của trận (trận một trung tâm, và các test). */
        Outcome(LiveMatch.Standing standing, int seat, int ratingDelta, int energyWanted) {
            this(standing, seat, ratingDelta, energyWanted, null);
        }
    }

    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final EnergyGrants grants;
    private final BadgeGrants badges;

    ArenaStore(JdbcClient jdbc, ObjectMapper json, EnergyGrants grants, BadgeGrants badges) {
        this.jdbc = jdbc;
        this.json = json;
        this.grants = grants;
        this.badges = badges;
    }

    @Transactional(readOnly = true)
    Optional<Season> currentSeason() {
        return jdbc.sql("SELECT id, name, starts_at, ends_at FROM arena_seasons WHERE starts_at <= now() AND ends_at > now() ORDER BY starts_at DESC LIMIT 1")
                .query((rs, i) -> new Season(rs.getObject("id", UUID.class), rs.getString("name"), rs.getObject("starts_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("ends_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    @Transactional(readOnly = true)
    List<Topic> topics() {
        return jdbc.sql("""
                        SELECT t.id, t.key, t.name, t.kind, (SELECT count(*) FROM arena_questions q WHERE q.topic_id = t.id AND q.enabled) AS questions
                          FROM arena_topics t WHERE t.enabled ORDER BY t.sort_order, t.key""")
                .query(ArenaStore::topicRow).list();
    }

    /** Một chủ đề đang bật theo id: MỘT câu SELECT (máy khách hỏi thách đấu mỗi giây, không đếm câu hỏi của mọi chủ đề mỗi lần). */
    @Transactional(readOnly = true)
    Optional<Topic> topicById(UUID id) {
        return jdbc.sql("""
                        SELECT t.id, t.key, t.name, t.kind, (SELECT count(*) FROM arena_questions q WHERE q.topic_id = t.id AND q.enabled) AS questions
                          FROM arena_topics t WHERE t.enabled AND t.id = :id""")
                .param("id", id).query(ArenaStore::topicRow).optional();
    }

    @Transactional(readOnly = true)
    Optional<Topic> topic(String key) {
        return jdbc.sql("""
                        SELECT t.id, t.key, t.name, t.kind, (SELECT count(*) FROM arena_questions q WHERE q.topic_id = t.id AND q.enabled) AS questions
                          FROM arena_topics t WHERE t.enabled AND t.key = :key""")
                .param("key", key).query(ArenaStore::topicRow).optional();
    }

    private static Topic topicRow(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Topic(rs.getObject("id", UUID.class), rs.getString("key"), rs.getString("name"), rs.getString("kind"), rs.getInt("questions"));
    }

    @Transactional(readOnly = true)
    Standing standing(UUID studentId, UUID centerId, UUID seasonId) {
        return jdbc.sql("SELECT rating, wins, losses, draws FROM arena_ratings WHERE student_id = :student AND center_id = :center AND season_id = :season")
                .param("student", studentId).param("center", centerId).param("season", seasonId)
                .query((rs, i) -> new Standing(rs.getInt("rating"), rs.getInt("wins"), rs.getInt("losses"), rs.getInt("draws"))).optional().orElse(new Standing(0, 0, 0, 0));
    }

    /** {@code count} câu đang bật của chủ đề BANK, ngẫu nhiên, theo thứ tự soạn của lựa chọn (người gọi xáo). */
    @Transactional(readOnly = true)
    List<QuestionFactory.Bank> bankQuestions(UUID topicId, int count) {
        return jdbc.sql("SELECT prompt, options::text AS options, correct_index, kind, lefts::text AS lefts, slots FROM arena_questions WHERE topic_id = :topic AND enabled ORDER BY random() LIMIT :count")
                .param("topic", topicId).param("count", count)
                .query((rs, i) -> new QuestionFactory.Bank(rs.getString("kind"), rs.getString("prompt"), read(rs.getString("options")), rs.getInt("correct_index"),
                        rs.getString("lefts") == null ? null : read(rs.getString("lefts")), rs.getInt("slots"))).list();
    }

    /**
     * Ghi trận LIVE kèm bộ câu đã xáo (có đáp án; chỉ để đối chiếu, không bao giờ ra API).
     *
     * @param ranked false là trận giao hữu (thách đấu bằng mã): không đổi điểm hạng, không thưởng năng lượng
     */
    @Transactional
    void createMatch(UUID id, UUID centerId, UUID seasonId, UUID topicId, LiveMatch.Mode mode, boolean ranked, List<LiveMatch.Question> questions) {
        jdbc.sql("""
                        INSERT INTO arena_matches (id, center_id, season_id, topic_id, mode, ranked, question_count, questions)
                        VALUES (:id, :center, :season, :topic, :mode, :ranked, :count, CAST(:questions AS jsonb))""")
                .param("id", id).param("center", centerId).param("season", seasonId).param("topic", topicId).param("mode", mode.name()).param("ranked", ranked).param("count", questions.size())
                .param("questions", write(questions)).update();
    }

    /** Api khởi động lại thì trận còn dở không còn chủ: đánh dấu ABANDONED, không cộng hay trừ điểm hạng. */
    @Transactional
    int abandonLive() {
        return jdbc.sql("UPDATE arena_matches SET status = 'ABANDONED', finished_at = now() WHERE status = 'LIVE'").update();
    }

    /** Trận bị bỏ vì lỗi lúc ghép hoặc lúc lưu kết quả. */
    @Transactional
    void abandon(UUID matchId) {
        jdbc.sql("UPDATE arena_matches SET status = 'ABANDONED', finished_at = now() WHERE id = :id AND status = 'LIVE'").param("id", matchId).update();
    }

    /**
     * Lưu kết quả MỘT trận trong MỘT transaction: đổi trận sang DONE (câu UPDATE có điều kiện {@code status = 'LIVE'} là câu chiếm: lưu lặp thì không làm gì và trả rỗng,
     * nên điểm hạng và năng lượng không bao giờ cộng hai lần), cộng điểm hạng (sàn 0), ghi dòng người chơi và thưởng năng lượng (có trần mỗi ngày).
     *
     * @return điểm hạng sau trận và năng lượng thật sự cộng của từng em; rỗng nếu trận đã được lưu hay bị bỏ trước đó
     */
    @Transactional
    Map<UUID, LiveMatch.Saved> finish(UUID matchId, UUID centerId, UUID seasonId, List<Outcome> outcomes, int dailyCap, int badgeWins) {
        // Trận giao hữu: chỉ ghi kết quả, không đụng điểm hạng và năng lượng (xem V63). Cờ nằm ở dòng trận, không ở người gọi: người gọi không thể quên.
        boolean ranked = Boolean.TRUE.equals(jdbc.sql("SELECT ranked FROM arena_matches WHERE id = :id").param("id", matchId).query(Boolean.class).optional().orElse(true));
        int claimed = jdbc.sql("UPDATE arena_matches SET status = 'DONE', finished_at = now() WHERE id = :id AND status = 'LIVE'").param("id", matchId).update();
        Map<UUID, LiveMatch.Saved> saved = new HashMap<>();
        if (claimed == 0) {
            return saved;
        }
        // Theo thứ tự id học sinh: hai trận lưu cùng lúc không khoá dòng của nhau theo thứ tự ngược.
        List<Outcome> ordered = new ArrayList<>(outcomes);
        ordered.sort(Comparator.comparing(o -> o.standing().studentId()));
        for (Outcome outcome : ordered) {
            LiveMatch.Standing standing = outcome.standing();
            UUID studentId = standing.studentId();
            // Trận ghép em của nhiều trung tâm: điểm hạng, huy hiệu và năng lượng đi theo trung tâm của TỪNG em.
            UUID playerCenter = outcome.centerId() == null ? centerId : outcome.centerId();
            boolean win = "WIN".equals(standing.result());
            boolean draw = "DRAW".equals(standing.result());
            if (!ranked) {
                jdbc.sql("""
                                INSERT INTO arena_match_players (match_id, student_id, center_id, seat, score, correct_count, placement, result, rating_before, rating_after, energy)
                                VALUES (:match, :student, :playerCenter, :seat, :score, :correct, :placement, :result, :before, :before, 0)""")
                        .param("match", matchId).param("student", studentId).param("playerCenter", playerCenter).param("seat", outcome.seat()).param("score", standing.score()).param("correct", standing.correct())
                        .param("placement", standing.placement()).param("result", standing.result()).param("before", standing.ratingBefore()).update();
                saved.put(studentId, new LiveMatch.Saved(standing.ratingBefore(), 0));
                continue;
            }
            int[] standingAfter = jdbc.sql("""
                            INSERT INTO arena_ratings (student_id, center_id, season_id, rating, wins, losses, draws)
                            VALUES (:student, :center, :season, GREATEST(0, :delta), :wins, :losses, :draws)
                            ON CONFLICT (student_id, center_id, season_id) DO UPDATE SET
                                rating = GREATEST(0, arena_ratings.rating + :delta),
                                wins = arena_ratings.wins + :wins, losses = arena_ratings.losses + :losses, draws = arena_ratings.draws + :draws, updated_at = now()
                            RETURNING rating, wins""")
                    .param("student", studentId).param("center", playerCenter).param("season", seasonId).param("delta", outcome.ratingDelta())
                    .param("wins", win ? 1 : 0).param("losses", !win && !draw ? 1 : 0).param("draws", draw ? 1 : 0)
                    .query((rs, i) -> new int[] {rs.getInt("rating"), rs.getInt("wins")}).single();
            int after = standingAfter[0];
            // Huy hiệu theo số trận thắng CÓ ĐIỂM HẠNG của mùa (cột `wins` vừa cộng ở trên; trận giao hữu không vào đây). `award` bỏ qua nếu đã có.
            if (win && standingAfter[1] >= badgeWins) {
                badges.award(studentId, playerCenter, BadgeGrants.Badge.ARENA_CHAMPION, seasonId.toString());
            }
            int energy = grants.grantCapped(studentId, playerCenter, EnergyGrants.Source.ARENA, "arena:" + matchId + ":" + studentId, outcome.energyWanted(), dailyCap);
            jdbc.sql("""
                            INSERT INTO arena_match_players (match_id, student_id, center_id, seat, score, correct_count, placement, result, rating_before, rating_after, energy)
                            VALUES (:match, :student, :playerCenter, :seat, :score, :correct, :placement, :result, :before, :after, :energy)""")
                    .param("match", matchId).param("student", studentId).param("playerCenter", playerCenter).param("seat", outcome.seat()).param("score", standing.score()).param("correct", standing.correct())
                    .param("placement", standing.placement()).param("result", standing.result()).param("before", standing.ratingBefore()).param("after", after)
                    .param("energy", energy).update();
            saved.put(studentId, new LiveMatch.Saved(after, energy));
        }
        return saved;
    }

    @Transactional(readOnly = true)
    List<Recent> recent(UUID studentId, UUID centerId, int limit) {
        return jdbc.sql("""
                        SELECT m.id, t.key AS topic_key, t.name AS topic_name, m.mode, m.ranked, p.placement, p.result, p.score, p.rating_after - p.rating_before AS delta, p.energy, m.finished_at
                          FROM arena_match_players p
                          JOIN arena_matches m ON m.id = p.match_id
                          JOIN arena_topics t ON t.id = m.topic_id
                         WHERE p.student_id = :student AND p.center_id = :center AND m.status = 'DONE'
                         ORDER BY m.finished_at DESC LIMIT :limit""")
                .param("student", studentId).param("center", centerId).param("limit", limit)
                .query((rs, i) -> new Recent(rs.getObject("id", UUID.class), rs.getString("topic_key"), rs.getString("topic_name"), rs.getString("mode"), rs.getBoolean("ranked"), rs.getInt("placement"),
                        rs.getString("result"), rs.getInt("score"), rs.getInt("delta"), rs.getInt("energy"), rs.getObject("finished_at", OffsetDateTime.class).toInstant())).list();
    }

    /**
     * Điểm hạng kiếm được trong tuần của các em chơi ở trung tâm, nhiều nhất trước, tối đa {@code cap} dòng. Chưa lọc em ẩn hay chưa có biệt danh (bảng đó thuộc
     * {@code learning}): người gọi lọc rồi cắt, nên {@code cap} phải lớn hơn cỡ bảng.
     */
    @Transactional(readOnly = true)
    List<WeekRow> weekBoard(UUID centerId, Instant from, Instant to, int cap) {
        return jdbc.sql("""
                        SELECT p.student_id, sum(p.rating_after - p.rating_before) AS gained, count(*) FILTER (WHERE p.result = 'WIN') AS wins, count(*) AS played
                          FROM arena_match_players p
                          JOIN arena_matches m ON m.id = p.match_id
                         WHERE p.center_id = :center AND m.status = 'DONE' AND m.ranked AND m.finished_at >= :from AND m.finished_at < :to
                         GROUP BY p.student_id
                         ORDER BY gained DESC, wins DESC, p.student_id
                         LIMIT :cap""")
                .param("center", centerId).param("from", OffsetDateTime.ofInstant(from, java.time.ZoneOffset.UTC)).param("to", OffsetDateTime.ofInstant(to, java.time.ZoneOffset.UTC)).param("cap", cap)
                .query((rs, i) -> new WeekRow(rs.getObject("student_id", UUID.class), rs.getLong("gained"), rs.getLong("wins"), rs.getLong("played"))).list();
    }

    /**
     * Bảng mùa của trung tâm: điểm hạng HIỆN CÓ trong mùa (không phải điểm kiếm trong kỳ), nhiều nhất trước; em chưa đánh trận xếp hạng nào của mùa không có dòng. Cùng quy ước lọc với
     * {@link #weekBoard}: người gọi lọc em ẩn, chưa có biệt danh rồi cắt.
     */
    @Transactional(readOnly = true)
    List<WeekRow> seasonBoard(UUID centerId, UUID seasonId, int cap) {
        return jdbc.sql("""
                        SELECT student_id, rating AS gained, wins, wins + losses + draws AS played
                          FROM arena_ratings
                         WHERE center_id = :center AND season_id = :season AND wins + losses + draws > 0
                         ORDER BY rating DESC, wins DESC, wins + losses + draws ASC, student_id
                         LIMIT :cap""")
                .param("center", centerId).param("season", seasonId).param("cap", cap)
                .query((rs, i) -> new WeekRow(rs.getObject("student_id", UUID.class), rs.getLong("gained"), rs.getLong("wins"), rs.getLong("played"))).list();
    }

    private List<String> read(String options) {
        try {
            return json.readValue(options, STRINGS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Lựa chọn của câu Đấu trường không đọc được (ck_arena_questions_options đã chặn dữ liệu sai)", e);
        }
    }

    private String write(List<LiveMatch.Question> questions) {
        try {
            return json.writeValueAsString(questions);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
