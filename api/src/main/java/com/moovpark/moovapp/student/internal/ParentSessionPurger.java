package com.moovpark.moovapp.student.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Xoá phiên chế độ phụ huynh đã hết hạn hay bị thu hồi từ hơn một ngày (B16). Phiên chỉ có tác dụng tới {@code expires_at}; giữ thêm một ngày cho dễ
 * điều tra. Một transaction giữ {@code pg_try_advisory_xact_lock}, xoá từng lô nhỏ.
 */
@Component
class ParentSessionPurger {

    private static final Logger log = LoggerFactory.getLogger(ParentSessionPurger.class);
    static final int BATCH = 5_000;
    /** Khoá advisory của job (chữ "PMSP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x504D5350L;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    ParentSessionPurger(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    @Scheduled(cron = "0 55 2 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} phiên chế độ phụ huynh", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Dọn phiên chế độ phụ huynh lỗi", e);
        }
    }

    /** @return số dòng đã xoá */
    int runOnce() {
        Integer deleted = tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single())) {
                return 0;
            }
            int total = 0;
            int batch;
            do {
                batch = jdbc.sql("""
                                DELETE FROM parent_mode_sessions WHERE id IN (
                                    SELECT id FROM parent_mode_sessions WHERE expires_at < now() - interval '1 day' OR revoked_at < now() - interval '1 day' LIMIT :batch)""")
                        .param("batch", BATCH).update();
                total += batch;
            } while (batch == BATCH);
            return total;
        });
        return deleted == null ? 0 : deleted;
    }
}
