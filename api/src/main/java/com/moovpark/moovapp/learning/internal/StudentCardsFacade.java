package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Thẻ tên (biệt danh, cấp, ẩn bảng xếp hạng) của học sinh, cho module khác. Cấp tính từ XP bằng cùng công thức với {@code /progress}. */
@Service
class StudentCardsFacade implements StudentCards {

    private final JdbcClient jdbc;
    private final PlatformSettings settings;

    StudentCardsFacade(JdbcClient jdbc, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Card> cards(UUID centerId, Collection<UUID> studentIds) {
        Map<UUID, Card> cards = new HashMap<>();
        if (studentIds.isEmpty()) {
            return cards;
        }
        int base = settings.getInt("gamification.level_base_xp");
        int step = settings.getInt("gamification.level_step_xp");
        jdbc.sql("""
                        SELECT s.student_id, s.nickname, s.xp_total, s.leaderboard_hidden, s.avatar, o.item_key AS outfit, f.item_key AS frame
                          FROM student_stats s
                          LEFT JOIN student_items o ON o.student_id = s.student_id AND o.center_id = s.center_id AND o.category = 'OUTFIT' AND o.equipped
                          LEFT JOIN student_items f ON f.student_id = s.student_id AND f.center_id = s.center_id AND f.category = 'FRAME' AND f.equipped
                         WHERE s.center_id = :center AND s.student_id IN (:students)""")
                .param("center", centerId).param("students", studentIds)
                .query((rs, i) -> Map.entry(rs.getObject("student_id", UUID.class),
                        new Card(rs.getString("nickname"), Gamification.levelOf(rs.getLong("xp_total"), base, step).level(), rs.getBoolean("leaderboard_hidden"),
                                new Look(rs.getString("avatar"), rs.getString("outfit"), rs.getString("frame")))))
                .list().forEach(entry -> cards.put(entry.getKey(), entry.getValue()));
        return cards;
    }
}
