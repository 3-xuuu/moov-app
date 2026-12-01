package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C4: email OTP gửi học sinh theo thương hiệu của trung tâm đang mở. Trung tâm bật "ẩn Moov App" thì thư mang cờ {@code hideMoovBadge} (khung thư bỏ dòng nhắc Moov, xem
 * {@code EmailTemplatesTest}); trung tâm khác, trang Moov và host lạ thì không.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HideMoovBadgeEmailIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM email_outbox");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theOtpEmailCarriesTheFlagOnlyForACenterThatHidesTheMoovBadge() throws Exception {
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.createCenter("center-a");
        fixtures.createCenter("center-b");
        jdbc.update("UPDATE centers SET hide_moov_badge = true WHERE slug = 'center-a'");

        requestOtp("center-a.app.moovpark.com", "a@example.com");
        requestOtp("center-b.app.moovpark.com", "b@example.com");
        requestOtp(null, "c@example.com");

        assertThat(flag("a@example.com")).isEqualTo("true");
        assertThat(flag("b@example.com")).as("trung tâm không ẩn").isNull();
        assertThat(flag("c@example.com")).as("host không phải trung tâm").isNull();
    }

    private void requestOtp(String host, String email) throws Exception {
        var request = post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"identifier\":\"" + email + "\"}");
        if (host != null) {
            request = request.header("X-Forwarded-Host", host);
        }
        mvc.perform(request).andExpect(status().isAccepted());
    }

    private String flag(String email) {
        return jdbc.queryForObject("SELECT payload->>'hideMoovBadge' FROM email_outbox WHERE template = 'student-otp' AND to_email = ?", String.class, email);
    }
}
