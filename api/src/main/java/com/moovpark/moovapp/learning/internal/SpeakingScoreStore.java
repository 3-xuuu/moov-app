package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.SpeakingScores;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Điểm luyện nói (B18, bảng {@code speaking_scores}). Ghi do {@code ai} gọi sau khi AI chấm; ĐỌC do nộp bài và nộp đề thi: bài SPEAKING chấm theo điểm đã lưu
 * của từng câu (câu chưa đọc là 0), không bao giờ theo câu trả lời client gửi, và không có lời gọi mạng nào lúc chấm.
 */
@Service
class SpeakingScoreStore {

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Quests quests;

    SpeakingScoreStore(JdbcClient jdbc, ObjectMapper json, Quests quests) {
        this.jdbc = jdbc;
        this.json = json;
        this.quests = quests;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    SpeakingScores.Saved record(UUID studentId, UUID centerId, UUID activityId, String itemId, UUID context, int score) {
        int[] saved = jdbc.sql("""
                        INSERT INTO speaking_scores (student_id, center_id, activity_id, item_id, context, score)
                        VALUES (:student, :center, :activity, :item, :context, :score)
                        ON CONFLICT (student_id, center_id, activity_id, item_id, context) DO UPDATE
                           SET score = GREATEST(speaking_scores.score, EXCLUDED.score), attempts = speaking_scores.attempts + 1, updated_at = now()
                        RETURNING score, attempts""")
                .param("student", studentId).param("center", centerId).param("activity", activityId).param("item", itemId).param("context", context).param("score", score)
                .query((rs, i) -> new int[]{rs.getInt("score"), rs.getInt("attempts")}).single();
        if (SpeakingScores.PRACTICE.equals(context)) {
            countForQuest(studentId, centerId, activityId, itemId, score);
        }
        return new SpeakingScores.Saved(score, saved[0], saved[1]);
    }

    /**
     * Nhiệm vụ "luyện nói": một câu đạt ngưỡng của nhiệm vụ tính MỘT lần mỗi ngày (giờ trung tâm), nên đọc đi đọc lại một câu không cày được. Câu UPDATE có điều
     * kiện {@code last_quest_day} là câu CHIẾM: hai lượt song song chỉ một bên thấy 1 dòng.
     */
    private void countForQuest(UUID studentId, UUID centerId, UUID activityId, String itemId, int score) {
        Integer threshold = jdbc.sql("SELECT min(threshold_pct) FROM daily_quests WHERE kind = 'SPEAKING' AND enabled").query(Integer.class).optional().orElse(null);
        if (threshold == null || score < threshold) {
            return;
        }
        LocalDate day = quests.today(centerId);
        int claimed = jdbc.sql("""
                        UPDATE speaking_scores SET last_quest_day = :day
                         WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND item_id = :item AND context = :context
                           AND last_quest_day IS DISTINCT FROM :day""")
                .param("day", day).param("student", studentId).param("center", centerId).param("activity", activityId).param("item", itemId).param("context", SpeakingScores.PRACTICE).update();
        if (claimed == 1) {
            quests.add(studentId, centerId, day, Quests.Kind.SPEAKING, 1);
        }
    }

    // ── Đọc điểm đã lưu để chấm ───────────────────────────────────────────────

    Set<String> scoredItems(UUID studentId, UUID centerId, UUID activityId, UUID context) {
        return jdbc.sql("SELECT item_id FROM speaking_scores WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND context = :context")
                .param("student", studentId).param("center", centerId).param("activity", activityId).param("context", context)
                .query(String.class).set();
    }

    /** Bài luyện nói trong bài học thường: kết quả chấm theo điểm đã lưu. Không phải bài SPEAKING thì trả nguyên. */
    PublishedCourses.Scored applyToLesson(PublishedCourses.Scored scored, UUID studentId, UUID centerId, UUID activityId) {
        if (scored.speakingItems().isEmpty()) {
            return scored;
        }
        Map<String, Integer> stored = new HashMap<>();
        jdbc.sql("SELECT item_id, score FROM speaking_scores WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND context = :context")
                .param("student", studentId).param("center", centerId).param("activity", activityId).param("context", SpeakingScores.PRACTICE)
                .query((rs, i) -> stored.put(rs.getString("item_id"), rs.getInt("score"))).list();
        return withScores(scored, stored);
    }

    /** Chấm cả đề: bài Nói lấy điểm đã lưu của lần thi này; "đã trả lời" khi em đã được chấm ít nhất một câu. Một câu SELECT cho mọi bài Nói của đề. */
    List<PublishedCourses.ExamScore> applyToExam(List<PublishedCourses.ExamScore> scores, UUID studentId, UUID centerId, UUID attemptId) {
        if (scores.stream().noneMatch(s -> !s.scored().speakingItems().isEmpty())) {
            return scores;
        }
        Map<UUID, Map<String, Integer>> stored = new HashMap<>();
        jdbc.sql("SELECT activity_id, item_id, score FROM speaking_scores WHERE student_id = :student AND center_id = :center AND context = :context")
                .param("student", studentId).param("center", centerId).param("context", attemptId)
                .query((rs, i) -> stored.computeIfAbsent(rs.getObject("activity_id", UUID.class), k -> new HashMap<>()).put(rs.getString("item_id"), rs.getInt("score"))).list();
        List<PublishedCourses.ExamScore> result = new ArrayList<>();
        for (PublishedCourses.ExamScore score : scores) {
            if (score.scored().speakingItems().isEmpty()) {
                result.add(score);
                continue;
            }
            Map<String, Integer> items = stored.getOrDefault(score.activityId(), Map.of());
            result.add(new PublishedCourses.ExamScore(score.activityId(), score.section(), !items.isEmpty(), score.graded(), withScores(score.scored(), items)));
        }
        return result;
    }

    /** Tỉ lệ = tổng điểm tốt nhất của từng câu chia (100 x số câu); câu chưa đọc là 0. Phản hồi chỉ có điểm từng câu, không có đáp án (không có đáp án nào). */
    private PublishedCourses.Scored withScores(PublishedCourses.Scored scored, Map<String, Integer> stored) {
        ObjectNode feedback = json.createObjectNode();
        ArrayNode items = feedback.putArray("items");
        int total = 0;
        for (String id : scored.speakingItems()) {
            int value = stored.getOrDefault(id, 0);
            total += value;
            items.addObject().put("id", id).put("score", value);
        }
        return scored.withResult(total / (100.0 * scored.speakingItems().size()), (JsonNode) feedback);
    }

}
