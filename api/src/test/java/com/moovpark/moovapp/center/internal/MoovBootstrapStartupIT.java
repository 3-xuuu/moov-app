package com.moovpark.moovapp.center.internal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Không gọi bootstrap() tay và không dọn DB: trung tâm MOOV phải tự có sau khi context khởi động xong.
 * Thuộc tính riêng để context (và DB) này không dùng chung với test khác.
 */
@SpringBootTest(properties = "moovapp.bootstrap.admin-name=Startup Check")
class MoovBootstrapStartupIT {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void theMoovCenterExistsRightAfterStartup() {
        assertThat(jdbc.queryForObject("SELECT slug FROM centers WHERE kind = 'MOOV'", String.class)).isEqualTo("moov");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users", Integer.class)).as("không cấu hình email nên chưa có admin").isZero();
    }
}
