package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đăng nhập học sinh bằng OTP (plan mục 4.5): gửi, nhập, giới hạn, mã hoá dữ liệu, phiên, tách token với nhân sự. */
@SpringBootTest
@AutoConfigureMockMvc
class StudentAuthIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PHONE = "+84912345678";

    @Autowired
    private PiiCipher cipher;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    RecordingOtpSender otpSender;
    final ObjectMapper json = new ObjectMapper();

    StudentFixtures students;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
        students = new StudentFixtures(mvc, jdbc, otpSender);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
    }

    // ── Gửi và nhập OTP ───────────────────────────────────────────────────────

    @Test
    void phoneLoginSetsHttpOnlyCookiesAndReturnsOnlyAMaskedContact() throws Exception {
        requestOtp("0912 345 678").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.resendAfterSeconds").value(60)).andExpect(jsonPath("$.expiresInSeconds").value(300));
        assertThat(otpSender.sent()).hasSize(1);
        assertThat(otpSender.sent().getFirst().phone()).as("SĐT nội địa được chuẩn hoá về E.164").isEqualTo(PHONE);
        String code = otpSender.sent().getFirst().code();
        assertThat(code).matches("[0-9]{6}");

        MvcResult result = verify("+84 912 345 678", code, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.student.contact").value("+84•••••678"))
                .andExpect(jsonPath("$.deviceRegistered").value(true)).andReturn();

        for (String name : List.of("moov_st", "moov_sr", "moov_dv")) {
            Cookie cookie = result.getResponse().getCookie(name);
            assertThat(cookie).as(name).isNotNull();
            assertThat(cookie.isHttpOnly()).as(name + " HttpOnly").isTrue();
            assertThat(cookie.getDomain()).as(name + " Domain").isNotBlank();
        }
        assertThat(result.getResponse().getCookie("moov_sr").getPath()).isEqualTo("/api/student/auth");
        // Access token học sinh sống 5 phút (nhân sự 15): không gắn với phiên nên không chết ngay khi đăng xuất hay bị khoá.
        assertThat(result.getResponse().getCookie("moov_st").getMaxAge()).isEqualTo(300);
        // Token không nằm trong body.
        assertThat(result.getResponse().getContentAsString()).doesNotContain(result.getResponse().getCookie("moov_st").getValue());
    }

    @Test
    void phoneAndEmailAreStoredOnlyEncryptedWithABlindIndex() throws Exception {
        students.loginWithPhone(PHONE, null);
        requestOtp("Kid@Example.com").andExpect(status().isAccepted());
        verify("kid@example.com", emailOtp("kid@example.com"), null).andExpect(status().isOk());

        List<Map<String, Object>> rows = jdbc.queryForList("SELECT phone_enc, phone_idx, email_enc, email_idx FROM students ORDER BY created_at");
        assertThat(rows).hasSize(2);
        Map<String, Object> phoneRow = rows.get(0);
        assertThat((byte[]) phoneRow.get("phone_enc")).isNotEmpty().satisfies(b -> assertThat(new String(b, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("84912345678"));
        assertThat((String) phoneRow.get("phone_idx")).matches("[0-9a-f]{64}");
        assertThat(phoneRow.get("email_enc")).isNull();
        Map<String, Object> emailRow = rows.get(1);
        assertThat((String) emailRow.get("email_idx")).matches("[0-9a-f]{64}");
        assertThat(new String((byte[]) emailRow.get("email_enc"), java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("kid@example.com");
        // Không cột nào của bảng nào giữ SĐT bản rõ.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM otp_challenges WHERE target_idx LIKE '%912345678%'", Long.class)).isZero();
    }

    @Test
    void theSamePersonEnteringAPhoneInDifferentFormatsGetsOneAccount() throws Exception {
        StudentFixtures.Browser first = students.loginWithPhone("+84912345678", null);
        otpSender.reset();
        jdbc.update("DELETE FROM rate_limits");
        requestOtp("0912345678").andExpect(status().isAccepted());
        MvcResult second = verify("84912345678", otpSender.lastCodeFor(PHONE), null).andExpect(status().isOk()).andReturn();

        assertThat(json.readTree(second.getResponse().getContentAsString()).get("student").get("id").asText()).isEqualTo(first.studentId().toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM students", Long.class)).isEqualTo(1);
    }

    @Test
    void invalidIdentifiersAreRejectedBeforeAnythingIsSent() throws Exception {
        for (String bad : List.of("abc", "12345", "0123456789", "+840912345678", "+0123456789", "a@b", "   ", "+84 12 345 678")) {
            requestOtp(bad).andExpect(status().isBadRequest());
        }
        assertThat(otpSender.sent()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM otp_challenges", Long.class)).isZero();
    }

    @Test
    void emailOtpGoesThroughTheOutboxAndTheOutboxCopyIsPurgeable() throws Exception {
        requestOtp("kid@example.com").andExpect(status().isAccepted());

        assertThat(otpSender.sent()).as("OTP email không đi qua OtpSender của SĐT").isEmpty();
        Map<String, Object> row = jdbc.queryForMap("SELECT to_email, template, locale, payload->>'code' AS code FROM email_outbox");
        assertThat(row).containsEntry("to_email", "kid@example.com").containsEntry("template", "student-otp").containsEntry("locale", "vi");
        assertThat((String) row.get("code")).as("OTP trong hàng đợi phải là bản mã hoá, không phải 6 số").startsWith("enc:").doesNotMatch("[0-9]{6}");
        String code = emailOtp("kid@example.com");
        assertThat(code).matches("[0-9]{6}");
        verify("kid@example.com", code, null).andExpect(status().isOk()).andExpect(jsonPath("$.student.contact").value("k•••@example.com"));
    }

    @Test
    void theOtpIsStoredAsAHashAndWorksOnce() throws Exception {
        requestOtp(PHONE).andExpect(status().isAccepted());
        String code = otpSender.lastCodeFor(PHONE);

        assertThat(jdbc.queryForObject("SELECT code_hash FROM otp_challenges", String.class)).matches("[0-9a-f]{64}").isNotEqualTo(code);
        verify(PHONE, code, null).andExpect(status().isOk());
        verify(PHONE, code, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
        assertThat(jdbc.queryForObject("SELECT consumed_at IS NOT NULL FROM otp_challenges", Boolean.class)).isTrue();
    }

    @Test
    void aWrongCodeFiveTimesLocksTheOtpEvenForTheRightCode() throws Exception {
        requestOtp(PHONE).andExpect(status().isAccepted());
        String code = otpSender.lastCodeFor(PHONE);
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 5; i++) {
            jdbc.update("DELETE FROM rate_limits");
            verify(PHONE, wrong, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_INVALID"));
        }
        jdbc.update("DELETE FROM rate_limits");
        verify(PHONE, code, null).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_TOO_MANY_ATTEMPTS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM students", Long.class)).isZero();

        // Lấy mã mới thì dùng được.
        jdbc.update("DELETE FROM rate_limits");
        requestOtp(PHONE).andExpect(status().isAccepted());
        verify(PHONE, otpSender.lastCodeFor(PHONE), null).andExpect(status().isOk());
    }

    @Test
    void anExpiredOtpIsRejected() throws Exception {
        requestOtp(PHONE).andExpect(status().isAccepted());
        String code = otpSender.lastCodeFor(PHONE);
        jdbc.update("UPDATE otp_challenges SET expires_at = now() - interval '1 second'");

        verify(PHONE, code, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
    }

    @Test
    void aCodeForANumberNobodyRequestedIsRejected() throws Exception {
        verify("+84987654321", "123456", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
        verify(PHONE, "12345", null).andExpect(status().isBadRequest());
    }

    @Test
    void parallelVerifiesWithTheSameCodeCreateOneSession() throws Exception {
        requestOtp(PHONE).andExpect(status().isAccepted());
        String code = otpSender.lastCodeFor(PHONE);

        List<Integer> statuses = inParallel(4, () -> verify(PHONE, code, null).andReturn().getResponse().getStatus());

        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 400).hasSize(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM students", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_refresh_tokens", Long.class)).isEqualTo(1);
    }

    // ── Giới hạn ──────────────────────────────────────────────────────────────

    @Test
    void resendingBeforeSixtySecondsIsRefused() throws Exception {
        requestOtp(PHONE).andExpect(status().isAccepted());
        requestOtp(PHONE).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_RESEND_TOO_SOON"));
        // Cùng số viết khác đi vẫn là cùng số.
        requestOtp("0912345678").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_RESEND_TOO_SOON"));

        assertThat(otpSender.sent()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM otp_challenges", Long.class)).isEqualTo(1);
    }

    @Test
    void aNumberGetsAtMostFiveOtpsPerDayAndAnIpAtMostThirty() throws Exception {
        for (int i = 0; i < 5; i++) {
            jdbc.update("DELETE FROM rate_limits WHERE limit_key LIKE 'student-otp:resend:%'");
            requestOtp(PHONE).andExpect(status().isAccepted());
        }
        jdbc.update("DELETE FROM rate_limits WHERE limit_key LIKE 'student-otp:resend:%'");
        requestOtp(PHONE).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertThat(otpSender.sent()).hasSize(5);

        jdbc.update("DELETE FROM rate_limits");
        for (int i = 0; i < 30; i++) {
            requestOtp("+8498" + "%07d".formatted(1_000_000 + i)).andExpect(status().isAccepted());
        }
        requestOtp("+84981999999").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void whenTheSenderFailsTheClientGetsAGenericError() throws Exception {
        otpSender.failWith(new java.io.IOException("ZNS down, token=secret"));

        requestOtp(PHONE).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("OTP_DELIVERY_FAILED"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));

        // Lỗi ở phía nhà cung cấp không tốn lượt của học sinh: ZNS chạy lại thì xin mã được ngay, không phải chờ hay mất hạn mức ngày.
        otpSender.reset();
        requestOtp(PHONE).andExpect(status().isAccepted());
        assertThat(otpSender.sent()).hasSize(1);
    }

    @Test
    void whenPhoneOtpIsOffPhoneIsRejectedAndEmailStillWorks() throws Exception {
        otpSender.disablePhone();
        String countPhone = "SELECT count(*) FROM otp_challenges WHERE channel = 'PHONE'";
        Integer before = jdbc.queryForObject(countPhone, Integer.class);
        try {
            requestOtp(PHONE).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PHONE_LOGIN_DISABLED"));
            assertThat(otpSender.sent()).isEmpty();
            assertThat(jdbc.queryForObject(countPhone, Integer.class)).isEqualTo(before);

            requestOtp("kid-off@example.com").andExpect(status().isAccepted());
        } finally {
            otpSender.reset();
        }
    }

    @Test
    void aDisabledAccountCannotLogIn() throws Exception {
        students.loginWithPhone(PHONE, null);
        jdbc.update("UPDATE students SET disabled_at = now()");
        otpSender.reset();
        jdbc.update("DELETE FROM rate_limits");

        requestOtp(PHONE).andExpect(status().isAccepted());
        verify(PHONE, otpSender.lastCodeFor(PHONE), null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    // ── Phiên ─────────────────────────────────────────────────────────────────

    @Test
    void meNeedsALoginAndShowsTheMaskedContact() throws Exception {
        mvc.perform(get("/api/student/auth/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        StudentFixtures.Browser browser = students.loginWithPhone(PHONE, null);

        mvc.perform(get("/api/student/auth/me").cookie(browser.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.student.contact").value("+84•••••678"))
                .andExpect(jsonPath("$.student.id").value(browser.studentId().toString())).andExpect(jsonPath("$.deviceRegistered").value(true));
        // Cookie lạ hoặc bị sửa thì không vào được.
        mvc.perform(get("/api/student/auth/me").cookie(new Cookie("moov_st", browser.access().getValue() + "x"))).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRotatesTheTokenAndTheOldOneStopsWorking() throws Exception {
        StudentFixtures.Browser browser = students.loginWithPhone(PHONE, null);

        MvcResult refreshed = refresh(browser.refresh()).andExpect(status().isNoContent()).andReturn();
        Cookie newAccess = refreshed.getResponse().getCookie("moov_st");
        Cookie newRefresh = refreshed.getResponse().getCookie("moov_sr");
        assertThat(newRefresh.getValue()).isNotEqualTo(browser.refresh().getValue());
        mvc.perform(get("/api/student/auth/me").cookie(newAccess)).andExpect(status().isOk());

        // Tab thứ hai refresh bằng token cũ ngay sau đó (trong thời gian ân hạn): không bị coi là trộm, và KHÔNG được xoá cookie: tab thứ
        // nhất đã nhận cặp mới trong cookie dùng chung, xoá là đá học sinh ra (phải nhập lại OTP, tốn tiền Zalo). 204, không Set-Cookie.
        MvcResult second = refresh(browser.refresh()).andExpect(status().isNoContent()).andReturn();
        assertThat(second.getResponse().getHeaders("Set-Cookie")).as("không đặt và không xoá cookie nào").isEmpty();
        refresh(newRefresh).andExpect(status().isNoContent());
    }

    @Test
    void aRefreshThatLostTheRaceDoesNotHandOutANewTokenToACopiedOne() throws Exception {
        StudentFixtures.Browser browser = students.loginWithPhone(PHONE, null);
        refresh(browser.refresh()).andExpect(status().isNoContent());

        MvcResult copy = refresh(browser.refresh()).andExpect(status().isNoContent()).andReturn();

        // Kẻ chép token cũ trong thời gian ân hạn chẳng nhận được gì: không access token, không refresh token mới.
        assertThat(copy.getResponse().getCookie("moov_st")).isNull();
        assertThat(copy.getResponse().getCookie("moov_sr")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_refresh_tokens WHERE revoked_at IS NOT NULL", Long.class)).isZero();
    }

    @Test
    void aStolenRefreshTokenUsedAfterTheGracePeriodRevokesTheWholeFamily() throws Exception {
        StudentFixtures.Browser browser = students.loginWithPhone(PHONE, null);
        Cookie newRefresh = refresh(browser.refresh()).andExpect(status().isNoContent()).andReturn().getResponse().getCookie("moov_sr");
        jdbc.update("UPDATE student_refresh_tokens SET used_at = now() - interval '1 minute' WHERE used_at IS NOT NULL");

        refresh(browser.refresh()).andExpect(status().isUnauthorized());

        // Token mới nhất của cùng family cũng bị thu hồi: kẻ trộm lẫn người dùng thật phải đăng nhập lại.
        refresh(newRefresh).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheSessionAndClearsTheCookies() throws Exception {
        StudentFixtures.Browser browser = students.loginWithPhone(PHONE, null);

        MvcResult result = mvc.perform(post("/api/student/auth/logout").header("Origin", ORIGIN).cookie(browser.refresh()))
                .andExpect(status().isNoContent()).andReturn();

        assertThat(result.getResponse().getCookie("moov_st").getMaxAge()).isZero();
        assertThat(result.getResponse().getCookie("moov_sr").getMaxAge()).isZero();
        refresh(browser.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshWithoutACookieIs401AndClearsAnyLeftovers() throws Exception {
        MvcResult result = mvc.perform(post("/api/student/auth/refresh").header("Origin", ORIGIN))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED")).andReturn();
        assertThat(result.getResponse().getCookie("moov_st").getMaxAge()).isZero();
    }

    // ── Học sinh và nhân sự không lẫn token ───────────────────────────────────

    @Test
    void aStaffTokenCannotUseStudentEndpointsAndAStudentTokenCannotUseStaffOnes() throws Exception {
        StaffFixtures staffFixtures = new StaffFixtures(mvc, jdbc, encoder);
        UUID center = staffFixtures.createCenter("center-a");
        UUID owner = staffFixtures.createStaff("owner@example.com", "NONE");
        staffFixtures.addMember(center, owner, "OWNER", "ACTIVE");
        Cookie staffCookie = staffFixtures.login("owner@example.com");
        StudentFixtures.Browser student = students.loginWithPhone(PHONE, null);

        // Cùng giá trị token, đặt vào cookie của bên kia.
        mvc.perform(get("/api/student/auth/me").cookie(new Cookie("moov_st", staffCookie.getValue()))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(new Cookie("moov_at", student.access().getValue())))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/moov-admin/centers").cookie(new Cookie("moov_at", student.access().getValue()))).andExpect(status().isUnauthorized());
        // Giáo viên vừa là phụ huynh: hai bộ cookie cùng tồn tại, mỗi khu dùng đúng của mình.
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(staffCookie, student.access())).andExpect(status().isOk());
        mvc.perform(get("/api/student/auth/me").cookie(staffCookie, student.access())).andExpect(status().isOk());
    }

    @Test
    void postsFromAnotherOriginAreRejectedAndEveryStudentPathNeedsALogin() throws Exception {
        mvc.perform(post("/api/student/auth/otp").header("Origin", "https://evil.example").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + PHONE + "\"}")).andExpect(status().isForbidden());
        for (String path : List.of("/api/student/devices", "/api/student/probe/learn", "/api/student/auth/me")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    // ── Tiện ích ──────────────────────────────────────────────────────────────

    private ResultActions requestOtp(String identifier) throws Exception {
        return mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("identifier", identifier))));
    }

    private ResultActions verify(String identifier, String code, UUID deviceUid) throws Exception {
        var request = post("/api/student/auth/otp/verify").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("identifier", identifier, "code", code)));
        if (deviceUid != null) {
            request.cookie(new Cookie("moov_dv", deviceUid.toString()));
        }
        return mvc.perform(request);
    }

    private ResultActions refresh(Cookie refreshCookie) throws Exception {
        return mvc.perform(post("/api/student/auth/refresh").header("Origin", ORIGIN).cookie(refreshCookie));
    }

    /** OTP email của lượt gần nhất, đọc từ hàng đợi email. */
    private String emailOtp(String email) {
        String stored = jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox WHERE to_email = ? ORDER BY created_at DESC LIMIT 1", String.class, email);
        return cipher.decrypt("email_outbox.payload.code", Base64.getDecoder().decode(stored.substring("enc:".length())));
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
