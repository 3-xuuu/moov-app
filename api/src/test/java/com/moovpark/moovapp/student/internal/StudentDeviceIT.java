package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.RecordingOtpSender;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thiết bị của học sinh (Câu 18, plan mục 4.6, case bắt buộc ở mục 7.1): thiết bị thứ 3 bị chặn, lần tự xoá thứ 4 trong 12
 * tháng bị chặn, máy thứ 2 bắt đầu học thì máy 1 nhận 409.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StudentDeviceIT {

    private static final String PHONE = "+84912345678";
    private static final String ORIGIN = StudentFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    RecordingOtpSender otpSender;
    final ObjectMapper json = new ObjectMapper();

    StudentFixtures students;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        otpSender.reset();
        students = new StudentFixtures(mvc, jdbc, otpSender);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        otpSender.reset();
    }

    // ── Đăng ký và giới hạn số máy ────────────────────────────────────────────

    @Test
    void theFirstTwoBrowsersAreRegisteredAndTheThirdIsNot() throws Exception {
        StudentFixtures.Browser phone = students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser laptop = students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser tablet = students.loginWithPhone(PHONE, null);

        assertThat(phone.session().get("deviceRegistered").asBoolean()).isTrue();
        assertThat(laptop.session().get("deviceRegistered").asBoolean()).isTrue();
        assertThat(tablet.session().get("deviceRegistered").asBoolean()).as("máy thứ 3 vẫn đăng nhập được nhưng chưa có chỗ").isFalse();
        assertThat(phone.device().getValue()).isNotEqualTo(laptop.device().getValue());
        assertThat(count("devices WHERE removed_at IS NULL")).isEqualTo(2);

        getAs("/api/student/devices", tablet).andExpect(status().isOk())
                .andExpect(jsonPath("$.devices.length()").value(2)).andExpect(jsonPath("$.maxDevices").value(2))
                .andExpect(jsonPath("$.currentRegistered").value(false)).andExpect(jsonPath("$.selfRemovalsLeft").value(3));
        postAs("/api/student/devices/current", tablet).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_LIMIT_REACHED"));
        getAs("/api/student/auth/me", tablet).andExpect(jsonPath("$.deviceRegistered").value(false));
    }

    @Test
    void loggingInAgainFromTheSameBrowserDoesNotUseUpASecondSlot() throws Exception {
        UUID uid = UUID.randomUUID();
        students.loginWithPhone(PHONE, uid);
        students.loginWithPhone(PHONE, uid);
        students.loginWithPhone(PHONE, uid);

        assertThat(count("devices")).isEqualTo(1);
    }

    @Test
    void theLimitComesFromTheSettingNotFromCode() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'device.max_active'");

        students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser second = students.loginWithPhone(PHONE, null);

        assertThat(second.session().get("deviceRegistered").asBoolean()).isFalse();

        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'device.max_active'");
        postAs("/api/student/devices/current", second).andExpect(status().isOk()).andExpect(jsonPath("$.currentRegistered").value(true));
        assertThat(count("devices WHERE removed_at IS NULL")).isEqualTo(2);
    }

    @Test
    void theDeviceListNamesTheBrowserAndNeverStoresTheWholeUserAgent() throws Exception {
        students.loginWithPhone(PHONE, null);
        String ua = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
        jdbc.update("DELETE FROM rate_limits");
        otpSender.reset();
        mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType("application/json").content("{\"identifier\":\"" + PHONE + "\"}"))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/student/auth/otp/verify").header("Origin", ORIGIN).header("User-Agent", ua).contentType("application/json")
                .content("{\"identifier\":\"" + PHONE + "\",\"code\":\"" + otpSender.lastCodeFor(PHONE) + "\"}")).andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT label FROM devices ORDER BY created_at", String.class)).contains("iPhone · Safari").noneMatch(l -> l.contains("Mozilla"));
    }

    // ── Tự xoá máy ────────────────────────────────────────────────────────────

    @Test
    void removingADeviceFreesASlotAndIsAudited() throws Exception {
        StudentFixtures.Browser phone = students.loginWithPhone(PHONE, null);
        students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser tablet = students.loginWithPhone(PHONE, null);
        UUID phoneDevice = deviceIdOf(phone);

        removeAs(phone, phoneDevice).andExpect(status().isNoContent());
        postAs("/api/student/devices/current", tablet).andExpect(status().isOk()).andExpect(jsonPath("$.currentRegistered").value(true));

        assertThat(count("devices WHERE removed_at IS NULL")).isEqualTo(2);
        assertThat(jdbc.queryForMap("SELECT actor_type, actor_id, target_id, payload->>'countedAsRemoval' AS counted FROM audit_log WHERE action = 'device.self_remove'"))
                .containsEntry("actor_type", "STUDENT").containsEntry("actor_id", phone.studentId())
                .containsEntry("target_id", phoneDevice.toString()).containsEntry("counted", "false");
        // Máy đã xoá hết chỗ đứng trong học bài.
        mvc.perform(get("/api/student/probe/learn").cookie(phone.cookies())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_NOT_REGISTERED"));
    }

    @Test
    void aDeviceThatNeverLearnedCanBeRemovedAnyNumberOfTimes() throws Exception {
        StudentFixtures.Browser first = students.loginWithPhone(PHONE, null);
        for (int i = 0; i < 6; i++) {
            StudentFixtures.Browser extra = students.loginWithPhone(PHONE, null);
            removeAs(first, deviceIdOf(extra)).andExpect(status().isNoContent());
        }

        assertThat(count("devices WHERE removed_by = 'STUDENT'")).isEqualTo(6);
        getAs("/api/student/devices", first).andExpect(jsonPath("$.selfRemovalsLeft").value(3));
    }

    @Test
    void theFourthSelfRemovalOfADeviceThatLearnedWithinTwelveMonthsIsRefused() throws Exception {
        StudentFixtures.Browser keeper = students.loginWithPhone(PHONE, null);
        for (int i = 1; i <= 3; i++) {
            StudentFixtures.Browser other = students.loginWithPhone(PHONE, null);
            markLearned(deviceIdOf(other));
            removeAs(keeper, deviceIdOf(other)).andExpect(status().isNoContent());
            getAs("/api/student/devices", keeper).andExpect(jsonPath("$.selfRemovalsLeft").value(3 - i));
        }
        StudentFixtures.Browser fourth = students.loginWithPhone(PHONE, null);
        markLearned(deviceIdOf(fourth));

        removeAs(keeper, deviceIdOf(fourth)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_REMOVAL_LIMIT"));
        assertThat(jdbc.queryForObject("SELECT removed_at IS NULL FROM devices WHERE id = ?", Boolean.class, deviceIdOf(fourth))).isTrue();

        // Máy chưa học bài nào vẫn xoá được dù hết lượt (nâng giới hạn số máy để có chỗ cho máy thứ ba).
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'device.max_active'");
        StudentFixtures.Browser unused = students.loginWithPhone(PHONE, null);
        removeAs(keeper, deviceIdOf(unused)).andExpect(status().isNoContent());
        // Lượt cũ hơn 12 tháng không còn tính.
        jdbc.update("UPDATE devices SET removed_at = now() - interval '13 months' WHERE removed_by = 'STUDENT' AND first_learned_at IS NOT NULL");
        removeAs(keeper, deviceIdOf(fourth)).andExpect(status().isNoContent());
    }

    @Test
    void parallelRemovalsCannotSneakPastTheLimit() throws Exception {
        StudentFixtures.Browser keeper = students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser a = students.loginWithPhone(PHONE, null);
        UUID student = keeper.studentId();
        markLearned(deviceIdOf(a));
        // Hai lượt đã dùng trong năm: còn đúng một lượt.
        for (int i = 0; i < 2; i++) {
            jdbc.update("""
                    INSERT INTO devices (student_id, device_uid, first_learned_at, removed_at, removed_by)
                    VALUES (?, gen_random_uuid(), now() - interval '2 months', now() - interval '1 month', 'STUDENT')""", student);
        }
        // Chỗ trống cho máy thứ ba cùng học: nâng giới hạn số máy để có hai máy đã học cần xoá song song.
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'device.max_active'");
        StudentFixtures.Browser b = students.loginWithPhone(PHONE, null);
        markLearned(deviceIdOf(b));
        UUID deviceA = deviceIdOf(a);
        UUID deviceB = deviceIdOf(b);

        List<Integer> statuses = inParallel(2, new Callable<>() {
            private int next = 0;

            @Override
            public Integer call() throws Exception {
                UUID target;
                synchronized (this) {
                    target = next++ == 0 ? deviceA : deviceB;
                }
                return removeAs(keeper, target).andReturn().getResponse().getStatus();
            }
        });

        assertThat(statuses).containsExactlyInAnyOrder(204, 403);
        assertThat(count("devices WHERE removed_by = 'STUDENT' AND first_learned_at IS NOT NULL")).isEqualTo(3);
    }

    @Test
    void aStudentCannotRemoveAnotherStudentsDevice() throws Exception {
        StudentFixtures.Browser mine = students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser theirs = students.loginWithPhone("+84987654321", null);

        removeAs(mine, deviceIdOf(theirs)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
        removeAs(mine, UUID.randomUUID()).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT removed_at IS NULL FROM devices WHERE id = ?", Boolean.class, deviceIdOf(theirs))).isTrue();
        getAs("/api/student/devices", mine).andExpect(jsonPath("$.devices.length()").value(1));
    }

    // ── Chỉ một máy học tại một thời điểm ─────────────────────────────────────

    @Test
    void whenASecondDeviceStartsLearningTheFirstGets409UntilItClaimsTheSessionBack() throws Exception {
        StudentFixtures.Browser phone = students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser laptop = students.loginWithPhone(PHONE, null);

        learn(phone).andExpect(status().isOk()).andExpect(jsonPath("$.studentId").value(phone.studentId().toString()));
        assertThat(activeDevice(phone)).isEqualTo(deviceIdOf(phone));
        assertThat(jdbc.queryForObject("SELECT first_learned_at IS NOT NULL FROM devices WHERE id = ?", Boolean.class, deviceIdOf(phone))).isTrue();
        assertThat(jdbc.queryForObject("SELECT first_learned_at IS NULL FROM devices WHERE id = ?", Boolean.class, deviceIdOf(laptop))).isTrue();

        learn(laptop).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OTHER_DEVICE_ACTIVE"));
        learn(phone).andExpect(status().isOk());

        // "Học trên máy này?" -> đồng ý.
        postAs("/api/student/devices/current/claim", laptop).andExpect(status().isNoContent());
        learn(laptop).andExpect(status().isOk());
        learn(phone).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OTHER_DEVICE_ACTIVE"));
        assertThat(activeDevice(phone)).isEqualTo(deviceIdOf(laptop));
    }

    @Test
    void twoDevicesStartingAtTheSameTimeLeaveExactlyOneActive() throws Exception {
        StudentFixtures.Browser phone = students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser laptop = students.loginWithPhone(PHONE, null);
        List<StudentFixtures.Browser> both = List.of(phone, laptop);

        List<Integer> statuses = inParallel(2, new Callable<>() {
            private int next = 0;

            @Override
            public Integer call() throws Exception {
                StudentFixtures.Browser browser;
                synchronized (this) {
                    browser = both.get(next++);
                }
                return learn(browser).andReturn().getResponse().getStatus();
            }
        });

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    }

    @Test
    void removingTheActiveDeviceHandsTheSeatOver() throws Exception {
        StudentFixtures.Browser phone = students.loginWithPhone(PHONE, null);
        StudentFixtures.Browser laptop = students.loginWithPhone(PHONE, null);
        learn(phone).andExpect(status().isOk());

        removeAs(laptop, deviceIdOf(phone)).andExpect(status().isNoContent());

        assertThat(activeDevice(laptop)).isNull();
        learn(laptop).andExpect(status().isOk());
    }

    @Test
    void aBrowserWithoutADeviceCookieOrWithAJunkOneCannotLearn() throws Exception {
        StudentFixtures.Browser phone = students.loginWithPhone(PHONE, null);

        mvc.perform(get("/api/student/probe/learn").cookie(phone.access())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_NOT_REGISTERED"));
        mvc.perform(get("/api/student/probe/learn").cookie(phone.access(), new Cookie("moov_dv", "not-a-uuid")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_NOT_REGISTERED"));
        mvc.perform(get("/api/student/probe/learn").cookie(phone.access(), new Cookie("moov_dv", UUID.randomUUID().toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_NOT_REGISTERED"));
        // Máy của học sinh khác: cùng uid nhưng không đăng ký cho học sinh này.
        StudentFixtures.Browser other = students.loginWithPhone("+84987654321", null);
        mvc.perform(get("/api/student/probe/learn").cookie(phone.access(), other.device())).andExpect(status().isConflict());
    }

    // ── Tiện ích ──────────────────────────────────────────────────────────────

    private ResultActions getAs(String path, StudentFixtures.Browser browser) throws Exception {
        return mvc.perform(get(path).cookie(browser.cookies()));
    }

    private ResultActions postAs(String path, StudentFixtures.Browser browser) throws Exception {
        return mvc.perform(post(path).header("Origin", ORIGIN).cookie(browser.cookies()));
    }

    private ResultActions removeAs(StudentFixtures.Browser browser, UUID deviceId) throws Exception {
        return mvc.perform(delete("/api/student/devices/" + deviceId).header("Origin", ORIGIN).cookie(browser.cookies()));
    }

    private ResultActions learn(StudentFixtures.Browser browser) throws Exception {
        return mvc.perform(get("/api/student/probe/learn").cookie(browser.cookies()));
    }

    private UUID deviceIdOf(StudentFixtures.Browser browser) {
        return jdbc.queryForObject("SELECT id FROM devices WHERE device_uid = ?::uuid AND removed_at IS NULL", UUID.class, browser.device().getValue());
    }

    private UUID activeDevice(StudentFixtures.Browser browser) {
        return jdbc.queryForObject("SELECT active_device_id FROM students WHERE id = ?", UUID.class, browser.studentId());
    }

    private void markLearned(UUID deviceId) {
        jdbc.update("UPDATE devices SET first_learned_at = now() WHERE id = ?", deviceId);
    }

    private long count(String fromAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromAndWhere, Long.class);
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'device.max_active'");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'device.self_remove_per_year'");
    }

    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdown();
        }
    }
}
