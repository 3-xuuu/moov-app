package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.learning.StudyLimits;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Cổng giới hạn học của phụ huynh cho module khác: chính {@link StudyGate} của bài học. */
@Service
class StudyLimitsFacade implements StudyLimits {

    private final StudyGate gate;

    StudyLimitsFacade(StudyGate gate) {
        this.gate = gate;
    }

    @Override
    public void require(UUID studentId, UUID centerId) {
        gate.require(studentId, centerId);
    }
}
