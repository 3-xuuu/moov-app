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

    /** Thiết bị gắn với tài khoản dùng chung mọi trung tâm: lặp lại việc reset sẽ đá học sinh khỏi máy ở trung tâm khác. */
    @Test
    void aStudentCanBeResetOnlyOncePerDay() throws Exception {
        reset(HOST_A, teacherA, student.studentId()).andExpect(status().isOk()).andExpect(jsonPath("$.removedDevices").value(2));

        // Học sinh đăng nhập lại bằng một máy mới. Helper đăng nhập của test xoá cả bảng rate_limits, nên dựng lại dòng đếm của lần
        // reset vừa rồi (đang trong 24 giờ).
        StudentFixtures.Browser again = students.loginWithPhone(PHONE, null);
        jdbc.update("INSERT INTO rate_limits (limit_key, hits, window_start) VALUES (?, 1, now())", "device-reset:student:" + student.studentId());

        reset(HOST_A, teacherA, student.studentId()).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("DEVICE_RESET_TOO_SOON"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM devices WHERE student_id = ? AND removed_at IS NULL", Long.class, student.studentId()))
                .as("lần thứ hai không xoá máy mới của học sinh").isEqualTo(1);
        assertThat(again.session().get("deviceRegistered").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'device.center_reset'", Long.class)).isEqualTo(1);

        // Qua 24 giờ thì reset được lại.
        jdbc.update("DELETE FROM rate_limits WHERE limit_key = ?", "device-reset:student:" + student.studentId());
        reset(HOST_A, teacherA, student.studentId()).andExpect(status().isOk()).andExpect(jsonPath("$.removedDevices").value(1));
    }

    /** Reset lúc học sinh chưa có máy nào không đổi gì nên không được khoá việc reset thật của mọi trung tâm trong 24 giờ. */
    @Test
    void aResetThatRemovedNothingDoesNotUseUpTheAllowance() throws Exception {
        jdbc.update("UPDATE devices SET removed_at = now(), removed_by = 'STUDENT' WHERE student_id = ?", student.studentId());

        reset(HOST_A, teacherA, student.studentId()).andExpect(status().isOk()).andExpect(jsonPath("$.removedDevices").value(0));

        assertThat(jdbc.queryForList("SELECT hits FROM rate_limits WHERE limit_key = ?", Integer.class, "device-reset:student:" + student.studentId())).isEmpty();
    }

    @Test
    void theWindowComesFromTheSetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'device.center_reset_hours'");
        try {
            reset(HOST_A, teacherA, student.studentId()).andExpect(status().isOk());
            jdbc.update("UPDATE rate_limits SET window_start = now() - interval '61 minutes' WHERE limit_key = ?", "device-reset:student:" + student.studentId());

            reset(HOST_A, teacherA, student.studentId()).andExpect(status().isOk());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '24' WHERE key = 'device.center_reset_hours'");
        }
    }

    @Test
    void aTeacherOfAnotherCenterCannotBurnTheStudentsResetAllowance() throws Exception {
        reset(HOST_B, teacherB, student.studentId()).andExpect(status().isNotFound());

        reset(HOST_A, teacherA, student.studentId()).andExpect(status().isOk());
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
