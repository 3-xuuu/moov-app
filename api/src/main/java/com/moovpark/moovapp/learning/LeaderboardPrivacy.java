package com.moovpark.moovapp.learning;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Cờ "ẩn khỏi bảng xếp hạng" của một em ở một trung tâm (B16, phụ huynh đặt). Em bị ẩn vẫn thấy bảng và thấy chính mình trong đó; người khác không
 * thấy em, và hạng của họ tính như không có em ({@code Gamification.leaderboard}). Em cũng không được trao huy hiệu top tuần hay báo lên hạng
 * ({@code WeekRanking}). Cờ nằm ở {@code student_stats}: em chưa học gì thì dòng được tạo khi đặt cờ.
 */
@Service
public class LeaderboardPrivacy {

    private final JdbcClient jdbc;

    LeaderboardPrivacy(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public boolean isHidden(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT leaderboard_hidden FROM student_stats WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(Boolean.class).optional().orElse(false);
    }

    @Transactional
    public void setHidden(UUID studentId, UUID centerId, boolean hidden) {
        jdbc.sql("""
                        INSERT INTO student_stats (student_id, center_id, leaderboard_hidden) VALUES (:student, :center, :hidden)
                        ON CONFLICT (student_id, center_id) DO UPDATE SET leaderboard_hidden = EXCLUDED.leaderboard_hidden, updated_at = now()""")
                .param("student", studentId).param("center", centerId).param("hidden", hidden).update();
    }
}
