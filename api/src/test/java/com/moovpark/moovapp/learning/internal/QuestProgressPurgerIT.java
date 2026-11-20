package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Job dọn {@code quest_progress} (B12): chỉ xoá ngày cũ hơn setting {@code quest.keep_days}, giữ ngày trong hạn; sổ năng lượng không bị đụng. */
@SpringBootTest
class QuestProgressPurgerIT {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    QuestProgressPurger purger;

    @BeforeEach
    @AfterEach
    void reset() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void purgesOnlyDaysOlderThanTheRetentionSetting() {
        UUID center = jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES ('quest-purge', 'Center quest-purge') RETURNING id", UUID.class);
        UUID student = jdbc.queryForObject("INSERT INTO students (phone_enc, phone_idx) VALUES ('x', 'quest-purge-idx') RETURNING id", UUID.class);
        int keep = jdbc.queryForObject("SELECT (value #>> '{}')::int FROM platform_settings WHERE key = 'quest.keep_days'", Integer.class);
        insert(center, student, "current_date", "a");
        insert(center, student, "current_date - " + (keep - 1), "b");
        insert(center, student, "current_date - " + (keep + 2), "c");
        jdbc.update("INSERT INTO student_stats (student_id, center_id, energy_balance) VALUES (?, ?, 20)", student, center);
        jdbc.update("INSERT INTO energy_ledger (student_id, center_id, kind, delta, balance_after, idempotency_key) VALUES (?, ?, 'QUEST', 20, 20, 'quest:old:a')", student, center);

        assertThat(purger.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM quest_progress", Integer.class)).isEqualTo(2);
        assertThat(purger.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger", Integer.class)).isEqualTo(1);
    }

    private void insert(UUID center, UUID student, String dayExpr, String key) {
        jdbc.update("INSERT INTO quest_progress (student_id, center_id, day, quest_key, progress, target, reward_energy) VALUES (?, ?, " + dayExpr + ", ?, 1, 2, 20)", student, center, key);
    }
}
