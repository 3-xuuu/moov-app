package com.moovpark.moovapp.center.internal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Không đặt MOOV_BOOTSTRAP_ADMIN_EMAIL (mặc định): chỉ tạo trung tâm MOOV, không tạo tài khoản nào. */
@SpringBootTest
class MoovBootstrapWithoutEmailIT {

    @Autowired
    MoovBootstrap bootstrap;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM staff_tokens");
        jdbc.update("DELETE FROM center_members");
        jdbc.update("DELETE FROM staff_users");
        jdbc.update("DELETE FROM centers WHERE kind = 'MOOV'");
    }

    @Test
    void createsOnlyTheMoovCenter() {
        bootstrap.bootstrap();
        bootstrap.bootstrap();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE kind = 'MOOV'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isZero();
    }

    @Test
    void theMoovSlugStaysReservedForRegistration() {
        bootstrap.bootstrap();

        // slug "moov" đã là của trung tâm MOOV: ràng buộc UNIQUE chặn thêm một trung tâm cùng slug
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> jdbc.update("INSERT INTO centers (slug, name) VALUES ('moov', 'Fake Moov')"))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }
}
