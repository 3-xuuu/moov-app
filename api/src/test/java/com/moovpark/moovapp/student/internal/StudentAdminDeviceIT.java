package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.testsupport.RecordingOtpSender;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Trung tâm reset thiết bị cho học sinh (B10, plan mục 4.6). */
@SpringBootTest
@AutoConfigureMockMvc
class StudentAdminDeviceIT {

    private static final String PHONE = "+84912345678";
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String HOST_B = "center-b.app.moovpark.com";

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
    UUID centerA;
    UUID centerB;
    Cookie teacherA;
    Cookie teacherB;
    StudentFixtures.Browser student;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, otpSender);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        teacherA = member(centerA, "teacher-a@example.com");
        teacherB = member(centerB, "teacher-b@example.com");
        student = students.loginWithPhone(PHONE, null);
        students.loginWithPhone(PHONE, null);
        profile(centerA);
        UUID firstDevice = jdbc.queryForObject("SELECT id FROM devices WHERE student_id = ? ORDER BY created_at, id LIMIT 1",
                UUID.class, student.studentId());
        jdbc.update("UPDATE students SET active_device_id = ? WHERE id = ?", firstDevice, student.studentId());
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
    }

    @Test
    void aTeacherCanResetAllDevicesAndTheStudentGetsFreshSlots() throws Exception {
        reset(HOST_A, teacherA, student.studentId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.removedDevices").value(2));

        assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM devices WHERE student_id = ? AND removed_by = 'CENTER' AND removed_at IS NOT NULL""",
                Long.class, student.studentId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT active_device_id FROM students WHERE id = ?", UUID.class, student.studentId())).isNull();
        assertThat(jdbc.queryForObject("""
                        SELECT payload->>'devicesRemoved' FROM audit_log WHERE action = 'device.center_reset'""", String.class))
                .isEqualTo("2");

        // Học sinh đăng nhập lại được từ máy mới (máy cũ đã bị xoá mềm).
        StudentFixtures.Browser fresh = students.loginWithPhone(PHONE, null);
        assertThat(fresh.session().get("deviceRegistered").asBoolean()).isTrue();
    }

    @Test
    void anotherCenterCannotResetAStudentItHasNeverHad() throws Exception {
        reset(HOST_B, teacherB, student.studentId()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STUDENT_NOT_FOUND"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM devices WHERE removed_at IS NOT NULL", Long.class)).isZero();
    }

    private org.springframework.test.web.servlet.ResultActions reset(String host, Cookie by, UUID studentId) throws Exception {
        return mvc.perform(post("/api/admin/students/" + studentId + "/devices/reset")
                .header("X-Forwarded-Host", host)
                .header("Origin", StaffFixtures.ORIGIN)
                .cookie(by));
    }

    private Cookie member(UUID centerId, String email) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, "TEACHER", "ACTIVE");
        return staff.login(email);
    }

    private void profile(UUID centerId) {
        jdbc.update("""
                        INSERT INTO student_center_profiles (student_id, center_id, terms_version, terms_accepted_at)
                        VALUES (?, ?, 'draft-1', now())""", student.studentId(), centerId);
    }
}
