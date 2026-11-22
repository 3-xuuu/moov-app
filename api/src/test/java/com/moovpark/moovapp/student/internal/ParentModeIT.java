package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PIN phụ huynh, khoá chế độ phụ huynh và OTP có mục đích (plan GĐ2 B16): PIN yếu bị từ chối, OTP đặt PIN tách khỏi OTP đăng nhập (mã và hạn mức),
 * đếm lượt sai trước khi so (thử song song không lọt), khoá 15 phút, quá lượt trong ngày thì phải đặt lại bằng OTP, phiên gắn với học sinh và máy,
 * đổi PIN thu hồi phiên, PIN không nằm trong DB dạng đọc được.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ParentModeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String EMAIL = "student1@example.com";
    private static final String HOST = "center-a.app.moovpark.com";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    ParentSessionPurger purger;
    final ObjectMapper json = new ObjectMapper();

    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        new StaffFixtures(mvc, jdbc, encoder).createCenter("center-a");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login(EMAIL, null);
        bob = students.login("student2@example.com", null);
        jdbc.update("DELETE FROM email_outbox");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'parent.pin_lock_failures'");
        jdbc.update("UPDATE platform_settings SET value = '15' WHERE key = 'parent.pin_max_failures'");
    }

    // ── Trạng thái và OTP ─────────────────────────────────────────────────────

    @Test
    void theStatusBeforeAPinShowsOnlyAMaskedEmailHint() throws Exception {
        parent(get("/api/student/parent/status"), anna).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasPin").value(false)).andExpect(jsonPath("$.unlocked").value(false)).andExpect(jsonPath("$.resetRequired").value(false))
                .andExpect(jsonPath("$.emailHint").value("s•••@example.com"));
    }

    @Test
    void thePinOtpGoesToTheAccountEmailEncryptedAndCannotBeUsedToLogIn() throws Exception {
        requestPinOtp(anna).andExpect(status().isAccepted()).andExpect(jsonPath("$.expiresInSeconds").value(300));
        assertThat(jdbc.queryForObject("SELECT template || '|' || to_email || '|' || locale FROM email_outbox", String.class)).isEqualTo("parent-pin-otp|" + EMAIL + "|vi");
        assertThat(jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox", String.class)).startsWith("enc:"); // mã nằm trong hàng đợi dạng mã hoá
        assertThat(jdbc.queryForObject("SELECT purpose FROM otp_challenges WHERE purpose = 'PARENT_PIN'", String.class)).isEqualTo("PARENT_PIN");
        // OTP đặt PIN không đăng nhập được (mục đích khác).
        mvc.perform(post("/api/student/auth/otp/verify").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + EMAIL + "\",\"code\":\"" + pinOtp() + "\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
        // Và OTP đăng nhập không đặt được PIN.
        mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"identifier\":\"" + EMAIL + "\"}")).andExpect(status().isAccepted());
        String loginCode = outbox.revealValue("code", jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox WHERE template = 'student-otp' ORDER BY created_at DESC LIMIT 1", String.class));
        setPin(anna, loginCode, "2580").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_INVALID"));
        assertThat(count("student_parent_pins")).isZero();
    }

    @Test
    void parentOtpHasItsOwnQuotaSoResettingThePinNeverEatsTheLoginQuota() throws Exception {
        for (int i = 0; i < 5; i++) {
            jdbc.update("DELETE FROM rate_limits WHERE limit_key LIKE 'parent-pin-otp:resend:%'"); // bỏ qua chờ 60 giây giữa các lần gửi
            requestPinOtp(anna).andExpect(status().isAccepted());
        }
        jdbc.update("DELETE FROM rate_limits WHERE limit_key LIKE 'parent-pin-otp:resend:%'");
        requestPinOtp(anna).andExpect(status().isTooManyRequests()); // hết 5 lượt/ngày của đặt PIN
        // Đăng nhập OTP của chính email này vẫn gửi được: hạn mức riêng.
        mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"identifier\":\"" + EMAIL + "\"}")).andExpect(status().isAccepted());
    }

    @Test
    void theOtpRequestNeedsALoginAndAnEmail() throws Exception {
        mvc.perform(post("/api/student/parent/pin/otp").header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/parent/status")).andExpect(status().isUnauthorized());
    }

    // ── Đặt PIN ───────────────────────────────────────────────────────────────

    @Test
    void weakAndMalformedPinsAreRefusedWithoutBurningTheOtp() throws Exception {
        requestPinOtp(anna).andExpect(status().isAccepted());
        String code = pinOtp();
        for (String weak : List.of("0000", "1234", "1111", "9999", "2345", "6789", "4321", "9876", "3210", "0123")) {
            setPin(anna, code, weak).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PIN_WEAK"));
        }
        for (String malformed : List.of("123", "12345", "12a4", "    ", "")) {
            setPin(anna, code, malformed).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT attempts FROM otp_challenges WHERE purpose = 'PARENT_PIN'", Integer.class)).isZero(); // PIN xấu không tốn lượt thử OTP
        setPin(anna, code, "2580").andExpect(status().isNoContent()); // cùng mã vẫn dùng được cho PIN tốt
    }

    @Test
    void aGoodPinIsStoredOnlyAsAKeyedHashAndTheOtpWorksOnce() throws Exception {
        setUpPin(anna, "2580");
        String hash = jdbc.queryForObject("SELECT pin_hash FROM student_parent_pins WHERE student_id = ?", String.class, anna.studentId());
        assertThat(hash).matches("[0-9a-f]{64}").doesNotContain("2580");
        assertThat(hash).isNotEqualTo(sha256("2580")); // không phải hash trần: có khoá của server
        assertThat(hash).isNotEqualTo(jdbc.queryForObject("SELECT code_hash FROM otp_challenges WHERE purpose = 'PARENT_PIN' ORDER BY created_at DESC LIMIT 1", String.class));
        // Hai tài khoản cùng PIN ra hai hash khác nhau (tách theo học sinh).
        setUpPin(bob, "2580");
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT pin_hash) FROM student_parent_pins", Long.class)).isEqualTo(2);
        // OTP đã dùng không dùng lại được.
        requestPinOtp(anna).andExpect(status().isAccepted());
        String code = pinOtp();
        setPin(anna, code, "1357").andExpect(status().isNoContent());
        setPin(anna, code, "1357").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
    }

    // ── Mở khoá ───────────────────────────────────────────────────────────────

    @Test
    void unlockingSetsAnHttpOnlyCookieScopedToTheParentPathAndOpensTheGate() throws Exception {
        setUpPin(anna, "2580");
        parent(get("/api/student/parent/settings"), anna).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        MvcResult unlocked = unlock(anna, "2580").andExpect(status().isOk()).andExpect(jsonPath("$.expiresAt").exists())
                .andExpect(cookie().httpOnly("moov_pm", true)).andExpect(cookie().path("moov_pm", "/api/student/parent")).andReturn();
        Cookie pm = unlocked.getResponse().getCookie("moov_pm");
        assertThat(pm.getMaxAge()).isEqualTo(15 * 60);
        parentWith(get("/api/student/parent/status"), anna, pm).andExpect(jsonPath("$.hasPin").value(true)).andExpect(jsonPath("$.unlocked").value(true));
        parentWith(get("/api/student/parent/settings"), anna, pm).andExpect(status().isOk());
        // DB chỉ có hash SHA-256 của token, không có token.
        assertThat(jdbc.queryForObject("SELECT token_hash FROM parent_mode_sessions", String.class)).isNotEqualTo(pm.getValue()).matches("[0-9a-f]{64}");
    }

    @Test
    void theSessionBelongsToThatStudentAndThatDevice() throws Exception {
        setUpPin(anna, "2580");
        setUpPin(bob, "2580");
        Cookie pm = unlock(anna, "2580").andReturn().getResponse().getCookie("moov_pm");
        parentWith(get("/api/student/parent/settings"), bob, pm).andExpect(status().isForbidden()); // học sinh khác dùng cookie của Anna
        Cookie otherDevice = new Cookie("moov_dv", UUID.randomUUID().toString());
        mvc.perform(get("/api/student/parent/settings").header("X-Forwarded-Host", HOST).cookie(anna.access(), otherDevice, pm)).andExpect(status().isForbidden()); // máy khác
        mvc.perform(get("/api/student/parent/settings").header("X-Forwarded-Host", HOST).cookie(anna.access(), pm)).andExpect(status().isForbidden()); // không có cookie máy
        parentWith(get("/api/student/parent/settings"), anna, new Cookie("moov_pm", "garbage")).andExpect(status().isForbidden());
        parentWith(get("/api/student/parent/settings"), anna, pm).andExpect(status().isOk());
    }

    @Test
    void anExpiredOrLockedSessionNoLongerOpensTheGate() throws Exception {
        setUpPin(anna, "2580");
        Cookie pm = unlock(anna, "2580").andReturn().getResponse().getCookie("moov_pm");
        jdbc.update("UPDATE parent_mode_sessions SET expires_at = now() - interval '1 second'");
        parentWith(get("/api/student/parent/settings"), anna, pm).andExpect(status().isForbidden());
        Cookie again = unlock(anna, "2580").andReturn().getResponse().getCookie("moov_pm");
        parentWith(get("/api/student/parent/settings"), anna, again).andExpect(status().isOk());
        parentWith(post("/api/student/parent/lock").header("Origin", ORIGIN), anna, again).andExpect(status().isNoContent()).andExpect(cookie().maxAge("moov_pm", 0));
        parentWith(get("/api/student/parent/settings"), anna, again).andExpect(status().isForbidden());
    }

    @Test
    void changingThePinRevokesEveryParentSession() throws Exception {
        setUpPin(anna, "2580");
        Cookie pm = unlock(anna, "2580").andReturn().getResponse().getCookie("moov_pm");
        parentWith(get("/api/student/parent/settings"), anna, pm).andExpect(status().isOk());
        setUpPin(anna, "1357");
        parentWith(get("/api/student/parent/settings"), anna, pm).andExpect(status().isForbidden());
        unlock(anna, "2580").andExpect(status().isBadRequest()); // PIN cũ không còn
        unlock(anna, "1357").andExpect(status().isOk());
    }

    @Test
    void unlockNeedsAPinABoundDeviceAndAWellFormedPin() throws Exception {
        unlock(anna, "2580").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PIN_NOT_SET"));
        setUpPin(anna, "2580");
        unlock(anna, "12").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PIN_INVALID_FORMAT"));
        mvc.perform(post("/api/student/parent/unlock").header("Origin", ORIGIN).cookie(anna.access()).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"2580\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_NOT_REGISTERED"));
    }

    // ── Chống dò ──────────────────────────────────────────────────────────────

    @Test
    void fiveWrongPinsInARowLockTheAccountEvenAgainstTheRightPinUntilTheLockEnds() throws Exception {
        setUpPin(anna, "2580");
        for (int i = 0; i < 5; i++) {
            unlock(anna, "1111").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PIN_INVALID"));
        }
        unlock(anna, "2580").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("PIN_LOCKED"));
        parent(get("/api/student/parent/status"), anna).andExpect(jsonPath("$.lockedUntil").exists());
        assertThat(jdbc.queryForObject("SELECT locked_until > now() + interval '14 minutes' AND locked_until <= now() + interval '15 minutes' FROM student_parent_pins", Boolean.class)).isTrue();
        // Hết khoá: PIN đúng mở được, và chuỗi sai đã về 0.
        jdbc.update("UPDATE student_parent_pins SET locked_until = now() - interval '1 second'");
        unlock(anna, "2580").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT failed_streak FROM student_parent_pins", Integer.class)).isZero();
        // Bob không bị ảnh hưởng.
        setUpPin(bob, "2580");
        unlock(bob, "2580").andExpect(status().isOk());
    }

    @Test
    void loweringTheLockThresholdBelowAnExistingStreakNeverStrandsTheAccount() throws Exception {
        setUpPin(anna, "2580");
        for (int i = 0; i < 4; i++) {
            unlock(anna, "1111").andExpect(status().isBadRequest());
        }
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'parent.pin_lock_failures'");
        unlock(anna, "1111").andExpect(status().isBadRequest()); // lượt này vượt ngưỡng mới: khoá có mốc thời gian ngay
        assertThat(jdbc.queryForObject("SELECT locked_until > now() FROM student_parent_pins", Boolean.class)).isTrue();
        unlock(anna, "2580").andExpect(status().isTooManyRequests());
        jdbc.update("UPDATE student_parent_pins SET locked_until = now() - interval '1 second'");
        unlock(anna, "2580").andExpect(status().isOk()); // hết khoá thì mở được, không cần OTP
    }

    @Test
    void theAttemptThatReachesTheThresholdLocksBeforeComparingAndTheRightPinClearsItsOwnLock() throws Exception {
        setUpPin(anna, "2580");
        for (int i = 0; i < 4; i++) {
            unlock(anna, "1111").andExpect(status().isBadRequest());
        }
        unlock(anna, "2580").andExpect(status().isOk()); // lượt thứ 5 là PIN đúng: mở được và không bị khoá
        assertThat(jdbc.queryForObject("SELECT locked_until IS NULL AND failed_streak = 0 FROM student_parent_pins", Boolean.class)).isTrue();
    }

    @Test
    void aRemovedDeviceCannotUnlockAndLosesItsParentSession() throws Exception {
        setUpPin(anna, "2580");
        Cookie pm = unlock(anna, "2580").andReturn().getResponse().getCookie("moov_pm");
        parentWith(get("/api/student/parent/status"), anna, pm).andExpect(jsonPath("$.unlocked").value(true));
        jdbc.update("UPDATE devices SET removed_at = now(), removed_by = 'CENTER' WHERE student_id = ?", anna.studentId());
        parentWith(get("/api/student/parent/status"), anna, pm).andExpect(jsonPath("$.unlocked").value(false));
        parentWith(get("/api/student/parent/settings"), anna, pm).andExpect(status().isForbidden());
        unlock(anna, "2580").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_NOT_REGISTERED"));
        // Một UUID bất kỳ gửi làm cookie máy cũng không mở được.
        mvc.perform(post("/api/student/parent/unlock").header("Origin", ORIGIN).cookie(anna.access(), new Cookie("moov_dv", UUID.randomUUID().toString()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"2580\"}")).andExpect(status().isConflict());
    }

    @Test
    void settingOrChangingThePinTellsTheAccountEmail() throws Exception {
        setUpPin(anna, "2580");
        assertThat(jdbc.queryForList("SELECT template FROM email_outbox WHERE to_email = ? AND template = 'parent-pin-changed'", String.class, EMAIL)).hasSize(1);
        setUpPin(anna, "1357");
        assertThat(jdbc.queryForList("SELECT template FROM email_outbox WHERE to_email = ? AND template = 'parent-pin-changed'", String.class, EMAIL)).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT payload::text FROM email_outbox WHERE template = 'parent-pin-changed' LIMIT 1", String.class)).doesNotContain("2580").doesNotContain("1357");
        // Thư PIN sai không gửi.
        jdbc.update("DELETE FROM rate_limits");
        requestPinOtp(anna).andExpect(status().isAccepted());
        setPin(anna, pinOtp(), "1111").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE template = 'parent-pin-changed'", Long.class)).isEqualTo(2);
    }

    @Test
    void aCorrectPinInTheMiddleResetsTheStreakSoOnlyConsecutiveFailuresLock() throws Exception {
        setUpPin(anna, "2580");
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 4; i++) {
                unlock(anna, "1111").andExpect(status().isBadRequest());
            }
            unlock(anna, "2580").andExpect(status().isOk());
        }
    }

    @Test
    void tooManyFailuresInOneDayRequireAnOtpResetAndTheResetClearsEverything() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'parent.pin_lock_failures'");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'parent.pin_max_failures'");
        setUpPin(anna, "2580");
        for (int i = 0; i < 3; i++) {
            unlock(anna, "1111").andExpect(status().isBadRequest());
        }
        unlock(anna, "2580").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PIN_RESET_REQUIRED"));
        parent(get("/api/student/parent/status"), anna).andExpect(jsonPath("$.resetRequired").value(true));
        setUpPin(anna, "2580"); // đặt lại bằng OTP (cùng số cũ cũng được)
        parent(get("/api/student/parent/status"), anna).andExpect(jsonPath("$.resetRequired").value(false)).andExpect(jsonPath("$.lockedUntil").doesNotExist());
        unlock(anna, "2580").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT day_fails FROM student_parent_pins", Integer.class)).isZero();
    }

    @Test
    void failuresResetOnANewDayButTheCounterIsPerDay() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'parent.pin_lock_failures'");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'parent.pin_max_failures'");
        setUpPin(anna, "2580");
        unlock(anna, "1111").andExpect(status().isBadRequest());
        unlock(anna, "1111").andExpect(status().isBadRequest());
        jdbc.update("UPDATE student_parent_pins SET day_fails_on = day_fails_on - 1"); // hai lần sai đó là của hôm qua
        unlock(anna, "1111").andExpect(status().isBadRequest());
        unlock(anna, "1111").andExpect(status().isBadRequest());
        unlock(anna, "2580").andExpect(status().isOk()); // mới 2 lần sai hôm nay, chưa tới 3
    }

    @Test
    void parallelGuessesNeverGetMoreThanTheLockThresholdOfAttempts() throws Exception {
        setUpPin(anna, "2580");
        List<String> guesses = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            guesses.add("%04d".formatted(3000 + i * 7)); // không có "2580" trong các lần đoán sai
        }
        guesses.add("2580"); // PIN đúng lẫn trong 40 lần đoán sai, tất cả cùng lúc
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        List<Integer> statuses = new ArrayList<>();
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (String guess : guesses) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return unlock(anna, guess).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
        } finally {
            pool.shutdownNow();
        }
        // Tối đa 5 lượt được so (lượt đếm trước khi so); mọi lượt còn lại bị từ chối vì khoá: 429.
        long compared = statuses.stream().filter(s -> s == 400 || s == 200).count();
        assertThat(compared).isLessThanOrEqualTo(5);
        assertThat(statuses.stream().filter(s -> s == 429).count()).isGreaterThanOrEqualTo(guesses.size() - 5);
        assertThat(jdbc.queryForObject("SELECT locked_until IS NOT NULL OR failed_streak > 0 FROM student_parent_pins", Boolean.class)).isTrue();
    }

    // ── Dọn ───────────────────────────────────────────────────────────────────

    @Test
    void thePurgerRemovesSessionsThatExpiredOrWereRevokedMoreThanADayAgo() throws Exception {
        setUpPin(anna, "2580");
        unlock(anna, "2580").andExpect(status().isOk());
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, gen_random_uuid(), 'old', now() - interval '2 days')", anna.studentId());
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at, revoked_at) VALUES (?, gen_random_uuid(), 'rev', now() + interval '1 hour', now() - interval '2 days')", anna.studentId());
        assertThat(purger.runOnce()).isEqualTo(2);
        assertThat(count("parent_mode_sessions")).isEqualTo(1);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static String sha256(String value) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private String pinOtp() {
        String stored = jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox WHERE template = 'parent-pin-otp' ORDER BY created_at DESC LIMIT 1", String.class);
        return outbox.revealValue("code", stored);
    }

    /** Đặt PIN từ đầu: xin OTP, đọc mã từ hàng đợi, gửi PIN. Gửi lại sau 60 giây giữa các lần nên xoá bộ đếm gửi lại. */
    private void setUpPin(StudentFixtures.Browser student, String pin) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        requestPinOtp(student).andExpect(status().isAccepted());
        setPin(student, pinOtpFor(student), pin).andExpect(status().isNoContent());
    }

    private String pinOtpFor(StudentFixtures.Browser student) {
        String email = student == anna ? EMAIL : "student2@example.com";
        String stored = jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox WHERE template = 'parent-pin-otp' AND to_email = ? ORDER BY created_at DESC LIMIT 1", String.class, email);
        return outbox.revealValue("code", stored);
    }

    private ResultActions requestPinOtp(StudentFixtures.Browser student) throws Exception {
        return mvc.perform(post("/api/student/parent/pin/otp").header("Origin", ORIGIN).cookie(student.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"vi\"}"));
    }

    private ResultActions setPin(StudentFixtures.Browser student, String code, String pin) throws Exception {
        return mvc.perform(post("/api/student/parent/pin").header("Origin", ORIGIN).cookie(student.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"pin\":\"" + pin + "\"}"));
    }

    private ResultActions unlock(StudentFixtures.Browser student, String pin) throws Exception {
        return mvc.perform(post("/api/student/parent/unlock").header("Origin", ORIGIN).cookie(student.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + pin + "\"}"));
    }

    private ResultActions parent(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, StudentFixtures.Browser student) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", HOST).cookie(student.cookies()));
    }

    private ResultActions parentWith(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, StudentFixtures.Browser student, Cookie pm) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", HOST).cookie(student.access(), student.device(), pm));
    }

    @SuppressWarnings("unused")
    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
