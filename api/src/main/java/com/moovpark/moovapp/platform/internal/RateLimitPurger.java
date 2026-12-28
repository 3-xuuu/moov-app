package com.moovpark.moovapp.platform.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Xoá bộ đếm đã hết cửa sổ. Trừ bộ đếm theo tháng, các cửa sổ tối đa 1 ngày, nên dòng cũ hơn 1 ngày không còn tác dụng.
 * Thiếu job này, kẻ gửi email ngẫu nhiên làm bảng phình dần.
 */
@Component
class RateLimitPurger {

    private final JdbcClient jdbc;

    RateLimitPurger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    void purge() {
        jdbc.sql("DELETE FROM rate_limits WHERE window_start < now() - interval '1 day' AND (limit_key NOT LIKE 'ai-studio-month:%' OR window_start < now() - interval '32 days')").update();
    }
}
