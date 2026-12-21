package com.moovpark.moovapp.arena.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Bản ghi bền của đấu thực hành (V129). Mọi chuyển trạng thái là MỘT câu UPDATE có điều kiện (không đọc rồi mới ghi): hai em cùng nhập một mã, hay hai lần hỏi kết quả cùng lúc, đều có đúng một
 * bên thắng câu chiếm.
 */
@Service
class PracticeDuelStore {

    /**
     * @param opponentId null khi chưa có bạn; @param startedAt, endsAt có từ khi bạn vào; @param creatorFraction, opponentFraction, winnerId chỉ có khi DONE (winnerId null là hoà)
     */
    record Row(UUID id, UUID centerId, String code, UUID courseId, UUID lessonId, UUID activityId, String taskTitle, String taskType, UUID creatorId, UUID opponentId, String status,
               Instant expiresAt, Instant startedAt, Instant endsAt, Instant finishedAt, Double creatorFraction, Double opponentFraction, UUID winnerId, int creatorEnergy, int opponentEnergy) {

        UUID otherOf(UUID studentId) {
            return creatorId.equals(studentId) ? opponentId : creatorId;
        }
    }

    private static final String COLUMNS = "id, center_id, code, course_id, lesson_id, activity_id, task_title, task_type, creator_id, opponent_id, status, expires_at, started_at, ends_at, finished_at, "
            + "creator_fraction, opponent_fraction, winner_id, creator_energy, opponent_energy";

    private final JdbcClient jdbc;

    PracticeDuelStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        OffsetDateTime at = rs.getObject(column, OffsetDateTime.class);
        return at == null ? null : at.toInstant();
    }

    private static Double fraction(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return value == null ? null : value.doubleValue();
    }

    private static Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getString("code"), rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class),
                rs.getObject("activity_id", UUID.class), rs.getString("task_title"), rs.getString("task_type"), rs.getObject("creator_id", UUID.class), rs.getObject("opponent_id", UUID.class),
                rs.getString("status"), instant(rs, "expires_at"), instant(rs, "started_at"), instant(rs, "ends_at"), instant(rs, "finished_at"), fraction(rs, "creator_fraction"),
                fraction(rs, "opponent_fraction"), rs.getObject("winner_id", UUID.class), rs.getInt("creator_energy"), rs.getInt("opponent_energy"));
    }

    /** Tạo trận chờ bạn. Trùng mã với một trận còn mở của trung tâm thì không tạo (rỗng): người gọi thử mã khác. Va chạm "mỗi em một trận chờ" là lỗi thật: để nổ DuplicateKeyException. */
    @Transactional
    Optional<Row> insert(UUID centerId, String code, UUID courseId, UUID lessonId, UUID activityId, String title, String type, UUID creatorId, int waitMinutes) {
        return jdbc.sql("INSERT INTO practice_duels (center_id, code, course_id, lesson_id, activity_id, task_title, task_type, creator_id, expires_at) "
                        + "VALUES (:center, :code, :course, :lesson, :activity, :title, :type, :creator, now() + make_interval(mins => :minutes)) "
                        + "ON CONFLICT (center_id, code) WHERE status IN ('WAITING', 'RUNNING') DO NOTHING RETURNING " + COLUMNS)
                .param("center", centerId).param("code", code).param("course", courseId).param("lesson", lessonId).param("activity", activityId).param("title", title).param("type", type)
                .param("creator", creatorId).param("minutes", waitMinutes).query(PracticeDuelStore::row).optional();
    }

    /** Vào trận bằng mã: câu chiếm. Rỗng nếu mã sai, đã hết hạn, ở trung tâm khác, đã có bạn, hay là trận của chính em. Trận chạy ngay khi bạn vào. */
    @Transactional
    Optional<Row> claim(UUID centerId, String code, UUID studentId, int stageMinutes, int jrMinutes, int appMinutes) {
        return jdbc.sql("UPDATE practice_duels SET opponent_id = :student, status = 'RUNNING', started_at = now(), ends_at = now() + make_interval(mins => CASE task_type WHEN 'BLOCK_STAGE' THEN :stage WHEN 'BLOCK_JR' THEN :jr ELSE :app END) "
                        + "WHERE center_id = :center AND code = :code AND status = 'WAITING' AND opponent_id IS NULL AND expires_at > now() AND creator_id <> :student RETURNING " + COLUMNS)
                .param("center", centerId).param("code", code).param("student", studentId).param("stage", stageMinutes).param("jr", jrMinutes).param("app", appMinutes).query(PracticeDuelStore::row).optional();
    }

    /** Trận hiện tại của em: đang chờ bạn (chưa hết hạn), đang chạy, hoặc vừa xong trong {@code resultMinutes} phút gần đây. */
    @Transactional(readOnly = true)
    Optional<Row> current(UUID centerId, UUID studentId, int resultMinutes) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM practice_duels WHERE center_id = :center AND (creator_id = :student OR opponent_id = :student) AND ("
                        + "status = 'RUNNING' OR (status = 'WAITING' AND expires_at > now()) OR (status = 'DONE' AND finished_at > now() - make_interval(mins => :minutes))) "
                        + "ORDER BY created_at DESC LIMIT 1")
                .param("center", centerId).param("student", studentId).param("minutes", resultMinutes).query(PracticeDuelStore::row).optional();
    }

    /** Huỷ mọi trận đang chờ bạn của em (đã hết hạn hay chưa): tạo trận mới thay trận cũ. */
    @Transactional
    int cancelWaiting(UUID studentId) {
        return jdbc.sql("UPDATE practice_duels SET status = 'CANCELLED' WHERE creator_id = :student AND status = 'WAITING'").param("student", studentId).update();
    }

    /** Chốt kết quả: chỉ trận còn RUNNING (đúng một lời gọi thắng). @return true nếu lời gọi này là lời gọi chốt */
    @Transactional
    boolean finish(UUID id, double creatorFraction, double opponentFraction, UUID winnerId) {
        return jdbc.sql("UPDATE practice_duels SET status = 'DONE', finished_at = now(), creator_fraction = :creator, opponent_fraction = :opponent, winner_id = :winner "
                        + "WHERE id = :id AND status = 'RUNNING'")
                .param("id", id).param("creator", creatorFraction).param("opponent", opponentFraction).param("winner", winnerId).update() == 1;
    }

    @Transactional
    void setEnergy(UUID id, int creatorEnergy, int opponentEnergy) {
        jdbc.sql("UPDATE practice_duels SET creator_energy = :creator, opponent_energy = :opponent WHERE id = :id").param("id", id).param("creator", creatorEnergy).param("opponent", opponentEnergy).update();
    }

    /** Em có trận đang chờ bạn hay đang chạy nào ở trung tâm này không (để không mở hai trận một lúc). */
    @Transactional(readOnly = true)
    boolean hasOpen(UUID centerId, UUID studentId) {
        return jdbc.sql("SELECT count(*) FROM practice_duels WHERE center_id = :center AND (creator_id = :student OR opponent_id = :student) AND status = 'RUNNING'")
                .param("center", centerId).param("student", studentId).query(Long.class).single() > 0;
    }

    @Transactional(readOnly = true)
    Optional<Row> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM practice_duels WHERE id = :id").param("id", id).query(PracticeDuelStore::row).optional();
    }
}
