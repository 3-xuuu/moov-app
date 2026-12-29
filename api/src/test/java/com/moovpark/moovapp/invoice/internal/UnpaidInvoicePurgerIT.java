package com.moovpark.moovapp.invoice.internal;

import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Yêu cầu hoá đơn của đơn không trả bị xoá sau {@code invoice.unpaid_keep_days}; đơn đã trả và đơn còn mới thì giữ. */
@SpringBootTest
@AutoConfigureMockMvc
class UnpaidInvoicePurgerIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    UnpaidInvoicePurger purger;

    private UUID center;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        center = new StaffFixtures(mvc, jdbc, encoder).createCenter("center-a");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'invoice.unpaid_keep_days'");
    }

    @Test
    void onlyOldRequestsOfOrdersThatWereNeverPaidAreDeleted() {
        request("old-unpaid", 31, false);
        request("old-paid", 31, true);
        request("new-unpaid", 29, false);

        jdbc.update("UPDATE platform_settings SET value = '40' WHERE key = 'invoice.unpaid_keep_days'");
        assertThat(purger.runOnce()).isZero();
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'invoice.unpaid_keep_days'");
        assertThat(purger.runOnce()).isEqualTo(1);

        assertThat(jdbc.queryForList("SELECT order_ref FROM invoice_requests ORDER BY order_ref", String.class)).containsExactly("new-unpaid", "old-paid");
    }

    private void request(String ref, int daysOld, boolean paid) {
        jdbc.update("""
                INSERT INTO invoice_requests (seller, center_id, order_kind, order_id, order_ref, description, currency, amount_minor, buyer_type, country,
                                              locale, details_enc, paid_at, updated_at)
                VALUES ('CENTER', ?, 'COURSE', gen_random_uuid(), ?, 'Khoá', 'VND', 100, 'PERSONAL', 'VN', 'vi', '\\x00', CASE WHEN ? THEN now() END,
                        now() - make_interval(days => ?))""", center, ref, paid, daysOld);
    }
}
