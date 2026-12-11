package com.moovpark.moovapp.student.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Xoá phiên gia đình (V117) đã hết hạn hay bị thu hồi từ hơn một ngày. Mỗi lần đăng nhập OTP mở một phiên mới nên bảng lớn dần nếu không dọn. Một transaction giữ
 * {@code pg_try_advisory_xact_lock}, xoá từng lô nhỏ (cùng khuôn với {@link ParentSessionPurger}).
 */
@Component
class FamilySessionPurger {

    private static final Logger log = LoggerFactory.getLogger(FamilySessionPurger.class);
    static final int BATCH = 5_000;
    /** Khoá advisory của job (chữ "FMSP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x464D5350L;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    FamilySessionPurger(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    @Scheduled(cron = "0 58 2 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} phiên gia đình", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Dọn phiên gia đình lỗi", e);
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
                                DELETE FROM family_sessions WHERE id IN (
                                    SELECT id FROM family_sessions WHERE expires_at < now() - interval '1 day' OR revoked_at < now() - interval '1 day' LIMIT :batch)""")
                        .param("batch", BATCH).update();
                total += batch;
            } while (batch == BATCH);
            return total;
        });
        return deleted == null ? 0 : deleted;
    }
}
