package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.ai.AiRequestLog;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code ai_requests}: nhật ký mọi lượt dùng AI. Chỉ ghi qua đây. */
@Service
class AiRequestStore implements AiRequestLog {

    static final int SUMMARY_MAX = 200;

    /** @param result chỉ có khi DONE; @param errorCode chỉ có khi FAILED */
    record Row(UUID id, String feature, UUID activityId, String status, String blockReason, int credits, JsonNode result, String errorCode) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    AiRequestStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true)
    Optional<Row> find(UUID studentId, UUID centerId, UUID requestId) {
        return jdbc.sql("""
                        SELECT id, feature, activity_id, status, block_reason, credits, result::text AS result, error_code FROM ai_requests
                         WHERE student_id = :student AND center_id = :center AND request_id = :request""")
                .param("student", studentId).param("center", centerId).param("request", requestId)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("feature"), rs.getObject("activity_id", UUID.class), rs.getString("status"),
                        rs.getString("block_reason"), rs.getInt("credits"), read(rs.getString("result")), rs.getString("error_code")))
                .optional();
    }

    /**
     * Kết quả CÓ ĐIỂM ({@code GRADED}) gần nhất của em cho một bài viết: mở lại bài vẫn thấy thứ đã trả Kim cương, lượt không chấm được (đã hoàn) sau đó không che mất.
     * Chỉ còn trong thời hạn giữ nhật ký AI ({@code ai.log_keep_days}).
     */
    @Transactional(readOnly = true)
    Optional<JsonNode> latestGraded(UUID studentId, UUID centerId, String feature, UUID activityId) {
        return jdbc.sql("""
                        SELECT result::text FROM ai_requests
                         WHERE student_id = :student AND center_id = :center AND feature = :feature AND activity_id = :activity AND status = 'DONE' AND result ->> 'status' = 'GRADED'
                         ORDER BY created_at DESC LIMIT 1""")
                .param("student", studentId).param("center", centerId).param("feature", feature).param("activity", activityId)
                .query(String.class).optional().map(this::read);
    }

    /** Ghi lượt PENDING (câu CHIẾM mã yêu cầu). @return rỗng nếu mã này đã có dòng (hai request cùng mã chạy song song: chỉ một bên đi tiếp) */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<UUID> claim(UUID studentId, UUID centerId, UUID requestId, String feature, String summary, UUID activityId, int credits, int freeTurns) {
        return jdbc.sql("""
                        INSERT INTO ai_requests (request_id, student_id, center_id, feature, summary, status, credits, free_turns, activity_id)
                        VALUES (:request, :student, :center, :feature, :summary, 'PENDING', :credits, :freeTurns, :activity)
                        ON CONFLICT (student_id, center_id, request_id) DO NOTHING RETURNING id""")
                .param("request", requestId).param("student", studentId).param("center", centerId).param("feature", feature).param("summary", summary(summary))
                .param("credits", credits).param("freeTurns", freeTurns).param("activity", activityId).query(UUID.class).optional();
    }

    /** Lượt bị chặn: 0 credit. Trùng mã thì bỏ qua (lượt đó đã có dòng). */
    @Transactional
    void logBlocked(UUID studentId, UUID centerId, UUID requestId, String feature, String summary, UUID activityId, String reason) {
        jdbc.sql("""
                        INSERT INTO ai_requests (request_id, student_id, center_id, feature, summary, status, block_reason, activity_id, finished_at)
                        VALUES (:request, :student, :center, :feature, :summary, 'BLOCKED', :reason, :activity, now())
                        ON CONFLICT (student_id, center_id, request_id) DO NOTHING""")
                .param("request", requestId).param("student", studentId).param("center", centerId).param("feature", feature).param("summary", summary(summary))
                .param("reason", reason).param("activity", activityId).update();
    }

    /** PENDING sang DONE. @return false nếu dòng không còn PENDING (job dọn đã đánh dấu FAILED và hoàn credit): người gọi bỏ kết quả. */
    @Transactional(propagation = Propagation.MANDATORY)
    boolean markDone(UUID id, JsonNode result) {
        return jdbc.sql("UPDATE ai_requests SET status = 'DONE', result = CAST(:result AS jsonb), finished_at = now() WHERE id = :id AND status = 'PENDING'")
                .param("id", id).param("result", text(result)).update() == 1;
    }

    /**
     * PENDING sang FAILED, và đánh dấu đã hoàn nếu đã trừ credit.
     *
     * @return số credit phải hoàn (0 nếu lượt không trừ, hoặc dòng không còn PENDING: đã có người xử lý nó)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void markRefunded(UUID id) {
        jdbc.sql("UPDATE ai_requests SET refunded = true WHERE id = :id").param("id", id).update();
    }

    int markFailed(UUID id, String errorCode) {
        return jdbc.sql("""
                        UPDATE ai_requests SET status = 'FAILED', error_code = :code, refunded = (credits > 0), finished_at = now()
                         WHERE id = :id AND status = 'PENDING' RETURNING credits""")
                .param("id", id).param("code", errorCode).query(Integer.class).optional().orElse(0);
    }

    /** Số lượt tra từ của em từ {@code since}, ở MỌI trung tâm: lượt xong và lượt đang chạy (lượt lỗi, bị chặn không tính). */
    @Transactional(readOnly = true)
    int lookupsSince(UUID studentId, Instant since) {
        return jdbc.sql("SELECT count(*) FROM ai_requests WHERE student_id = :student AND feature = 'LOOKUP' AND status IN ('PENDING', 'DONE') AND created_at >= :since")
                .param("student", studentId).param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC)).query(Integer.class).single();
    }

    /** Khoá tới hết transaction: các lượt tra từ của MỘT em được đếm và ghi lần lượt. */
    @Transactional(propagation = Propagation.MANDATORY)
    void lockLookups(UUID studentId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "ai-lookup:" + studentId).query((rs, i) -> 1).single();
    }

    /** Lượt miễn phí của các tính năng {@code features} em đã dùng từ {@code since}, ở MỌI trung tâm: lượt xong và lượt đang chạy (lượt lỗi không tính). */
    @Transactional(readOnly = true)
    int freeTurnsSince(UUID studentId, Instant since, Collection<String> features) {
        return jdbc.sql("""
                        SELECT coalesce(sum(free_turns), 0) FROM ai_requests
                         WHERE student_id = :student AND free_turns > 0 AND status IN ('PENDING', 'DONE') AND created_at >= :since AND feature IN (:features)""")
                .param("student", studentId).param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC)).param("features", features).query(Integer.class).single();
    }

    /** Như trên nhưng từ trước tới nay, gồm cả dòng đã bị xoá ({@code ai_free_turns_archive}). Một câu SELECT, để không đếm lệch khi job dọn đang chuyển dòng. */
    @Transactional(readOnly = true)
    int freeTurnsEver(UUID studentId, Collection<String> features) {
        return jdbc.sql("""
                        SELECT coalesce((SELECT sum(free_turns) FROM ai_requests
                                          WHERE student_id = :student AND free_turns > 0 AND status IN ('PENDING', 'DONE') AND feature IN (:features)), 0)
                             + coalesce((SELECT sum(turns) FROM ai_free_turns_archive WHERE student_id = :student AND feature IN (:features)), 0)""")
                .param("student", studentId).param("features", features).query(Integer.class).single();
    }

    /** Khoá tới hết transaction: giá các lượt AI của MỘT em được tính và ghi lần lượt. */
    @Transactional(propagation = Propagation.MANDATORY)
    void lockFreeTurns(UUID studentId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "ai-free:" + studentId).query((rs, i) -> 1).single();
    }

    /** Lượt xong mà không đáng tính: trả lại lượt miễn phí. */
    @Transactional(propagation = Propagation.MANDATORY)
    void returnFreeTurns(UUID id) {
        jdbc.sql("UPDATE ai_requests SET free_turns = 0 WHERE id = :id").param("id", id).update();
    }

    @Transactional(readOnly = true)
    int doneHints(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT count(*) FROM ai_requests WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND feature = 'HINT' AND status = 'DONE'")
                .param("student", studentId).param("center", centerId).param("activity", activityId).query(Integer.class).single();
    }

    /** Các gợi ý đã trả cho bài này, theo thứ tự (gửi AI làm {@code previousHints}). */
    @Transactional(readOnly = true)
    List<String> previousHints(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("""
                        SELECT result->>'hint' FROM ai_requests
                         WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND feature = 'HINT' AND status = 'DONE'
                         ORDER BY created_at, id""")
                .param("student", studentId).param("center", centerId).param("activity", activityId).query(String.class).list();
    }

    /**
     * Tối đa {@code limit} lượt Buddy đã trả cho bài này, CŨ trước (gửi AI làm {@code history}). Câu hỏi và câu trả lời nằm trong {@code result}; câu hỏi đã qua bộ lọc lúc nhận.
     * Lượt từ file tải lên hay ảnh chụp cũng là một lượt hỏi đáp (cùng bài), chỉ có chữ, không có file.
     */
    @Transactional(readOnly = true)
    List<AiGateway.BuddyTurn> buddyTurns(UUID studentId, UUID centerId, UUID activityId, int limit) {
        List<AiGateway.BuddyTurn> turns = new java.util.ArrayList<>(jdbc.sql("""
                        SELECT result->>'question', result->>'answer' FROM ai_requests
                         WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND feature = 'BUDDY' AND status = 'DONE'
                         ORDER BY created_at DESC, id DESC LIMIT :limit""")
                .param("student", studentId).param("center", centerId).param("activity", activityId).param("limit", limit)
                .query((rs, i) -> new AiGateway.BuddyTurn(rs.getString(1), rs.getString(2))).list());
        java.util.Collections.reverse(turns);
        return turns;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AiLogEntry> history(UUID studentId, UUID centerId, Paging paging) {
        // Lượt nút Nghe chỉ để đếm tổng theo mã, không phải thứ "con hỏi": không hiện.
        long total = jdbc.sql("SELECT count(*) FROM ai_requests WHERE student_id = :student AND center_id = :center AND feature <> 'LOOKUP_SPEECH'")
                .param("student", studentId).param("center", centerId).query(Long.class).single();
        List<AiLogEntry> items = jdbc.sql("""
                        SELECT id, feature, summary, status, block_reason, credits, refunded, created_at FROM ai_requests
                         WHERE student_id = :student AND center_id = :center AND feature <> 'LOOKUP_SPEECH' ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset""")
                .param("student", studentId).param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new AiLogEntry(rs.getObject("id", UUID.class), rs.getString("feature"), rs.getString("summary"), rs.getString("status"), rs.getString("block_reason"),
                        rs.getInt("credits"), rs.getBoolean("refunded"), rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Integer> hintCounts(UUID studentId, UUID centerId, Collection<UUID> activityIds) {
        if (activityIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Integer> counts = new HashMap<>();
        jdbc.sql("""
                        SELECT activity_id, count(*) AS n FROM ai_requests
                         WHERE student_id = :student AND center_id = :center AND feature = 'HINT' AND status = 'DONE' AND activity_id IN (:ids)
                         GROUP BY activity_id""")
                .param("student", studentId).param("center", centerId).param("ids", activityIds)
                .query((rs, i) -> counts.put(rs.getObject("activity_id", UUID.class), rs.getInt("n"))).list();
        return counts;
    }

    @Override
    @Transactional(readOnly = true)
    public int buddyCount(UUID studentId, UUID centerId, Instant since, Instant until) {
        return jdbc.sql("""
                        SELECT count(*) FROM ai_requests
                         WHERE student_id = :student AND center_id = :center AND feature = 'BUDDY' AND status = 'DONE'
                           AND created_at > :since AND created_at <= :until""")
                .param("student", studentId).param("center", centerId)
                .param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC)).param("until", OffsetDateTime.ofInstant(until, ZoneOffset.UTC))
                .query(Integer.class).single();
    }

    private static String summary(String summary) {
        if (summary == null) {
            return null;
        }
        String clean = summary.strip();
        return clean.length() > SUMMARY_MAX ? clean.substring(0, SUMMARY_MAX) : clean;
    }

    private JsonNode read(String value) {
        try {
            return value == null ? null : json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kết quả AI đã lưu không phải JSON", e);
        }
    }

    private String text(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được JSON", e);
        }
    }
}
