package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.staff.StaffNotices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;

/**
 * Cứ 15 phút đếm job AI ở Studio bị FAILED trong 60 phút vừa qua; từ {@code notice.moov_ai_failures_per_hour} job trở lên thì báo Moov
 * admin, mỗi đợt lỗi một lần, lỗi kéo dài thì mỗi giờ một lần (Nhóm 17). Không đếm job hỏng vì phía trung tâm ({@link #NOT_INCIDENTS}).
 */
@Component
class AiFailureWatch {

    private static final Logger log = LoggerFactory.getLogger(AiFailureWatch.class);
    /** Khoá advisory của job (chữ "AIFW"). Mỗi job dùng một khoá riêng. */
    private static final long LOCK_KEY = 0x41494657L;

    /** Job hỏng vì tài liệu, hạn mức, credit hay lựa chọn của trung tâm: dịch vụ AI vẫn chạy tốt nên không phải sự cố của Moov. */
    private static final Set<String> NOT_INCIDENTS = Set.of("CANCELLED", "DAILY_LIMIT", "SOURCE_UNSUITABLE", "SOURCE_NO_CONTENT", "COURSE_OUTLINE_TOO_LARGE", "NO_CREDIT",
            "AI_OFF", "QUOTA_EXCEEDED", "CHAR_BUDGET", "CENTER_NOT_EDITABLE");

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PlatformSettings settings;
    private final StaffNotices notices;
    private final boolean enabled;

    AiFailureWatch(JdbcClient jdbc, TransactionTemplate tx, PlatformSettings settings, StaffNotices notices,
                   @Value("${moovapp.ai.failure-watch-enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.settings = settings;
        this.notices = notices;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT7M")
    void scheduled() {
        if (!enabled) {
            return;
        }
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Đếm job AI lỗi không chạy được", e);
        }
    }

    void runOnce() {
        tx.executeWithoutResult(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single())) {
                return;
            }
            record Window(int failed, OffsetDateTime oldest) {
            }
            Window window = jdbc.sql("""
                    SELECT count(*) AS failed, min(finished_at) AS oldest FROM ai_studio_jobs
                     WHERE status = 'FAILED' AND finished_at > now() - interval '60 minutes' AND coalesce(error_code, '') NOT IN (:notIncidents)""")
                    .param("notIncidents", NOT_INCIDENTS)
                    .query((rs, i) -> new Window(rs.getInt("failed"), rs.getObject("oldest", OffsetDateTime.class))).single();
            int threshold = settings.getInt("notice.moov_ai_failures_per_hour");
            if (window.failed() >= threshold) {
                // Khoá theo giờ của job lỗi CŨ NHẤT còn trong cửa sổ, không theo giờ hiện tại: một đợt lỗi lúc 14:50 không báo lại lúc 15:05.
                notices.toMoovAdmins(StaffInbox.Kind.AI_FAILURES, Map.of("count", window.failed(), "threshold", threshold),
                        "ai-failures:" + window.oldest().toInstant().truncatedTo(ChronoUnit.HOURS));
            }
        });
    }
}
