package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.learning.BadgeGrants;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Cửa vào công khai của huy hiệu ngoài module. */
@Service
class BadgeGrantsFacade implements BadgeGrants {

    private final JdbcClient jdbc;

    BadgeGrantsFacade(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean award(UUID studentId, UUID centerId, Badge badge, String scope) {
        return jdbc.sql("""
                        INSERT INTO student_badges (student_id, center_id, badge, scope) VALUES (:student, :center, :badge, :scope)
                        ON CONFLICT (student_id, center_id, badge, scope) DO NOTHING""")
                .param("student", studentId).param("center", centerId).param("badge", badge.name()).param("scope", scope).update() > 0;
    }
}
