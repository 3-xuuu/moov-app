package com.moovpark.moovapp.student.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Xoá lượt OTP đã hết hạn từ lâu. Mỗi lượt gửi OTP là một dòng, nên thiếu job này bảng phình theo số lần đăng nhập. */
@Component
class OtpChallengePurger {

    private final JdbcClient jdbc;

    OtpChallengePurger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT7M")
    void purge() {
        jdbc.sql("DELETE FROM otp_challenges WHERE created_at < now() - interval '1 day'").update();
    }
}
