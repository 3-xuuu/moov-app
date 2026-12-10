package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.ParentSettings;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/** Cài đặt của phụ huynh theo học sinh (B16, bảng {@code student_parent_settings}). Chưa có dòng thì mặc định. */
@Service
class ParentSettingsService implements ParentSettings {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final ParentSettingsView DEFAULTS = new ParentSettingsView(null, null, true, false, false);

    private final JdbcClient jdbc;
    private final PlatformSettings platform;

    ParentSettingsService(JdbcClient jdbc, PlatformSettings platform) {
        this.jdbc = jdbc;
        this.platform = platform;
    }

    @Override
    @Transactional(readOnly = true)
    public ParentSettingsView get(UUID studentId) {
        return jdbc.sql("SELECT daily_limit_minutes, curfew_from, ai_enabled, weekly_report, sensors_enabled FROM student_parent_settings WHERE student_id = :id")
                .param("id", studentId)
                .query((rs, i) -> new ParentSettingsView((Integer) rs.getObject("daily_limit_minutes"),
                        rs.getObject("curfew_from", LocalTime.class) == null ? null : HH_MM.format(rs.getObject("curfew_from", LocalTime.class)),
                        rs.getBoolean("ai_enabled"), rs.getBoolean("weekly_report"), rs.getBoolean("sensors_enabled")))
                .optional().orElse(DEFAULTS);
    }

    @Override
    @Transactional
    public ParentSettingsView update(UUID studentId, ParentSettingsView settings) {
        Integer limit = settings.dailyLimitMinutes();
        if (limit != null && (limit < 10 || limit > 720)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SETTINGS_INVALID", "Giới hạn phút học mỗi ngày từ 10 đến 720.");
        }
        LocalTime curfew = parseCurfew(settings.curfewFrom());
        // Giờ ngừng học kéo dài tới parent.curfew_until_hour sáng hôm sau: đặt đúng giờ đó thì khoảng rỗng (không bao giờ chặn), nên từ chối thay vì lặng lẽ vô hiệu.
        if (curfew != null && curfew.equals(LocalTime.of(platform.getInt("parent.curfew_until_hour"), 0))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SETTINGS_INVALID", "Giờ ngừng học trùng giờ bắt đầu học buổi sáng, hãy chọn giờ khác.");
        }
        jdbc.sql("""
                        INSERT INTO student_parent_settings (student_id, daily_limit_minutes, curfew_from, ai_enabled, weekly_report, sensors_enabled)
                        VALUES (:id, :limit, :curfew, :ai, :report, :sensors)
                        ON CONFLICT (student_id) DO UPDATE SET daily_limit_minutes = EXCLUDED.daily_limit_minutes, curfew_from = EXCLUDED.curfew_from,
                                                               ai_enabled = EXCLUDED.ai_enabled, weekly_report = EXCLUDED.weekly_report,
                                                               sensors_enabled = EXCLUDED.sensors_enabled, updated_at = now()""")
                .param("id", studentId).param("limit", limit).param("curfew", curfew).param("ai", settings.aiEnabled()).param("report", settings.weeklyReport())
                .param("sensors", settings.sensorsEnabled()).update();
        return get(studentId);
    }

    @Override
    @Transactional(readOnly = true)
    public StudyRules rules(UUID studentId) {
        return jdbc.sql("SELECT daily_limit_minutes, curfew_from, ai_enabled FROM student_parent_settings WHERE student_id = :id")
                .param("id", studentId)
                .query((rs, i) -> new StudyRules((Integer) rs.getObject("daily_limit_minutes"), rs.getObject("curfew_from", LocalTime.class), rs.getBoolean("ai_enabled")))
                .optional().orElse(new StudyRules(null, null, true));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean sensorsEnabled(UUID studentId) {
        return jdbc.sql("SELECT sensors_enabled FROM student_parent_settings WHERE student_id = :id").param("id", studentId).query(Boolean.class).optional().orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> weeklyReportStudents(UUID afterId, int limit) {
        return jdbc.sql("""
                        SELECT student_id FROM student_parent_settings p
                         WHERE weekly_report AND (CAST(:after AS uuid) IS NULL OR student_id > :after)
                           AND EXISTS (SELECT 1 FROM students s WHERE s.id = p.student_id AND s.disabled_at IS NULL)
                         ORDER BY student_id LIMIT :limit""")
                .param("after", afterId).param("limit", limit).query(UUID.class).list();
    }

    private static LocalTime parseCurfew(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(value.strip(), HH_MM);
        } catch (DateTimeParseException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SETTINGS_INVALID", "Giờ ngừng học phải có dạng HH:mm.");
        }
    }
}
