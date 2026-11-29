package com.moovpark.moovapp.arena.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Bản ghi bền của thách đấu bằng mã (V63). Mọi chuyển trạng thái là MỘT câu UPDATE có điều kiện (không đọc rồi mới ghi): hai người cùng nhập một mã, hai lần bấm sẵn sàng cùng
 * lúc, hay người tạo huỷ đúng lúc bạn bấm sẵn sàng đều có đúng một bên thắng.
 */
@Service
class ArenaChallengeStore {

    /** @param opponentId null khi chưa có bạn; @param matchId có từ khi trận được tạo */
    record Row(UUID id, UUID centerId, String code, UUID creatorId, UUID opponentId, UUID topicId, String status, boolean creatorReady, boolean opponentReady, UUID matchId, Instant expiresAt) {
    }

    private static final String COLUMNS = "id, center_id, code, creator_id, opponent_id, topic_id, status, creator_ready, opponent_ready, match_id, expires_at";

    private final JdbcClient jdbc;

    ArenaChallengeStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getString("code"), rs.getObject("creator_id", UUID.class),
                rs.getObject("opponent_id", UUID.class), rs.getObject("topic_id", UUID.class), rs.getString("status"), rs.getBoolean("creator_ready"), rs.getBoolean("opponent_ready"),
                rs.getObject("match_id", UUID.class), rs.getObject("expires_at", OffsetDateTime.class).toInstant());
    }

    /** Tạo thách đấu mở. Trùng mã với một thách đấu đang mở của trung tâm thì không tạo (rỗng): người gọi thử mã khác. */
    @Transactional
    Optional<Row> insert(UUID centerId, UUID creatorId, UUID topicId, String code, int minutes) {
        // Chỉ nuốt va chạm MÃ (mã đang mở của trung tâm). Va chạm "mỗi em một thách đấu mở" là lỗi thật (bấm đúp tạo hai lần): để nổ DuplicateKeyException cho người gọi xử lý.
        return jdbc.sql("INSERT INTO arena_challenges (center_id, code, creator_id, topic_id, expires_at) VALUES (:center, :code, :creator, :topic, now() + make_interval(mins => :minutes)) "
                        + "ON CONFLICT (center_id, code) WHERE status = 'OPEN' DO NOTHING RETURNING " + COLUMNS)
                .param("center", centerId).param("code", code).param("creator", creatorId).param("topic", topicId).param("minutes", minutes).query(ArenaChallengeStore::row).optional();
    }

    /** Em rời mọi thách đấu mở của mình: huỷ cái mình tạo, bỏ chỗ ở cái mình là bạn (cái đó mở lại cho người khác và xoá cờ sẵn sàng của cả hai). */
    @Transactional
    void leaveAll(UUID studentId) {
        jdbc.sql("UPDATE arena_challenges SET status = 'CANCELLED' WHERE creator_id = :student AND status = 'OPEN'").param("student", studentId).update();
        jdbc.sql("UPDATE arena_challenges SET opponent_id = NULL, opponent_ready = false, creator_ready = false WHERE opponent_id = :student AND status = 'OPEN'")
                .param("student", studentId).update();
    }

    /** Vào thách đấu bằng mã: câu chiếm. Rỗng nếu mã sai, đã hết hạn, ở trung tâm khác, đã có bạn, hay là thách đấu của chính em. */
    @Transactional
    Optional<Row> claimOpponent(UUID centerId, String code, UUID studentId) {
        return jdbc.sql("UPDATE arena_challenges SET opponent_id = :student, opponent_ready = false, creator_ready = false "
                        + "WHERE center_id = :center AND code = :code AND status = 'OPEN' AND expires_at > now() AND opponent_id IS NULL AND creator_id <> :student RETURNING " + COLUMNS)
                .param("center", centerId).param("code", code).param("student", studentId).query(ArenaChallengeStore::row).optional();
    }

    /** Thách đấu mở (chưa hết hạn) của trung tâm theo mã: để chọn lý do khi {@link #claimOpponent} không chiếm được. */
    @Transactional(readOnly = true)
    Optional<Row> findOpenByCode(UUID centerId, String code) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM arena_challenges WHERE center_id = :center AND code = :code AND status = 'OPEN' AND expires_at > now()")
                .param("center", centerId).param("code", code).query(ArenaChallengeStore::row).optional();
    }

    /** Đặt cờ sẵn sàng của em trong thách đấu mở của em (chỉ khi đã có bạn và chưa hết hạn). Rỗng nếu em không có thách đấu như vậy. */
    @Transactional
    Optional<Row> markReady(UUID centerId, UUID studentId) {
        return jdbc.sql("UPDATE arena_challenges SET creator_ready = creator_ready OR creator_id = :student, opponent_ready = opponent_ready OR opponent_id = :student "
                        + "WHERE center_id = :center AND status = 'OPEN' AND expires_at > now() AND opponent_id IS NOT NULL AND (creator_id = :student OR opponent_id = :student) RETURNING " + COLUMNS)
                .param("center", centerId).param("student", studentId).query(ArenaChallengeStore::row).optional();
    }

    /** Câu chiếm bắt đầu trận: chỉ một lời gọi thắng khi cả hai đã sẵn sàng. */
    @Transactional
    Optional<Row> claimStart(UUID id) {
        return jdbc.sql("UPDATE arena_challenges SET status = 'STARTED', started_at = now() "
                        + "WHERE id = :id AND status = 'OPEN' AND creator_ready AND opponent_ready AND opponent_id IS NOT NULL AND expires_at > now() RETURNING " + COLUMNS)
                .param("id", id).query(ArenaChallengeStore::row).optional();
    }

    @Transactional
    void setMatch(UUID id, UUID matchId) {
        jdbc.sql("UPDATE arena_challenges SET match_id = :match WHERE id = :id").param("id", id).param("match", matchId).update();
    }

    @Transactional
    void cancel(UUID id) {
        jdbc.sql("UPDATE arena_challenges SET status = 'CANCELLED' WHERE id = :id").param("id", id).update();
    }

    /** Thách đấu hiện tại của em ở trung tâm này: đang mở (chưa hết hạn), hoặc vừa bắt đầu trận (để máy khách lấy id trận). */
    @Transactional(readOnly = true)
    Optional<Row> current(UUID centerId, UUID studentId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM arena_challenges WHERE center_id = :center AND (creator_id = :student OR opponent_id = :student) "
                        + "AND ((status = 'OPEN' AND expires_at > now()) OR status = 'STARTED') ORDER BY (status = 'OPEN') DESC, created_at DESC LIMIT 1")
                .param("center", centerId).param("student", studentId).query(ArenaChallengeStore::row).optional();
    }

    /** Em đang ở trong một thách đấu mở chưa hết hạn (người tạo hay bạn): không xếp hàng ghép trận cùng lúc. */
    @Transactional(readOnly = true)
    boolean hasOpen(UUID studentId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM arena_challenges WHERE status = 'OPEN' AND expires_at > now() AND (creator_id = :student OR opponent_id = :student))")
                .param("student", studentId).query(Boolean.class).single();
    }

    /** Thách đấu mở đã hết hạn thì huỷ (nhả mã và chỗ). @return số dòng đã huỷ */
    @Transactional
    int expire() {
        return jdbc.sql("UPDATE arena_challenges SET status = 'CANCELLED' WHERE status = 'OPEN' AND expires_at <= now()").update();
    }

    /** Xoá thách đấu đã xong quá {@code days} ngày. @return số dòng đã xoá */
    @Transactional
    int deleteOlderThan(int days) {
        return jdbc.sql("DELETE FROM arena_challenges WHERE status <> 'OPEN' AND created_at < now() - make_interval(days => :days)").param("days", days).update();
    }
}
