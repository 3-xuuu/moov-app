package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

/**
 * Gỡ khoá tạo mã sau khi nạp (A4) chạy trong savepoint: lỗi ở đó, kể cả lỗi SQL (Postgres huỷ cả transaction nếu không có
 * savepoint), không bao giờ làm mất khoản nạp đã thu tiền.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TopupUnblockSavepointIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JdbcClient jdbcClient;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    CreditLedger ledger;
    @Autowired
    TransactionTemplate tx;
    @MockitoSpyBean
    MinTopupService minTopup;

    UUID centerId;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        centerId = new StaffFixtures(mvc, jdbc, encoder).createCenter("savepoint");
        jdbc.update("UPDATE centers SET code_issuing_blocked = true, code_issuing_blocked_reason = 'MIN_TOPUP' WHERE id = ?", centerId);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void aFailingUnblockNeverLosesThePaidCredits() {
        doAnswer(invocation -> jdbcClient.sql("SELECT 1 / 0").query(Integer.class).single()).when(minTopup).afterTopup(centerId);

        int balance = tx.execute(status -> ledger.creditTopup(centerId, UUID.randomUUID(), 50));

        assertThat(balance).isEqualTo(50);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerId)).isEqualTo(50);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_ledger WHERE center_id = ? AND entry_type = 'TOPUP'",
                Long.class, centerId)).isEqualTo(1);
        // Gỡ khoá chưa làm được: job hằng ngày sẽ gỡ.
        assertThat(jdbc.queryForObject("SELECT code_issuing_blocked FROM centers WHERE id = ?", Boolean.class, centerId)).isTrue();
    }
}
