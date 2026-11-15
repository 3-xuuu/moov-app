package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Bật hoặc tắt bảng xếp hạng tuần của app học sinh (plan mục 2, điểm 5). Chỉ OWNER, như các cài đặt khác của trung tâm. Trung tâm
 * lấy từ host. Tắt thì học sinh thấy {@code enabled: false} và không có danh sách; XP và biệt danh vẫn giữ để bật lại.
 */
@RestController
@RequestMapping("/api/admin/leaderboard")
class LeaderboardSettingController {

    record LeaderboardSetting(boolean enabled) {
    }

    record LeaderboardUpdate(@NotNull Boolean enabled) {
    }

    private final CenterAccess access;
    private final JdbcClient jdbc;
    private final AuditLog audit;

    LeaderboardSettingController(CenterAccess access, JdbcClient jdbc, AuditLog audit) {
        this.access = access;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @GetMapping
    @Transactional(readOnly = true)
    LeaderboardSetting get() {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return new LeaderboardSetting(jdbc.sql("SELECT leaderboard_enabled FROM centers WHERE id = :id").param("id", center.centerId()).query(Boolean.class).single());
    }

    @PutMapping
    @Transactional
    LeaderboardSetting update(@Valid @RequestBody LeaderboardUpdate request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        int changed = jdbc.sql("UPDATE centers SET leaderboard_enabled = :enabled, updated_at = now() WHERE id = :id AND leaderboard_enabled <> :enabled")
                .param("enabled", request.enabled()).param("id", center.centerId()).update();
        if (changed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.leaderboard_update", "center", center.centerId().toString(),
                    Map.of("enabled", request.enabled()));
        }
        return new LeaderboardSetting(request.enabled());
    }
}
