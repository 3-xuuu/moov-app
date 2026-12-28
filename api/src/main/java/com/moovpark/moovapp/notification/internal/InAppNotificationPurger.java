package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Xoá thông báo trong app quá {@code notification.keep_days} ngày (B15), của học sinh (theo ngày tạo) và của nhân sự (Nhóm 17, theo lần
 * cập nhật cuối để dòng gộp còn đang cộng không mất). Cùng kiểu {@code QuestProgressPurger}: một transaction giữ
 * {@code pg_try_advisory_xact_lock} (hai instance không chạy trùng, instance chết không giữ khoá), xoá từng lô nhỏ để lần chạy đầu không
 * tạo một khối WAL lớn. Thông báo chưa đọc cũng bị dọn: hộp thư không phải sổ lưu.
 */
@Component
class InAppNotificationPurger {

    private static final Logger log = LoggerFactory.getLogger(InAppNotificationPurger.class);
    static final int BATCH = 5_000;
    /** Khoá advisory của job (chữ "NTFP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x4E544650L;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;

    InAppNotificationPurger(JdbcClient jdbc, PlatformSettings settings, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(cron = "0 50 2 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} thông báo trong app", deleted);
            }
        } catch (RuntimeException e) {
            // Lỗi một đêm không được làm hỏng lịch: đêm sau chạy lại.
            log.warn("Dọn thông báo trong app lỗi", e);
        }
    }

    /** @return số dòng đã xoá */
    int runOnce() {
        Integer deleted = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang dọn thông báo, bỏ qua.");
                return 0;
            }
            int keepDays = settings.getInt("notification.keep_days");
            int total = 0;
            int batch;
            do {
                batch = jdbc.sql("""
                                DELETE FROM student_notifications WHERE id IN (
                                    SELECT id FROM student_notifications WHERE created_at < now() - make_interval(days => :days) LIMIT :batch)""")
                        .param("days", keepDays).param("batch", BATCH).update();
                total += batch;
            } while (batch == BATCH);
            do {
                batch = jdbc.sql("""
                                DELETE FROM staff_notifications WHERE id IN (
                                    SELECT id FROM staff_notifications WHERE updated_at < now() - make_interval(days => :days) LIMIT :batch)""")
                        .param("days", keepDays).param("batch", BATCH).update();
                total += batch;
            } while (batch == BATCH);
            return total;
        });
        return deleted == null ? 0 : deleted;
    }
}
