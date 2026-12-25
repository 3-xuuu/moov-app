package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Dọn {@code payment_ipn_log}. Yêu cầu go-live của VNPAY là giữ IPN tối thiểu 2 tháng: giữ 180 ngày cho dư. Dòng của lượt bị
 * chặn IP (rác, dò) giữ 7 ngày là đủ để điều tra.
 */
@Component
class IpnLogPurger {

    /** Dòng từ IP lạ (đã bị chặn) chỉ là rác dò cổng: giữ ngắn, không theo {@code payment.ipn_log_keep_days}. */
    static final int KEEP_BLOCKED_DAYS = 7;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;

    IpnLogPurger(JdbcClient jdbc, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /** @return số dòng đã xoá */
    int runOnce() {
        return jdbc.sql("""
                        DELETE FROM payment_ipn_log
                         WHERE received_at < now() - make_interval(days => :keep)
                            OR (NOT ip_allowed AND received_at < now() - make_interval(days => :keepBlocked))""")
                .param("keep", settings.getInt("payment.ipn_log_keep_days")).param("keepBlocked", KEEP_BLOCKED_DAYS).update();
    }
}
