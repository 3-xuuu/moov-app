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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * Cứ 15 phút đếm job AI ở Studio bị FAILED trong 60 phút vừa qua; từ {@code notice.moov_ai_failures_per_hour} job trở lên thì báo Moov
 * admin, mỗi giờ (theo đồng hồ) một lần (Nhóm 17). Không đếm job tự bấm Dừng và job bị từ chối vì hết hạn mức ngày: không phải sự cố.
 */
@Component
class AiFailureWatch {

    private static final Logger log = LoggerFactory.getLogger(AiFailureWatch.class);
    /** Khoá advisory của job (chữ "AIFW"). Mỗi job dùng một khoá riêng. */
    private static final long LOCK_KEY = 0x41494657L;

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
            int failed = jdbc.sql("""
                    SELECT count(*) FROM ai_studio_jobs
                     WHERE status = 'FAILED' AND finished_at > now() - interval '60 minutes' AND coalesce(error_code, '') NOT IN ('CANCELLED', 'DAILY_LIMIT')""")
                    .query(Integer.class).single();
            int threshold = settings.getInt("notice.moov_ai_failures_per_hour");
            if (failed >= threshold) {
                notices.toMoovAdmins(StaffInbox.Kind.AI_FAILURES, Map.of("count", failed, "threshold", threshold),
                        "ai-failures:" + Instant.now().truncatedTo(ChronoUnit.HOURS));
            }
        });
    }
}
