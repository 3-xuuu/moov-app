package com.moovpark.moovapp.center.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Kiểm lại DNS của mọi tên miền riêng đã xác minh, 6 giờ một lần (C5): DNS hết trỏ về VM hay bản ghi TXT mất thì ngừng phục vụ và ngừng cấp chứng chỉ. Xem {@link CustomDomainService#recheckAll()}.
 * Một transaction giữ {@code pg_try_advisory_xact_lock} (như các job định kỳ khác): hai instance không cùng quét DNS và không cùng đếm {@code check_failures} (đếm đôi làm tên miền LAPSED chỉ sau một
 * lượt lỗi).
 */
@Component
class DomainRecheckJob {

    private static final Logger log = LoggerFactory.getLogger(DomainRecheckJob.class);
    /** Khoá advisory của job (chữ "DOMN"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x444F4D4EL;

    private final CustomDomainService domains;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    DomainRecheckJob(CustomDomainService domains, JdbcClient jdbc, TransactionTemplate tx) {
        this.domains = domains;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT10M")
    void run() {
        runOnce();
    }

    /** @return số tên miền đổi trạng thái; 0 nếu instance khác đang chạy */
    int runOnce() {
        Integer changed = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang kiểm lại tên miền riêng, bỏ qua.");
                return 0;
            }
            return domains.recheckAll();
        });
        return changed == null ? 0 : changed;
    }
}
