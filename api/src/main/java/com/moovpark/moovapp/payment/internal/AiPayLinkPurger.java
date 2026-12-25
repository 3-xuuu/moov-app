package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Xoá link trả tiền AI Credit đã hết hạn từ hơn {@code ai.pay_link_keep_days} ngày (V46, B17). Link chỉ có tác dụng tới {@code expires_at}; sau đó nó chỉ còn là dòng
 * có id học sinh, trung tâm và gói, nên không giữ mãi. Link đã có đơn nạp tham chiếu thì GIỮ (khoá ngoại {@code topup_orders.pay_link_id}: sổ tiền không
 * được mất tham chiếu). Một transaction giữ {@code pg_try_advisory_xact_lock}, xoá từng lô nhỏ.
 */
@Component
class AiPayLinkPurger {

    private static final Logger log = LoggerFactory.getLogger(AiPayLinkPurger.class);
    static final int BATCH = 5_000;
    /** Khoá advisory của job (chữ "APLP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x41504C50L;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PlatformSettings settings;

    AiPayLinkPurger(JdbcClient jdbc, TransactionTemplate tx, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.settings = settings;
    }

    @Scheduled(cron = "0 5 3 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} link trả tiền AI hết hạn", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Dọn link trả tiền AI lỗi", e);
        }
    }

    /** @return số dòng đã xoá */
    int runOnce() {
        Integer deleted = tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single())) {
                return 0;
            }
            int keepDays = settings.getInt("ai.pay_link_keep_days");
            int total = 0;
            int batch;
            do {
                batch = jdbc.sql("""
                                DELETE FROM ai_pay_links WHERE id IN (
                                    SELECT l.id FROM ai_pay_links l
                                     WHERE l.expires_at < now() - make_interval(days => :days)
                                       AND NOT EXISTS (SELECT 1 FROM topup_orders o WHERE o.pay_link_id = l.id) LIMIT :batch)""")
                        .param("days", keepDays).param("batch", BATCH).update();
                total += batch;
            } while (batch == BATCH);
            return total;
        });
        return deleted == null ? 0 : deleted;
    }
}
