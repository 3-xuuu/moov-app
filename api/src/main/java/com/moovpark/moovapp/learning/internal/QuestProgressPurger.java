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
 * Xoá {@code quest_progress} của các ngày quá cũ (setting {@code quest.keep_days}, B12). App chỉ đọc và nhận nhiệm vụ của HÔM NAY, nên
 * dòng cũ chỉ là lịch sử và phình theo số ngày học. Cùng kiểu {@link WeeklyXpPurger}: xoá từng lô nhỏ, mốc cắt tính bằng giờ Việt Nam
 * ở Java (ngày của dòng là ngày theo múi giờ từng trung tâm, lệch tối đa vài giờ so với mốc này, không đáng kể với hạn giữ hàng chục ngày).
 * Không dọn {@code energy_ledger}: đó là sổ, giữ mãi như {@code credit_ledger}.
 */
@Component
class QuestProgressPurger {

    private static final Logger log = LoggerFactory.getLogger(QuestProgressPurger.class);
    static final int BATCH = 5_000;
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Khoá advisory của job (chữ "QPRG"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x51505247L;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;

    QuestProgressPurger(JdbcClient jdbc, PlatformSettings settings, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(cron = "0 40 2 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} dòng quest_progress", deleted);
            }
        } catch (RuntimeException e) {
            // Lỗi một đêm không được làm hỏng lịch: đêm sau chạy lại.
            log.warn("Dọn quest_progress lỗi", e);
        }
    }

    /**
     * Một transaction giữ {@code pg_try_advisory_xact_lock}: hai instance chạy cùng lúc thì một bên bỏ qua, instance chết không giữ khoá
     * (AGENTS.md, mục API). Xoá từng lô nhưng cùng một transaction: chỉ thêm khoá dòng của các dòng cũ, không ai cộng vào ngày cũ.
     *
     * @return số dòng đã xoá
     */
    int runOnce() {
        Integer deleted = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang dọn quest_progress, bỏ qua.");
                return 0;
            }
            return purge();
        });
        return deleted == null ? 0 : deleted;
    }

    private int purge() {
        LocalDate cutoff = LocalDate.now(ZONE).minusDays(settings.getInt("quest.keep_days"));
        jdbc.sql("DELETE FROM daily_challenges WHERE day < :cutoff").param("cutoff", cutoff).update();
        int total = 0;
        int batch;
        do {
            batch = jdbc.sql("""
                            DELETE FROM quest_progress WHERE ctid IN (
                                SELECT ctid FROM quest_progress WHERE day < :cutoff LIMIT :batch)""")
                    .param("cutoff", cutoff).param("batch", BATCH).update();
            total += batch;
        } while (batch == BATCH);
        return total;
    }
}
