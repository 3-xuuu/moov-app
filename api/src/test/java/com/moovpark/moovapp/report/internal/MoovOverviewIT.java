package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.testsupport.RecordingOtpSender;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tổng quan Moov admin (B10, plan mục 4.10): số trung tâm, lô/mã và học sinh. */
@SpringBootTest
@AutoConfigureMockMvc
class MoovOverviewIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    RecordingOtpSender otpSender;

    StaffFixtures staff;
    StudentFixtures students;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, otpSender);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
    }

    @Test
    void overviewCountsCentersCodeBatchesCodesAndStudents() throws Exception {
        UUID centerA = staff.createCenter("overview-a");
        staff.createCenter("overview-b");
        UUID owner = staff.createStaff("owner-overview@example.com", "NONE");
        staff.addMember(centerA, owner, "OWNER", "ACTIVE");
        students.loginWithPhone("+84912345678", null);
        students.loginWithPhone("+84987654321", null);

        UUID course = jdbc.queryForObject("""
                        INSERT INTO courses (center_id, title, created_by) VALUES (?, 'Khoá', ?) RETURNING id""",
                UUID.class, centerA, owner);
        UUID batch = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO code_batches (id, center_id, course_id, request_id, quantity, duration_months, validity_from,
                                                  course_source, credit_per_code, created_by)
                        VALUES (?, ?, ?, ?, 2, 12, 'ACTIVATION', 'OWN', 1, ?)""",
                batch, centerA, course, UUID.randomUUID(), owner);
        jdbc.update("""
                        INSERT INTO activation_codes (id, center_id, batch_id, seq, code, status, activated_at)
                        VALUES (gen_random_uuid(), ?, ?, 1, '23456789ABCDEFGH', 'ACTIVATED', now()),
                               (gen_random_uuid(), ?, ?, 2, '23456789ABCDEFGJ', 'AVAILABLE', NULL)""",
                centerA, batch, centerA, batch);

        StaffFixtures.Admin admin = staff.newAdmin();
        mvc.perform(get("/api/moov-admin/overview").header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.centers").value(2))
                .andExpect(jsonPath("$.codeBatches").value(1))
                .andExpect(jsonPath("$.codesCreated").value(2))
                .andExpect(jsonPath("$.codesActivated").value(1))
                .andExpect(jsonPath("$.students").value(2));
    }
}
