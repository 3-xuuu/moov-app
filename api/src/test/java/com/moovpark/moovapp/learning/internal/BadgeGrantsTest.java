package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.learning.BadgeGrants;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;

/** Huy hiệu trao từ ngoài module phải là huy hiệu có thật của `Gamification.Badge` (cùng tên với `ck_student_badges_badge`). */
class BadgeGrantsTest {

    @Test
    void everyExternallyGrantedBadgeIsAGamificationBadge() {
        for (BadgeGrants.Badge badge : BadgeGrants.Badge.values()) {
            assertThatCode(() -> Gamification.Badge.valueOf(badge.name())).doesNotThrowAnyException();
        }
    }
}
