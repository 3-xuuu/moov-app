package com.moovpark.moovapp.invoice.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Xoá yêu cầu hoá đơn của đơn KHÔNG BAO GIỜ trả, sau {@code invoice.unpaid_keep_days} ngày kể từ lần sửa cuối: người bán không thấy dòng đó nên giữ
 * tên, địa chỉ, mã số thuế (với cá nhân là số định danh) không để làm gì. Đơn trả muộn hơn thì người mua xin lại được trong hạn thường. Một
 * transaction giữ {@code pg_try_advisory_xact_lock}, xoá từng lô nhỏ.
 */
@Component
class UnpaidInvoicePurger {

    private static final Logger log = LoggerFactory.getLogger(UnpaidInvoicePurger.class);
    static final int BATCH = 5_000;
    /** Khoá advisory của job (chữ "UIVP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x55495650L;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PlatformSettings settings;

    UnpaidInvoicePurger(JdbcClient jdbc, TransactionTemplate tx, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.settings = settings;
    }

    @Scheduled(cron = "0 15 3 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} yêu cầu hoá đơn của đơn không trả", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Dọn yêu cầu hoá đơn của đơn không trả lỗi", e);
        }
    }

    /** @return số dòng đã xoá */
    int runOnce() {
        Integer deleted = tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single())) {
                return 0;
            }
            int keepDays = settings.getInt("invoice.unpaid_keep_days");
            int total = 0;
            int batch;
            do {
                // paid_at kiểm lại ở câu xoá: tiền về đúng lúc này thì giữ dòng.
                batch = jdbc.sql("""
                                DELETE FROM invoice_requests WHERE paid_at IS NULL AND id IN (
                                    SELECT id FROM invoice_requests
                                     WHERE paid_at IS NULL AND updated_at < now() - make_interval(days => :days) LIMIT :batch)""")
                        .param("days", keepDays).param("batch", BATCH).update();
                total += batch;
            } while (batch == BATCH);
            return total;
        });
        return deleted == null ? 0 : deleted;
    }
}
