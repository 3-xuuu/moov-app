package com.moovpark.moovapp.payment.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Dọn {@code payment_ipn_log}. Yêu cầu go-live của VNPAY là giữ IPN tối thiểu 2 tháng: giữ 180 ngày cho dư. Dòng của lượt bị
 * chặn IP (rác, dò) giữ 7 ngày là đủ để điều tra.
 */
@Component
class IpnLogPurger {

    static final int KEEP_DAYS = 180;
    static final int KEEP_BLOCKED_DAYS = 7;

    private final JdbcClient jdbc;

    IpnLogPurger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return số dòng đã xoá */
    int runOnce() {
        return jdbc.sql("""
                        DELETE FROM payment_ipn_log
                         WHERE received_at < now() - make_interval(days => :keep)
                            OR (NOT ip_allowed AND received_at < now() - make_interval(days => :keepBlocked))""")
                .param("keep", KEEP_DAYS).param("keepBlocked", KEEP_BLOCKED_DAYS).update();
    }
}
