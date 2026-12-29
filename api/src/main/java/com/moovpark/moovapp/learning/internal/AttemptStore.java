package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Phần DB của việc nộp bài: một lần nộp là một transaction ngắn, ghi dòng {@code activity_attempts} và cộng dồn
 * {@code activity_progress}. Chấm điểm đã xong ở ngoài (không giữ transaction trong lúc tính).
 *
 * <p>Nộp lại cùng {@code clientAttemptId} (mạng lỗi, bấm đúp) trả đúng kết quả đã lưu, không chấm và không tính thêm
 * lần nào (plan mục 4.9). Tính "lần nộp đầu" bằng chính câu upsert của bảng tiến độ, nên hai lần nộp song song của một
 * bài tập chỉ có đúng một lần là lần đầu.</p>
 */
@Service
class AttemptStore {

    /**
     * @param counted đây là lần nộp ĐẦU của học sinh cho bài tập này (độ chính xác "đúng X/Y", nhiệm vụ, rương chỉ theo lần này)
     * @param improved lần làm lại CAO HƠN điểm cao nhất trước đó: điểm bài tăng và XP cộng phần chênh (lần đầu thì false, vì đã có {@code counted})
     * @param bestPoints điểm cao nhất của em ở bài tập này sau lần nộp (mọi lần làm)
     */
    record Outcome(double fraction, int pointsPossible, int pointsEarned, boolean counted, boolean improved, int bestPoints, JsonNode feedback, boolean replay, Gamification.Gain gain) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Gamification gamification;
    private final Vocab vocab;
    private final Quests quests;

    AttemptStore(JdbcClient jdbc, ObjectMapper json, Gamification gamification, Vocab vocab, Quests quests) {
        this.quests = quests;
        this.jdbc = jdbc;
        this.json = json;
        this.gamification = gamification;
        this.vocab = vocab;
    }

    @Transactional
    Outcome record(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID clientAttemptId, JsonNode answer, PublishedCourses.Scored scored, int activeMs) {
        return record(studentId, centerId, courseId, activityId, clientAttemptId, answer, scored, activeMs, true);
    }

    /**
     * @param improvementXp làm lại cao hơn điểm cao nhất thì cộng XP phần chênh. Câu của đề thi truyền false: thi lại em đã thấy đáp án nên không có XP (điểm cao nhất vẫn được ghi,
     *                      đề tính điểm riêng theo lần thi)
     */
    @Transactional
    Outcome record(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID clientAttemptId, JsonNode answer, PublishedCourses.Scored scored, int activeMs, boolean improvementXp) {
        BigDecimal fraction = BigDecimal.valueOf(scored.fraction()).setScale(4, RoundingMode.HALF_UP);
        // Điểm làm tròn theo tỉ lệ đã làm tròn 4 chữ số, để số lưu và số trả về luôn khớp nhau.
        int earned = Math.min(scored.pointsPossible(), fraction.multiply(BigDecimal.valueOf(scored.pointsPossible())).setScale(0, RoundingMode.HALF_UP).intValueExact());

        Optional<UUID> inserted = jdbc.sql("""
                        INSERT INTO activity_attempts (client_attempt_id, student_id, center_id, course_id, course_version, lesson_id, activity_id,
                                                       activity_type, answer, result, fraction, points_possible, points_earned, counted, active_ms)
                        VALUES (:client, :student, :center, :course, :version, :lesson, :activity, :type,
                                CAST(:answer AS jsonb), CAST(:result AS jsonb), :fraction, :possible, :earned, false, :activeMs)
                        ON CONFLICT (client_attempt_id) DO NOTHING
                        RETURNING id""")
                .param("client", clientAttemptId).param("student", studentId).param("center", centerId).param("course", courseId)
                .param("version", scored.version()).param("lesson", scored.lessonId()).param("activity", activityId).param("type", scored.type())
                .param("answer", text(answer)).param("result", text(scored.feedback())).param("fraction", fraction)
                .param("possible", scored.pointsPossible()).param("earned", earned).param("activeMs", activeMs)
                .query(UUID.class).optional();
        if (inserted.isEmpty()) {
            return replay(studentId, activityId, clientAttemptId);
        }

        // xmax = 0 chỉ khi dòng vừa được INSERT (chưa từng có): đó là lần nộp đầu. Đây là hành vi của Postgres không có trong tài liệu
        // chính thức nhưng ổn định nhiều năm (đã kiểm tra trên PG 16, LearningIT có test song song); nếu nâng Postgres thì chạy lại
        // test đó. Câu này khoá dòng tiến độ tới hết
        // transaction, nên hai lần nộp song song của cùng một bài tập đi lần lượt và chỉ một bên thấy "chưa từng có".
        boolean first = jdbc.sql("""
                        INSERT INTO activity_progress (student_id, center_id, course_id, lesson_id, activity_id, first_fraction, first_points, best_fraction, best_points)
                        VALUES (:student, :center, :course, :lesson, :activity, :fraction, :earned, :fraction, :earned)
                        ON CONFLICT (student_id, center_id, activity_id) DO UPDATE
                           SET best_fraction = GREATEST(activity_progress.best_fraction, EXCLUDED.best_fraction),
                               attempts = activity_progress.attempts + 1, updated_at = now()
                        RETURNING (xmax = 0)""")
                .param("student", studentId).param("center", centerId).param("course", courseId).param("lesson", scored.lessonId())
                .param("activity", activityId).param("fraction", fraction).param("earned", earned)
                .query(Boolean.class).single();
        // Làm lại (lần 1, lần 2... đều được chấm): điểm cao nhất mới thì tính phần CHÊNH. Dòng tiến độ đã bị câu upsert ở trên khoá tới hết transaction, nên
        // `old` là điểm cao nhất ngay trước lần này và hai lần nộp song song không cùng thấy một `old`.
        int previousBest = earned;
        if (!first) {
            previousBest = jdbc.sql("""
                            UPDATE activity_progress ap SET best_points = GREATEST(ap.best_points, :earned)
                              FROM (SELECT best_points FROM activity_progress WHERE student_id = :student AND center_id = :center AND activity_id = :activity) old
                             WHERE ap.student_id = :student AND ap.center_id = :center AND ap.activity_id = :activity
                         RETURNING old.best_points""")
                    .param("student", studentId).param("center", centerId).param("activity", activityId).param("earned", earned)
                    .query(Integer.class).single();
        }
        int improvement = first || !improvementXp ? 0 : Math.max(0, earned - previousBest);
        if (first) {
            jdbc.sql("UPDATE activity_attempts SET counted = true WHERE id = :id").param("id", inserted.get()).update();
        }
        // Sổ tay từ vựng (B14): mỗi lần nộp bài thẻ MỚI là một lượt gặp các từ, kể cả khi không phải lần làm đầu. Một câu cho cả bài.
        vocab.record(studentId, centerId, courseId, scored.vocab());
        // XP, streak, huy hiệu: cùng transaction, từ kết quả `first` vừa quyết định ở trên.
        Gamification.Gain gain = gamification.onAttempt(studentId, centerId, courseId, scored.lessonId(), activityId, substantive(scored) ? scored.type() : null, earned, scored.pointsPossible(), scored.pointsPossible() > 0 && fraction.compareTo(BigDecimal.ONE) >= 0, activeMs, first, improvement);
        quests.onChallengeAttempt(studentId, centerId, activityId);
        return new Outcome(fraction.doubleValue(), scored.pointsPossible(), earned, first, improvement > 0, Math.max(previousBest, earned), "CODE_GRID".equals(scored.type()) ? withCenterRecord(centerId, activityId, scored.feedback()) : scored.feedback(), false, gain);
    }

    /**
     * Bài dự án (Sân khấu Khối, Sân khấu Bé, Xưởng App) mà rubric rỗng chấm điểm 1 cho mọi bài nộp: điểm tối đa không chứng tỏ em đã làm gì, nên không tính cho
     * huy hiệu cấp lập trình. Các loại khác không có danh sách `checks` nên luôn tính.
     */
    private static boolean substantive(PublishedCourses.Scored scored) {
        JsonNode checks = scored.feedback().path("checks");
        return !checks.isArray() || !checks.isEmpty();
    }

    /**
     * Kỷ lục của trung tâm cho bài CODE_GRID (B24): giải TRỌN bài (về đích và nhặt đủ xu, theo {@code result} của bộ chấm) thì ghi nếu ít khối hơn kỷ lục cũ, bằng MỘT
     * câu UPSERT có điều kiện (hai lần nộp song song không ghi đè kỷ lục tốt hơn). Trả phản hồi có thêm {@code centerRecord} (số khối ít nhất của trung tâm, null nếu
     * chưa ai giải trọn). Chỉ dùng cho phản hồi trả về, không ghi vào lần nộp đã lưu: gửi lại cùng id trả bản đã lưu (không có kỷ lục).
     */
    private JsonNode withCenterRecord(UUID centerId, UUID activityId, JsonNode feedback) {
        JsonNode result = feedback.path("result");
        boolean solved = result.path("reached").asBoolean() && result.path("coins").asInt() >= result.path("coinsTotal").asInt();
        if (solved) {
            jdbc.sql("""
                            INSERT INTO activity_records (center_id, activity_id, best_blocks) VALUES (:center, :activity, :blocks)
                            ON CONFLICT (center_id, activity_id) DO UPDATE SET best_blocks = EXCLUDED.best_blocks, updated_at = now()
                             WHERE activity_records.best_blocks > EXCLUDED.best_blocks""")
                    .param("center", centerId).param("activity", activityId).param("blocks", Math.max(1, result.path("blocks").asInt())).update();
        }
        Integer best = jdbc.sql("SELECT best_blocks FROM activity_records WHERE center_id = :center AND activity_id = :activity")
                .param("center", centerId).param("activity", activityId).query(Integer.class).optional().orElse(null);
        com.fasterxml.jackson.databind.node.ObjectNode copy = feedback.deepCopy();
        if (best == null) {
            copy.putNull("centerRecord");
        } else {
            copy.put("centerRecord", best);
        }
        return copy;
    }

    /**
     * Đã có lần nộp với id này chưa? Gọi TRƯỚC khi chấm: lần gửi lại phải trả đúng kết quả đã lưu kể cả khi bài vừa bị giáo viên
     * xoá hoặc sửa trong lúc chờ, lúc đó chấm lại sẽ lỗi trong khi lần nộp đầu đã được ghi.
     */
    @Transactional(readOnly = true)
    Optional<Outcome> findReplay(UUID studentId, UUID activityId, UUID clientAttemptId) {
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM activity_attempts WHERE client_attempt_id = :client)")
                .param("client", clientAttemptId).query(Boolean.class).single();
        return exists ? Optional.of(replay(studentId, activityId, clientAttemptId)) : Optional.empty();
    }

    /** Gửi lại cùng id: trả kết quả đã lưu. Id thuộc học sinh khác hoặc bài tập khác là 409, không lộ kết quả của ai. */
    private Outcome replay(UUID studentId, UUID activityId, UUID clientAttemptId) {
        record Stored(UUID studentId, UUID activityId, double fraction, int possible, int earned, boolean counted, int best, String result) {
        }
        Stored stored = jdbc.sql("""
                        SELECT a.student_id, a.activity_id, a.fraction, a.points_possible, a.points_earned, a.counted, a.result::text AS result,
                               COALESCE((SELECT p.best_points FROM activity_progress p WHERE p.student_id = a.student_id AND p.center_id = a.center_id AND p.activity_id = a.activity_id), a.points_earned) AS best
                          FROM activity_attempts a WHERE a.client_attempt_id = :client""")
                .param("client", clientAttemptId)
                .query((rs, i) -> new Stored(rs.getObject("student_id", UUID.class), rs.getObject("activity_id", UUID.class), rs.getBigDecimal("fraction").doubleValue(),
                        rs.getInt("points_possible"), rs.getInt("points_earned"), rs.getBoolean("counted"), rs.getInt("best"), rs.getString("result")))
                .single();
        if (!stored.studentId().equals(studentId) || !stored.activityId().equals(activityId)) {
            throw new ApiException(HttpStatus.CONFLICT, "ATTEMPT_ID_REUSED", "Mã lần nộp này đã được dùng cho một bài khác.");
        }
        try {
            return new Outcome(stored.fraction(), stored.possible(), stored.earned(), stored.counted(), false, stored.best(), json.readTree(stored.result()), true, Gamification.Gain.NONE);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kết quả đã lưu của lần nộp " + clientAttemptId + " không phải JSON", e);
        }
    }

    /** Lần nộp gần nhất của một bài tập: tỉ lệ, câu trả lời của em và phản hồi đã trả lúc nộp. */
    record Latest(double fraction, JsonNode answer, JsonNode feedback) {
    }

    /**
     * Lần nộp GẦN NHẤT của em cho từng bài tập trong {@code activityIds} (xem lại bài, Nhóm 13): một câu SELECT theo {@code ix_activity_attempts_student}; bài chưa nộp vắng trong kết quả.
     * Lọc theo CẢ học sinh và trung tâm: id bài tập của người khác không đọc được gì.
     */
    @Transactional(readOnly = true)
    Map<UUID, Latest> latest(UUID studentId, UUID centerId, java.util.Collection<UUID> activityIds) {
        Map<UUID, Latest> out = new java.util.HashMap<>();
        if (activityIds.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT DISTINCT ON (activity_id) activity_id, fraction, answer::text AS answer, result::text AS result
                          FROM activity_attempts
                         WHERE student_id = :student AND center_id = :center AND activity_id IN (:activities)
                         ORDER BY activity_id, created_at DESC, id DESC""")
                .param("student", studentId).param("center", centerId).param("activities", activityIds)
                .query((rs, i) -> {
                    try {
                        return out.put(rs.getObject("activity_id", UUID.class), new Latest(rs.getBigDecimal("fraction").doubleValue(), json.readTree(rs.getString("answer")), json.readTree(rs.getString("result"))));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Lần nộp đã lưu không phải JSON", e);
                    }
                }).list();
        return out;
    }

    private String text(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được JSON", e);
        }
    }
}
