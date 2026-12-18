package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.learning.StudentAttempts;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/** Lần nộp gần nhất: một câu SELECT theo {@code ix_activity_attempts_student}, không quét cả lịch sử. */
@Service
class StudentAttemptLookup implements StudentAttempts {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    StudentAttemptLookup(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BestSince> bestSince(UUID studentId, UUID centerId, UUID activityId, java.time.Instant since) {
        return jdbc.sql("""
                        SELECT fraction, created_at FROM activity_attempts
                         WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND created_at >= :since
                         ORDER BY fraction DESC, created_at ASC LIMIT 1""")
                .param("student", studentId).param("center", centerId).param("activity", activityId).param("since", java.sql.Timestamp.from(since))
                .query((rs, i) -> new BestSince(rs.getBigDecimal("fraction").doubleValue(), rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LastAttempt> last(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("""
                        SELECT fraction, answer::text AS answer FROM activity_attempts
                         WHERE student_id = :student AND center_id = :center AND activity_id = :activity
                         ORDER BY created_at DESC, id DESC LIMIT 1""")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, i) -> {
                    try {
                        return new LastAttempt(rs.getBigDecimal("fraction").doubleValue(), json.readTree(rs.getString("answer")));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Câu trả lời đã lưu không phải JSON", e);
                    }
                })
                .optional();
    }
}
