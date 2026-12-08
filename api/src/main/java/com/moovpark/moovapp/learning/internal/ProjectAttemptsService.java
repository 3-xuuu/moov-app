package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.learning.ProjectAttempts;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Cài đặt {@link ProjectAttempts}: mỗi lần nộp là một lần nộp mới (id ngẫu nhiên), chấm và ghi bằng đúng {@link LearningService#submit}. Chỉ lần nộp đầu tính điểm và XP như mọi bài. */
@Service
class ProjectAttemptsService implements ProjectAttempts {

    private final LearningService learning;

    ProjectAttemptsService(LearningService learning) {
        this.learning = learning;
    }

    @Override
    public Outcome submit(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String activityType, JsonNode facts, String language) {
        LearningService.AttemptResult result = learning.submit(studentId, centerId, courseId, activityId, UUID.randomUUID(), facts, null, language, activityType);
        return new Outcome(result.fraction(), result.correct(), result.pointsPossible(), result.pointsEarned(), result.counted(), result.feedback(), result.xpGained());
    }
}
