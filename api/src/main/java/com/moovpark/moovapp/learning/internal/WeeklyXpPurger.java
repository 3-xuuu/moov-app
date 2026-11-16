package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Xoá {@code weekly_xp} của các tuần quá cũ (setting {@code leaderboard.keep_weeks}). Bảng xếp hạng chỉ đọc tuần hiện tại, nên
 * dòng cũ chỉ là lịch sử và phình theo số tuần. Xoá từng lô nhỏ để lần chạy đầu (nhiều dòng cũ) không tạo một khối WAL lớn và
 * không giữ khoá dòng lâu trên các lần cộng XP đang chạy. Mốc cắt tính bằng giờ Việt Nam ở Java, không dùng {@code current_date}
 * của DB (múi giờ của phiên DB không liên quan tới tuần của trung tâm).
 */
@Component
class WeeklyXpPurger {

    private static final Logger log = LoggerFactory.getLogger(WeeklyXpPurger.class);
    static final int BATCH = 5_000;
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final JdbcClient jdbc;
    private final PlatformSettings settings;

    WeeklyXpPurger(JdbcClient jdbc, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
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

    /** @return số dòng đã xoá */
    int runOnce() {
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
