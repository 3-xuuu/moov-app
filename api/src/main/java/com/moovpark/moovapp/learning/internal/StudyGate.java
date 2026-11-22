package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.ParentSettings;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * Cổng giới hạn học của phụ huynh (B16): chặn MỞ bài học và BẮT ĐẦU thi khi em đã học đủ phút trong ngày hoặc đang trong giờ ngừng học. Nộp bài
 * KHÔNG bị chặn (để không mất câu trả lời em đang làm), nên cổng chỉ gắn ở hai cửa vào, không ở {@code submit}.
 *
 * <p>Giờ ngừng học và "ngày" theo múi giờ của trung tâm đang mở. Phút học trong ngày là tổng thời gian app đo ({@code study_days.active_ms}, kể cả
 * thời gian thi) của em ở MỌI trung tâm trong ngày đó, vì cài đặt của phụ huynh áp cho cả tài khoản. Em không có giới hạn nào thì không tốn câu SQL
 * thứ hai ngoài việc đọc cài đặt.</p>
 */
@Service
class StudyGate {

    private final ParentSettings parent;
    private final CenterLookup centers;
    private final PlatformSettings settings;
    private final JdbcClient jdbc;

    StudyGate(ParentSettings parent, CenterLookup centers, PlatformSettings settings, JdbcClient jdbc) {
        this.parent = parent;
        this.centers = centers;
        this.settings = settings;
        this.jdbc = jdbc;
    }

    /**
     * @throws ApiException 409 {@code STUDY_CURFEW} đang trong giờ ngừng học, 409 {@code STUDY_LIMIT_REACHED} đã đủ phút hôm nay
     */
    @Transactional(readOnly = true)
    void require(UUID studentId, UUID centerId) {
        ParentSettings.StudyRules rules = parent.rules(studentId);
        if (rules.dailyLimitMinutes() == null && rules.curfewFrom() == null) {
            return;
        }
        ZoneId zone = centers.learningSettings(centerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone();
        ZonedDateTime now = ZonedDateTime.now(zone);
        if (rules.curfewFrom() != null && inCurfew(now.toLocalTime(), rules.curfewFrom(), LocalTime.of(settings.getInt("parent.curfew_until_hour"), 0))) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDY_CURFEW", "Đã quá giờ học hôm nay. Hẹn con vào sáng mai nhé.");
        }
        if (rules.dailyLimitMinutes() != null) {
            long ms = jdbc.sql("SELECT COALESCE(sum(active_ms), 0) FROM study_days WHERE student_id = :student AND day = :day")
                    .param("student", studentId).param("day", LocalDate.from(now)).query(Long.class).single();
            if (ms >= rules.dailyLimitMinutes() * 60_000L) {
                throw new ApiException(HttpStatus.CONFLICT, "STUDY_LIMIT_REACHED", "Hôm nay con đã học đủ thời gian rồi. Nghỉ ngơi và quay lại vào ngày mai nhé.");
            }
        }
    }

    /** Trong khoảng ngừng học từ {@code from} tới {@code until} sáng hôm sau; {@code from} sau {@code until} thì khoảng qua nửa đêm. */
    static boolean inCurfew(LocalTime time, LocalTime from, LocalTime until) {
        return from.isAfter(until) ? !time.isBefore(from) || time.isBefore(until) : !time.isBefore(from) && time.isBefore(until);
    }
}
