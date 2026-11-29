package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Xoá {@code weekly_xp} của các tuần quá cũ (setting {@code leaderboard.keep_weeks}). Bảng xếp hạng chỉ đọc tuần hiện tại, nên
 * dòng cũ chỉ là lịch sử và phình theo số tuần. Xoá từng lô nhỏ để mỗi câu DELETE ngắn (không tạo một khối WAL lớn trong một câu); cả lần chạy nằm trong
 * MỘT transaction giữ khoá advisory, nên lô nhỏ không giới hạn thời gian transaction, chỉ khoá dòng của chính các dòng cũ (không ai cộng XP vào tuần cũ).
 * Mốc cắt tính bằng giờ Việt Nam ở Java, không dùng {@code current_date}
 * của DB (múi giờ của phiên DB không liên quan tới tuần của trung tâm). Giữ {@code pg_try_advisory_xact_lock} như {@link QuestProgressPurger}: hai instance
 * chạy cùng lúc thì một bên bỏ qua (G0f).
 */
@Component
class WeeklyXpPurger {

    private static final Logger log = LoggerFactory.getLogger(WeeklyXpPurger.class);
    static final int BATCH = 5_000;
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Khoá advisory của job (chữ "WXPG"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x57585047L;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;

    WeeklyXpPurger(JdbcClient jdbc, PlatformSettings settings, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(cron = "0 30 2 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} dòng weekly_xp", deleted);
            }
        } catch (RuntimeException e) {
            // Lỗi một đêm không được làm hỏng lịch: đêm sau chạy lại.
            log.warn("Dọn weekly_xp lỗi", e);
        }
    }

    /**
     * Một transaction giữ {@code pg_try_advisory_xact_lock}: instance chết không giữ khoá. Không ai cộng vào tuần cũ, nên xoá nhiều lô trong một transaction chỉ thêm
     * khoá dòng của chính các dòng cũ.
     *
     * @return số dòng đã xoá
     */
    int runOnce() {
        Integer deleted = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang dọn weekly_xp, bỏ qua.");
                return 0;
            }
            return purge();
        });
        return deleted == null ? 0 : deleted;
    }

    private int purge() {
        LocalDate cutoff = LocalDate.now(ZONE).minusWeeks(settings.getInt("leaderboard.keep_weeks"));
        int total = 0;
        int batch;
        do {
            batch = jdbc.sql("""
                            DELETE FROM weekly_xp WHERE ctid IN (
                                SELECT ctid FROM weekly_xp WHERE week_start < :cutoff LIMIT :batch)""")
                    .param("cutoff", cutoff).param("batch", BATCH).update();
            total += batch;
        } while (batch == BATCH);
        return total;
    }
}
