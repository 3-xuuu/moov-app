package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.learning.ExamWritingDrafts;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Cổng {@link ExamWritingDrafts} của màn chấm. Tách khỏi {@link WritingDraftService} vì service đó cần {@code learning.ExamWritings}: cài cổng ngay trên nó thì hai bean đòi nhau.
 */
@Component
class WritingDraftLookup implements ExamWritingDrafts {

    private final JdbcClient jdbc;

    WritingDraftLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<DraftedWriting> drafted(UUID centerId, Collection<UUID> attemptIds) {
        if (attemptIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT attempt_id, activity_id FROM ai_writing_drafts WHERE center_id = :center AND attempt_id IN (:attempts)")
                .param("center", centerId).param("attempts", attemptIds)
                .query((rs, i) -> new DraftedWriting(rs.getObject("attempt_id", UUID.class), rs.getObject("activity_id", UUID.class))).list());
    }
}
