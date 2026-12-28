package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Xoá đăng ký tư vấn quá {@code shop.inquiries_keep_days} ngày (V123): có tên, số điện thoại, email của phụ huynh, tên con, nên không giữ mãi.
 * Cùng kiểu {@code QuestProgressPurger}: khoá advisory để hai instance không chạy trùng, xoá từng lô.
 */
@Component
class InquiryPurger {

    private static final Logger log = LoggerFactory.getLogger(InquiryPurger.class);
    static final int BATCH = 2_000;
    /** Khoá advisory của job (chữ "INQP"). */
    static final long LOCK_KEY = 0x494E5150L;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;

    InquiryPurger(JdbcClient jdbc, PlatformSettings settings, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(cron = "0 50 2 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} đăng ký tư vấn", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Dọn course_inquiries lỗi", e);
        }
    }

    int runOnce() {
        Integer deleted = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                return 0;
            }
            int days = settings.getInt("shop.inquiries_keep_days");
            int total = 0;
            int batch;
            do {
                batch = jdbc.sql("""
                                DELETE FROM course_inquiries WHERE id IN (
                                    SELECT id FROM course_inquiries WHERE created_at < now() - make_interval(days => :days) LIMIT :batch)""")
                        .param("days", days).param("batch", BATCH).update();
                total += batch;
            } while (batch == BATCH);
            return total;
        });
        return deleted == null ? 0 : deleted;
    }
}
