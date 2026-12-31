package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.student.StudentContacts;
import com.moovpark.moovapp.student.StudentMailAddresses;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đăng nhập cho bé không có email (Nhóm 19): đăng nhập bằng tên, quên và đổi mật khẩu, tạo tài khoản bằng mã thẻ, thêm email bố mẹ, phụ huynh và giáo viên quản lý. */
@SpringBootTest
@AutoConfigureMockMvc
class ChildLoginIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PARENT = "parent@example.com";
    private static final String PASSWORD = "274913";
    private static final String NEXT_PASSWORD = "850264";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    StudentContacts contacts;
    @Autowired
    StudentMailAddresses mail;
    @Autowired
    TransactionTemplate tx;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    StudentFixtures students;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    Cookie teacherA;
    UUID courseA;
    UUID courseB;

    /** Một trình duyệt của bé sau khi vào bằng tên. */
    record Kid(UUID id, Cookie access, Cookie refresh, Cookie device, JsonNode session) {
        Cookie[] cookies() {
            return new Cookie[]{access, device};
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("DELETE FROM otp_challenges");
        jdbc.update("DELETE FROM email_outbox");
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, outbox);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        jdbc.update("UPDATE centers SET credit_balance = 1000 WHERE id IN (?, ?)", centerA, centerB);
        courseA = course("a", ownerA, "Starters");
        courseB = course("b", ownerB, "Movers");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("DELETE FROM otp_challenges");
        jdbc.update("DELETE FROM email_outbox");
        setting("child_login.max_failures", 5);
        setting("child_login.max_failures_per_day", 15);
        setting("child_login.ip_failures_per_quarter_hour", 30);
        setting("child_login.signup_taken_per_ip_per_hour", 30);
        setting("child_login.center_resets_per_day", 3);
        setting("family.max_children", 5);
    }

    // ── Tạo tài khoản bằng mã thẻ ─────────────────────────────────────────────

    @Test
    void aChildCreatesAnAccountWithACardCodeAndIsSignedInWithoutAFamilySession() throws Exception {
        String code = codes("a", 1).getFirst();
        MvcResult result = register("a", code, "  Cao4827 ", PASSWORD, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.session.student.username").value("cao4827")).andExpect(jsonPath("$.session.student.contact").value("cao4827"))
                .andExpect(jsonPath("$.session.student.mustChangePassword").value(false)).andExpect(jsonPath("$.session.student.hasParentEmail").value(false))
                .andExpect(jsonPath("$.session.deviceRegistered").value(true)).andExpect(jsonPath("$.activated.courseTitle").value("Starters")).andReturn();
        Kid kid = kid(result, result.getResponse().getContentAsString(), "session");

        assertThat(result.getResponse().getCookie("moov_fs").getMaxAge()).as("không mở phiên gia đình").isZero();
        assertThat(count("family_sessions")).isZero();
        assertThat(jdbc.queryForObject("SELECT created_center_id FROM student_logins WHERE student_id = ?", UUID.class, kid.id())).isEqualTo(centerA);
        assertThat(jdbc.queryForObject("SELECT activated_by FROM activation_codes WHERE code = ?", UUID.class, code)).isEqualTo(kid.id());
        assertThat(new String(jdbc.queryForObject("SELECT username_enc FROM students WHERE id = ?", byte[].class, kid.id()), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("cao4827");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM student_logins WHERE student_id = ?", String.class, kid.id())).doesNotContain(PASSWORD).hasSize(64);
        me(kid).andExpect(status().isOk()).andExpect(jsonPath("$.student.username").value("cao4827"));
        // Trạng thái mới "không email, không SĐT": mọi nơi đọc liên hệ không được lỗi.
        assertThat(contacts.masked(centerA, List.of(kid.id()))).containsEntry(kid.id(), "cao4827");
        assertThat(contacts.masked(centerB, List.of(kid.id()))).containsEntry(kid.id(), "ca***27");
        assertThat(contacts.maskedEmails(List.of(kid.id()))).isEmpty();
        assertThat(mail.forEmail(List.of(kid.id()))).isEmpty();
        // Bé chưa có email bố mẹ thì không đặt được PIN, không lỗi 500.
        mvc.perform(get("/api/student/parent/status").cookie(kid.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.emailHint").isEmpty());
        assertThat(jdbc.queryForList("SELECT payload::text FROM audit_log", String.class)).noneMatch(p -> p.contains("cao4827") || p.contains(PASSWORD));
    }

    @Test
    void everyFailureLeavesNoStudentRowAndTheCodeStaysAvailable() throws Exception {
        register("a", codes("a", 1).getFirst(), "daco1234", PASSWORD, true).andExpect(status().isOk());
        String code = codes("a", 1).getFirst();
        String other = codes("b", 1).getFirst();
        long before = count("students");

        register("a", "ABCD2345EFGH6789", "moi12345", PASSWORD, true).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        register("a", other, "moi12345", PASSWORD, true).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        // Mã sai kèm tên đã có: chỉ nói về mã, không dò được tên.
        register("a", "ABCD2345EFGH6789", "daco1234", PASSWORD, true).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        jdbc.update("DELETE FROM rate_limits");
        register("a", code, "moi12345", PASSWORD, false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
        register("a", code, "daco1234", PASSWORD, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_TAKEN"))
                // Cookie phiên chỉ đặt sau khi commit: lỗi thì trình duyệt không nhận gì.
                .andExpect(result -> assertThat(result.getResponse().getCookies()).isEmpty());
        register("a", code, "DACO1234", PASSWORD, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        register("a", code, "moi12345", "123456", true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));
        register("a", code, "an", PASSWORD, true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("USERNAME_INVALID"));
        register("a", code, "a0901234567", PASSWORD, true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("USERNAME_INVALID"));

        String expired = codes("a", 1, "ISSUE").getFirst();
        jdbc.update("UPDATE code_batches SET expires_at = now() - interval '1 day' WHERE id = (SELECT batch_id FROM activation_codes WHERE code = ?)", expired);
        register("a", expired, "moi12345", PASSWORD, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_EXPIRED"));

        jdbc.update("UPDATE courses SET removed_at = now() WHERE id = ?", courseA);
        register("a", code, "moi12345", PASSWORD, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_NOT_AVAILABLE"));
        jdbc.update("UPDATE courses SET removed_at = NULL WHERE id = ?", courseA);
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        register("a", code, "moi12345", PASSWORD, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));

        assertThat(count("students")).isEqualTo(before);
        assertThat(count("student_logins")).isEqualTo(1);
        assertThat(codeStatus(code)).isEqualTo("AVAILABLE");
        assertThat(codeStatus(expired)).isEqualTo("AVAILABLE");
    }

    @Test
    void takenUsernamesAndWrongCodesAreCappedPerIp() throws Exception {
        register("a", codes("a", 1).getFirst(), "daco1234", PASSWORD, true).andExpect(status().isOk());
        String code = codes("a", 1).getFirst();
        setting("child_login.signup_taken_per_ip_per_hour", 3);
        jdbc.update("DELETE FROM rate_limits");
        for (int i = 0; i < 3; i++) {
            register("a", code, "daco1234", PASSWORD, true).andExpect(status().isConflict());
        }
        register("a", code, "chuaco99", PASSWORD, true).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertThat(codeStatus(code)).isEqualTo("AVAILABLE");

        jdbc.update("DELETE FROM rate_limits");
        for (int i = 0; i < 5; i++) {
            register("a", "ABCD2345EFGH678" + (i + 2), "chuaco99", PASSWORD, true).andExpect(status().isNotFound());
        }
        register("a", code, "chuaco99", PASSWORD, true).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("ACTIVATION_LOCKED"));
    }

    @Test
    void parallelRegistrationsWithTheSameCodeOrTheSameNameHaveExactlyOneWinner() throws Exception {
        String code = codes("a", 1).getFirst();
        List<Integer> sameCode = parallel(4, i -> () -> register("a", code, "song" + i + "111", PASSWORD, true).andReturn().getResponse().getStatus());
        assertThat(sameCode.stream().filter(s -> s == 200)).hasSize(1);
        assertThat(count("students")).isEqualTo(1);
        assertThat(count("student_logins")).isEqualTo(1);
        assertThat(count("enrollments")).isEqualTo(1);

        jdbc.update("DELETE FROM rate_limits");
        List<String> more = codes("a", 4);
        List<Integer> sameName = parallel(4, i -> () -> register("a", more.get(i), "trungten", PASSWORD, true).andReturn().getResponse().getStatus());
        assertThat(sameName.stream().filter(s -> s == 200)).hasSize(1);
        assertThat(sameName.stream().filter(s -> s == 409)).hasSize(3);
        assertThat(count("students")).isEqualTo(2);
        assertThat(more.stream().filter(c -> codeStatus(c).equals("AVAILABLE"))).hasSize(3);
    }

    // ── Đăng nhập ─────────────────────────────────────────────────────────────

    @Test
    void loginAnswersTheSameForAWrongPasswordAndAnUnknownNameAndNeverOpensAFamilySession() throws Exception {
        Kid kid = newKid("cao4827");
        StudentFixtures.Browser stranger = students.login("stranger@example.com", null);
        // Máy ở lớp còn phiên gia đình của nhà khác.
        MvcResult otherLogin = verifyOtpLogin("stranger@example.com", stranger.device());
        Cookie staleFamily = otherLogin.getResponse().getCookie("moov_fs");

        MvcResult ok = mvc.perform(anonymous(post("/api/student/auth/login"), Map.of("username", " CAO4827", "password", PASSWORD)).cookie(staleFamily))
                .andExpect(status().isOk()).andExpect(jsonPath("$.student.id").value(kid.id().toString())).andReturn();
        assertThat(ok.getResponse().getCookie("moov_st").getValue()).isNotBlank();
        assertThat(ok.getResponse().getCookie("moov_fs").getMaxAge()).isZero();
        assertThat(ok.getResponse().getCookie("moov_pm").getMaxAge()).isZero();
        mvc.perform(get("/api/student/auth/profiles").cookie(staleFamily)).andExpect(status().isUnauthorized());

        String wrong = login("cao4827", "111333").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"))
                .andReturn().getResponse().getContentAsString();
        String unknown = login("khongco1", "111333").andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(unknown)).isEqualTo(json.readTree(wrong));
        login("Không hợp lệ!", "111333").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"));

        jdbc.update("UPDATE students SET disabled_at = now() WHERE id = ?", kid.id());
        login("cao4827", "111333").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"));
        login("cao4827", PASSWORD).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void fiftyParallelGuessesNeverExceedTheCapForRealAndUnknownNamesAlike() throws Exception {
        Kid kid = newKid("cao4827");
        for (String name : List.of("cao4827", "khongco1")) {
            jdbc.update("DELETE FROM rate_limits");
            List<String> answers = parallel(50, i -> () -> code(login(name, "%06d".formatted(100_100 + i * 7))));
            assertThat(answers.stream().filter("LOGIN_INVALID"::equals)).as(name).hasSize(5);
            assertThat(answers.stream().filter("LOGIN_LOCKED"::equals)).as(name).hasSize(45);
            login(name, PASSWORD).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));
        }
        // Đặt mật khẩu mới làm bộ đếm cũ hết hiệu lực: khoá rồi đặt lại thì vào được ngay.
        jdbc.update("DELETE FROM rate_limits");
        for (int i = 0; i < 5; i++) {
            login("cao4827", "111333").andExpect(status().isBadRequest());
        }
        login("cao4827", PASSWORD).andExpect(status().isTooManyRequests());
        resetByTeacher(teacherA, "a", kid.id()).andExpect(status().isOk());
        String temporary = json.readTree(lastBody).get("password").asText();
        login("cao4827", temporary).andExpect(status().isOk());
    }

    @Test
    void theLockLastsTheFullLockTimeFromTheLastFailureAndSuccessGivesTheTryBack() throws Exception {
        newKid("cao4827");
        for (int i = 0; i < 8; i++) {
            login("cao4827", PASSWORD).andExpect(status().isOk());
        }
        for (int i = 0; i < 4; i++) {
            login("cao4827", "111333").andExpect(status().isBadRequest());
        }
        // Lần sai đầu đã 14 phút trước: lần sai thứ năm vẫn khoá đủ 15 phút.
        jdbc.update("UPDATE rate_limits SET window_start = window_start - interval '14 minutes' WHERE limit_key LIKE 'child-login-fail:%'");
        login("cao4827", "111333").andExpect(status().isBadRequest());
        jdbc.update("UPDATE rate_limits SET window_start = window_start - interval '2 minutes'");
        login("cao4827", PASSWORD).andExpect(status().isTooManyRequests());
        jdbc.update("UPDATE rate_limits SET window_start = window_start - interval '14 minutes'");
        login("cao4827", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void theDailyCapAsksForAResetAndTheIpCapStopsSprayingManyNames() throws Exception {
        newKid("cao4827");
        setting("child_login.max_failures", 20);
        setting("child_login.max_failures_per_day", 6);
        for (String name : List.of("cao4827", "khongco1")) {
            jdbc.update("DELETE FROM rate_limits");
            for (int i = 0; i < 6; i++) {
                login(name, "111333").andExpect(status().isBadRequest());
            }
            login(name, PASSWORD).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOGIN_RESET_REQUIRED"));
        }
        jdbc.update("DELETE FROM rate_limits");
        setting("child_login.ip_failures_per_quarter_hour", 5);
        for (int i = 0; i < 5; i++) {
            login("nguoila" + i, "111333").andExpect(status().isBadRequest());
        }
        login("cao4827", PASSWORD).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));
    }

    /** Cả lớp chung một router: trần theo IP chỉ đếm lượt sai (hay trùng tên) thật. Trần đặt thấp hơn hẳn số request cùng lúc. */
    @Test
    void aWholeClassSigningInThroughOneRouterNeverLocksEachOtherOut() throws Exception {
        List<String> codes = codes("a", 36);
        for (int i = 0; i < 35; i++) {
            jdbc.update("DELETE FROM rate_limits");
            register("a", codes.get(i), "hocsinh" + i, PASSWORD, true).andExpect(status().isOk());
        }
        jdbc.update("DELETE FROM rate_limits");
        setting("child_login.ip_failures_per_quarter_hour", 5);
        List<Integer> statuses = parallel(35, i -> () -> login("hocsinh" + i, PASSWORD).andReturn().getResponse().getStatus());
        assertThat(statuses).hasSize(35).containsOnly(200);
        assertThat(ipHits("child-login-fail:ip")).isZero();

        for (int i = 0; i < 5; i++) {
            login("nguoila" + i, "111333").andExpect(status().isBadRequest());
        }
        login("hocsinh0", PASSWORD).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));

        // Trần trùng tên cũng vậy: nhiều bé cùng tạo tài khoản với tên khác nhau không đụng trần.
        jdbc.update("DELETE FROM rate_limits");
        setting("child_login.signup_taken_per_ip_per_hour", 1);
        List<String> more = codes("a", 8);
        List<Integer> signups = parallel(8, i -> () -> register("a", more.get(i), "moivao" + i, PASSWORD, true).andReturn().getResponse().getStatus());
        assertThat(signups).containsOnly(200);
        assertThat(ipHits("child-username-taken:ip")).isZero();
    }

    // ── Đổi mật khẩu cùng lúc ─────────────────────────────────────────────────

    /**
     * Mật khẩu được so trước, ghi sau. Giữ khoá dòng học sinh như một lượt đặt lại đang chạy, cho ba request dùng mật khẩu cũ chạy tới đó, đổi mật khẩu rồi commit: cả ba phải bị từ chối.
     */
    @Test
    void aPasswordResetWhileARequestIsInFlightDefeatsTheOldPassword() throws Exception {
        Kid kid = newKid("cao4827");
        parentOtp(kid, PARENT).andExpect(status().isAccepted());
        String emailCode = parentCode(PARENT);
        long sessions = count("student_refresh_tokens");
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            List<Future<String>> answers = new ArrayList<>();
            tx.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM students WHERE id = ? FOR UPDATE", UUID.class, kid.id());
                answers.add(pool.submit(() -> code(login("cao4827", PASSWORD))));
                answers.add(pool.submit(() -> code(changePassword(kid, PASSWORD, NEXT_PASSWORD))));
                answers.add(pool.submit(() -> code(parentLink(kid, PARENT, emailCode, PASSWORD))));
                awaitBlocked(3);
                jdbc.update("UPDATE student_logins SET password_hash = repeat('0', 64), password_set_at = clock_timestamp() WHERE student_id = ?", kid.id());
            });
            for (Future<String> answer : answers) {
                assertThat(answer.get(20, TimeUnit.SECONDS)).isEqualTo("LOGIN_INVALID");
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("student_refresh_tokens")).isEqualTo(sessions);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM student_logins WHERE student_id = ?", String.class, kid.id())).isEqualTo("0".repeat(64));
        assertThat(jdbc.queryForObject("SELECT email_idx IS NULL AND family_id IS NULL FROM students WHERE id = ?", Boolean.class, kid.id())).isTrue();
    }

    /** Làm mới phiên phải khoá dòng students trước dòng token: ngược lại là khoá chéo với nơi đang thu hồi. */
    @Test
    void aRefreshWaitsForARevocationInsteadOfDeadlockingWithIt() throws Exception {
        Kid kid = newKid("cao4827");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            List<Future<Integer>> answer = new ArrayList<>();
            tx.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM students WHERE id = ? FOR UPDATE", UUID.class, kid.id());
                answer.add(pool.submit(() -> refresh(kid.refresh()).andReturn().getResponse().getStatus()));
                awaitBlocked(1);
                jdbc.update("UPDATE student_refresh_tokens SET revoked_at = now() WHERE student_id = ? AND revoked_at IS NULL", kid.id());
            });
            assertThat(answer.getFirst().get(20, TimeUnit.SECONDS)).isEqualTo(401);
        } finally {
            pool.shutdownNow();
        }
        assertThat(liveTokens(kid.id())).isZero();
    }

    @Test
    void aParentUnlockWaitsForARevocationInsteadOfDeadlockingWithIt() throws Exception {
        StudentFixtures.Browser parent = students.login(PARENT, null);
        unlockParent(parent, "2580");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            List<Future<Integer>> answer = new ArrayList<>();
            tx.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM students WHERE id = ? FOR UPDATE", UUID.class, parent.studentId());
                // Máy này đang có phiên phụ huynh: mở khoá lần nữa thay phiên cũ bằng phiên mới.
                answer.add(pool.submit(() -> mvc.perform(anonymous(post("/api/student/parent/unlock"), Map.of("pin", "2580")).cookie(parent.cookies()))
                        .andReturn().getResponse().getStatus()));
                awaitBlocked(1);
                jdbc.update("UPDATE parent_mode_sessions SET revoked_at = now() WHERE student_id = ? AND revoked_at IS NULL", parent.studentId());
            });
            assertThat(answer.getFirst().get(20, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void refreshingWhileTheTeacherResetsNeverFailsAndLeavesNoLiveSession() throws Exception {
        Kid kid = newKid("cao4827");
        setting("child_login.center_resets_per_day", 1000);
        String password = PASSWORD;
        int tabs = 6;
        ExecutorService pool = Executors.newFixedThreadPool(tabs + 1);
        try {
            for (int round = 0; round < 40; round++) {
                jdbc.update("DELETE FROM rate_limits");
                List<Cookie> sessions = new ArrayList<>();
                for (int tab = 0; tab < tabs; tab++) {
                    sessions.add(loggedIn("cao4827", password).refresh());
                }
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Integer>> refreshed = new ArrayList<>();
                for (int tab = 0; tab < tabs; tab++) {
                    // Rải thời điểm quanh lúc giáo viên đang giữ khoá.
                    int delay = tab * 7 + round % 7;
                    Cookie session = sessions.get(tab);
                    refreshed.add(pool.submit(() -> {
                        go.await();
                        Thread.sleep(delay);
                        return refresh(session).andReturn().getResponse().getStatus();
                    }));
                }
                Future<MvcResult> reset = pool.submit(() -> {
                    go.await();
                    return mvc.perform(post("/api/admin/students/" + kid.id() + "/login/reset").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA))
                            .andReturn();
                });
                go.countDown();
                for (Future<Integer> answer : refreshed) {
                    assertThat(answer.get(20, TimeUnit.SECONDS)).as("vòng " + round).isIn(204, 401);
                }
                assertThat(reset.get(20, TimeUnit.SECONDS).getResponse().getStatus()).as("vòng " + round).isEqualTo(200);
                assertThat(liveTokens(kid.id())).as("vòng " + round).isZero();
                password = json.readTree(reset.get().getResponse().getContentAsString()).get("password").asText();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** Hai tab: tab kia làm mới bằng token vừa bị thu hồi không được xoá cookie mới của tab vừa đổi. */
    @Test
    void anotherTabRefreshingAfterAPasswordChangeKeepsTheNewCookies() throws Exception {
        newKid("cao4827");
        Kid tab = loggedIn("cao4827", PASSWORD);
        MvcResult changed = changePassword(tab, PASSWORD, NEXT_PASSWORD).andExpect(status().isNoContent()).andReturn();
        keepsCookies(tab.refresh());
        refresh(changed.getResponse().getCookie("moov_sr")).andExpect(status().isNoContent());

        StudentFixtures.Browser parent = students.login(PARENT, null);
        Cookie pm = unlockParent(parent, "2580");
        String path = "/api/student/parent/family/children/" + parent.studentId() + "/login";
        parentMode(put(path), parent, pm, Map.of("username", "chunha12", "password", PASSWORD)).andExpect(status().isNoContent());
        keepsCookies(parent.refresh());
        Kid open = loggedIn("chunha12", PASSWORD);
        parentMode(delete(path), parent, pm, null).andExpect(status().isNoContent());
        keepsCookies(open.refresh());

        // Giáo viên đặt lại không cấp phiên mới: hết phiên thật, cookie bị xoá.
        Kid other = newKid("binh1234");
        resetByTeacher(teacherA, "a", other.id()).andExpect(status().isOk());
        refresh(other.refresh()).andExpect(status().isUnauthorized()).andExpect(cookie().maxAge("moov_sr", 0));
    }

    // ── Khoá hồ sơ ────────────────────────────────────────────────────────────

    @Test
    void lockingAChildProfileFreesItsUsername() throws Exception {
        StudentFixtures.Browser parent = students.login(PARENT, null);
        Cookie pm = unlockParent(parent, "2580");
        UUID bin = addChild(parent, pm, "Bin");
        UUID bo = addChild(parent, pm, "Bo");
        parentMode(put("/api/student/parent/family/children/" + bin + "/login"), parent, pm, Map.of("username", "bin12345", "password", PASSWORD)).andExpect(status().isNoContent());
        Kid kid = loggedIn("bin12345", PASSWORD);

        parentMode(delete("/api/student/parent/family/children/" + bin), parent, pm, null).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT username_idx IS NULL FROM students WHERE id = ?", Boolean.class, bin)).isTrue();
        assertThat(count("student_logins")).isZero();
        refresh(kid.refresh()).andExpect(status().isUnauthorized());
        login("bin12345", PASSWORD).andExpect(status().isBadRequest());
        parentMode(put("/api/student/parent/family/children/" + bin + "/login"), parent, pm, Map.of("username", "moiten12", "password", PASSWORD))
                .andExpect(status().isNotFound());
        parentMode(put("/api/student/parent/family/children/" + bo + "/login"), parent, pm, Map.of("username", "bin12345", "password", PASSWORD))
                .andExpect(status().isNoContent());
        login("bin12345", PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.student.id").value(bo.toString()));
    }

    @Test
    void changingThePasswordKillsOtherSessionsButKeepsThisOneAndSharesTheLoginCounter() throws Exception {
        newKid("cao4827");
        Kid here = loggedIn("cao4827", PASSWORD);
        Kid elsewhere = loggedIn("cao4827", PASSWORD);

        changePassword(here, "111333", NEXT_PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"));
        changePassword(here, PASSWORD, "121212").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));
        // Mật khẩu hiện tại sai thì không nói gì về chuyện trùng.
        changePassword(here, "111333", "111333").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"));
        changePassword(here, PASSWORD, PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_UNCHANGED"));
        MvcResult changed = changePassword(here, PASSWORD, NEXT_PASSWORD).andExpect(status().isNoContent()).andReturn();

        assertRevoked(elsewhere.refresh());
        assertRevoked(here.refresh());
        refresh(changed.getResponse().getCookie("moov_sr")).andExpect(status().isNoContent());
        login("cao4827", PASSWORD).andExpect(status().isBadRequest());
        login("cao4827", NEXT_PASSWORD).andExpect(status().isOk());

        jdbc.update("DELETE FROM rate_limits");
        for (int i = 0; i < 5; i++) {
            changePassword(here, "111333", PASSWORD).andExpect(status().isBadRequest());
        }
        login("cao4827", NEXT_PASSWORD).andExpect(status().isTooManyRequests());
    }

    // ── Quên mật khẩu ─────────────────────────────────────────────────────────

    @Test
    void forgotAnswersTheSameForEveryNameAndOnlyMailsAChildWithAParentEmail() throws Exception {
        newKid("khongmail1");
        Kid withMail = newKid("comail11");
        linkParent(withMail, PARENT);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");

        List<String> bodies = new ArrayList<>();
        List<String> wrongCodes = new ArrayList<>();
        for (String name : List.of("khongco1", "khongmail1", "comail11")) {
            bodies.add(forgot(name).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString());
            forgot(name).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_RESEND_TOO_SOON"));
        }
        assertThat(bodies).containsOnly(bodies.getFirst());
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox WHERE template = 'child-password-otp'", String.class)).containsExactly(PARENT);
        // Thư nói tài khoản nào, nhưng tên và mã không nằm bản rõ trong hàng đợi.
        assertThat(jdbc.queryForObject("SELECT payload::text FROM email_outbox WHERE template = 'child-password-otp'", String.class)).doesNotContain("comail11");
        assertThat(outbox.revealValue("username", payload("child-password-otp", PARENT, "username"))).isEqualTo("comail11");
        String real = childCode(PARENT);
        String wrong = real.equals("000000") ? "000001" : "000000";
        for (String name : List.of("khongco1", "khongmail1", "comail11")) {
            wrongCodes.add(reset(name, wrong, NEXT_PASSWORD).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
        }
        assertThat(wrongCodes).containsOnly(wrongCodes.getFirst());
        assertThat(json.readTree(wrongCodes.getFirst()).get("code").asText()).isEqualTo("OTP_INVALID");
        reset("chuagui1", wrong, NEXT_PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
    }

    @Test
    void theResetCodeBelongsToOneChildAndAWeakPasswordDoesNotBurnIt() throws Exception {
        Kid an = newKid("anh12345");
        Kid binh = newKid("binh1234");
        linkParent(an, PARENT);
        linkParent(binh, PARENT);
        Kid anElsewhere = loggedIn("anh12345", PASSWORD);
        jdbc.update("DELETE FROM rate_limits");
        forgot("anh12345").andExpect(status().isAccepted());
        String code = childCode(PARENT);

        reset("binh1234", code, NEXT_PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
        forgot("binh1234").andExpect(status().isAccepted());
        String codeBinh = childCode(PARENT);
        if (!codeBinh.equals(code)) {
            reset("binh1234", code, NEXT_PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_INVALID"));
        }
        reset("anh12345", code, "111111").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));
        for (int i = 0; i < 5; i++) {
            login("anh12345", "111333");
        }
        MvcResult done = reset("anh12345", code, NEXT_PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.student.id").value(an.id().toString())).andReturn();
        assertThat(done.getResponse().getCookie("moov_st").getValue()).isNotBlank();
        assertThat(done.getResponse().getCookie("moov_fs").getMaxAge()).isZero();
        assertRevoked(anElsewhere.refresh());
        refresh(done.getResponse().getCookie("moov_sr")).andExpect(status().isNoContent());
        login("anh12345", NEXT_PASSWORD).andExpect(status().isOk());
        login("binh1234", PASSWORD).andExpect(status().isOk());
    }

    // ── Thêm email bố mẹ ──────────────────────────────────────────────────────

    @Test
    void aNewParentEmailMakesAFamilyOwnedByTheChildAndTheParentLaterSignsInToThatProfile() throws Exception {
        Kid kid = newKid("cao4827");
        parentOtp(kid, PARENT).andExpect(status().isAccepted());
        String code = parentCode(PARENT);
        // Máy đang mở sẵn chưa đủ: phải biết mật khẩu, và sai mật khẩu không đốt mã.
        parentLink(kid, PARENT, code, "111333").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"));
        parentLink(kid, PARENT, code.equals("000000") ? "000001" : "000000", PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_INVALID"));
        parentLink(kid, PARENT, code, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.student.hasParentEmail").value(true))
                .andExpect(jsonPath("$.student.contact").value("p•••@example.com")).andExpect(jsonPath("$.student.username").value("cao4827"));
        assertThat(jdbc.queryForObject("SELECT email_idx IS NOT NULL AND family_id IS NOT NULL FROM students WHERE id = ?", Boolean.class, kid.id())).isTrue();
        assertThat(jdbc.queryForObject("SELECT owner_student_id FROM family_accounts", UUID.class)).isEqualTo(kid.id());
        parentOtp(kid, "khac@example.com").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PARENT_EMAIL_EXISTS"));

        StudentFixtures.Browser parent = students.login(PARENT, null);
        assertThat(parent.studentId()).isEqualTo(kid.id());
        assertThat(count("students")).as("không sinh hồ sơ trống").isEqualTo(1);
    }

    @Test
    void anExistingParentAccountTakesTheChildIntoItsFamily() throws Exception {
        StudentFixtures.Browser parent = students.login(PARENT, null);
        Kid kid = newKid("cao4827");
        linkParent(kid, PARENT);
        assertThat(jdbc.queryForObject("SELECT email_idx IS NULL AND family_id = (SELECT family_id FROM students WHERE id = ?) FROM students WHERE id = ?",
                Boolean.class, parent.studentId(), kid.id())).isTrue();
        MvcResult again = verifyOtpLogin(PARENT, parent.device());
        assertThat(json.readTree(again.getResponse().getContentAsString()).get("profiles")).hasSize(2);
        assertThat(count("students")).isEqualTo(2);
        // Thư của bé giờ tới email gia đình.
        assertThat(mail.forEmail(List.of(kid.id())).get(kid.id()).email()).isEqualTo(PARENT);
    }

    @Test
    void anEmailKnownOnlyToTheFamilyAccountStillFindsThatFamily() throws Exception {
        StudentFixtures.Browser parent = students.login(PARENT, null);
        jdbc.update("UPDATE students SET email_enc = NULL, email_idx = NULL WHERE id = ?", parent.studentId());
        Kid kid = newKid("cao4827");
        linkParent(kid, PARENT);
        assertThat(count("family_accounts")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT family_id = (SELECT family_id FROM students WHERE id = ?) FROM students WHERE id = ?", Boolean.class, parent.studentId(), kid.id())).isTrue();
    }

    @Test
    void theFamilyCapHoldsWhenTwoChildrenJoinAtOnce() throws Exception {
        students.login(PARENT, null);
        Kid an = newKid("anh12345");
        Kid binh = newKid("binh1234");
        setting("family.max_children", 2);
        List<String> codes = new ArrayList<>();
        for (Kid kid : List.of(an, binh)) {
            jdbc.update("DELETE FROM rate_limits");
            jdbc.update("DELETE FROM email_outbox");
            parentOtp(kid, PARENT).andExpect(status().isAccepted());
            codes.add(parentCode(PARENT));
        }
        List<Kid> kids = List.of(an, binh);
        List<String> answers = parallel(2, i -> () -> {
            MvcResult result = parentLink(kids.get(i), PARENT, codes.get(i), PASSWORD).andReturn();
            return result.getResponse().getStatus() == 200 ? "OK" : json.readTree(result.getResponse().getContentAsString()).get("code").asText();
        });
        assertThat(answers).containsExactlyInAnyOrder("OK", "FAMILY_FULL");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM students WHERE family_id IS NOT NULL", Long.class)).isEqualTo(2);
    }

    @Test
    void twoChildrenAddingTheSameNewEmailAtOnceEndUpInOneFamily() throws Exception {
        for (int round = 0; round < 3; round++) {
            String email = "me" + round + "@example.com";
            List<Kid> kids = List.of(newKid("anh1234" + round), newKid("binh123" + round));
            List<String> codes = new ArrayList<>();
            for (Kid kid : kids) {
                jdbc.update("DELETE FROM rate_limits");
                jdbc.update("DELETE FROM email_outbox");
                parentOtp(kid, email).andExpect(status().isAccepted());
                codes.add(parentCode(email));
            }
            List<Integer> statuses = parallel(2, i -> () -> parentLink(kids.get(i), email, codes.get(i), PASSWORD).andReturn().getResponse().getStatus());
            assertThat(statuses).containsOnly(200);
            assertThat(jdbc.queryForObject("SELECT count(DISTINCT family_id) FROM students WHERE id IN (?, ?)", Long.class, kids.get(0).id(), kids.get(1).id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM family_accounts", Long.class)).isEqualTo(round + 1L);
        }
    }

    // ── Phụ huynh quản lý ─────────────────────────────────────────────────────

    @Test
    void theParentSetsRenamesAndRemovesAChildsLogin() throws Exception {
        StudentFixtures.Browser parent = students.login(PARENT, null);
        Cookie pm = unlockParent(parent, "2580");
        UUID bin = UUID.fromString(json.readTree(parentMode(post("/api/student/parent/family/children"), parent, pm, Map.of("name", "Bin", "avatar", "fox"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").isEmpty()).andReturn().getResponse().getContentAsString()).get("id").asText());
        String path = "/api/student/parent/family/children/" + bin + "/login";

        mvc.perform(put(path).header("Origin", ORIGIN).cookie(parent.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"bin12345\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        parentMode(put(path), parent, pm, Map.of("username", "bin12345")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));
        parentMode(put(path), parent, pm, Map.of("username", "bin12345", "password", "456789")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));
        parentMode(put(path), parent, pm, Map.of("username", "1bin", "password", PASSWORD)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("USERNAME_INVALID"));
        parentMode(put(path), parent, pm, Map.of("username", "Bin12345", "password", PASSWORD)).andExpect(status().isNoContent());
        parentMode(get("/api/student/parent/family"), parent, pm, null).andExpect(jsonPath("$[1].username").value("bin12345")).andExpect(jsonPath("$[0].username").isEmpty());
        assertThat(jdbc.queryForObject("SELECT created_center_id FROM student_logins WHERE student_id = ?", UUID.class, bin)).isNull();

        Kid kid = loggedIn("bin12345", PASSWORD);
        parentMode(put(path), parent, pm, Map.of("username", "binmoi12", "password", "")).andExpect(status().isNoContent());
        Cookie rotated = refresh(kid.refresh()).andExpect(status().isNoContent()).andReturn().getResponse().getCookie("moov_sr");
        login("bin12345", PASSWORD).andExpect(status().isBadRequest());
        parentMode(put(path), parent, pm, Map.of("username", "binmoi12", "password", NEXT_PASSWORD)).andExpect(status().isNoContent());
        refresh(rotated).andExpect(status().isUnauthorized());
        Kid again = loggedIn("binmoi12", NEXT_PASSWORD);

        parentMode(put("/api/student/parent/family/children/" + parent.studentId() + "/login"), parent, pm, Map.of("username", "binmoi12", "password", PASSWORD))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        Kid stranger = newKid("nhakhac1");
        parentMode(put("/api/student/parent/family/children/" + stranger.id() + "/login"), parent, pm, Map.of("username", "cuatoi12", "password", PASSWORD))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        parentMode(delete("/api/student/parent/family/children/" + stranger.id() + "/login"), parent, pm, null).andExpect(status().isNotFound());

        parentMode(delete(path), parent, pm, null).andExpect(status().isNoContent());
        refresh(again.refresh()).andExpect(status().isUnauthorized());
        login("binmoi12", NEXT_PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"));
        assertThat(jdbc.queryForObject("SELECT username_idx IS NULL FROM students WHERE id = ?", Boolean.class, bin)).isTrue();
        parentMode(delete(path), parent, pm, null).andExpect(status().isNoContent());
    }

    @Test
    void theParentChangingTheOpenProfilesPasswordIsNotKickedOut() throws Exception {
        StudentFixtures.Browser parent = students.login(PARENT, null);
        Cookie pm = unlockParent(parent, "2580");
        String path = "/api/student/parent/family/children/" + parent.studentId() + "/login";
        MvcResult set = parentMode(put(path), parent, pm, Map.of("username", "chunha12", "password", PASSWORD)).andExpect(status().isNoContent()).andReturn();
        refresh(set.getResponse().getCookie("moov_sr")).andExpect(status().isNoContent());
        assertRevoked(parent.refresh());
        parentMode(get("/api/student/parent/family"), parent, pm, null).andExpect(status().isOk()).andExpect(jsonPath("$[0].username").value("chunha12"));

        MvcResult removed = parentMode(delete(path), parent, pm, null).andExpect(status().isNoContent()).andReturn();
        refresh(removed.getResponse().getCookie("moov_sr")).andExpect(status().isNoContent());
        parentMode(get("/api/student/parent/family"), parent, pm, null).andExpect(status().isOk());
    }

    // ── Giáo viên ─────────────────────────────────────────────────────────────

    @Test
    void theTeacherOfTheSignupCenterResetsThePasswordAndNobodyElseCan() throws Exception {
        Kid kid = newKid("cao4827");
        StudentFixtures.Browser emailStudent = students.login("hocsinh@example.com", null);
        activate("a", emailStudent.cookies(), codes("a", 1).getFirst()).andExpect(status().isOk());

        resetByTeacher(ownerB, "b", kid.id()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("STUDENT_NOT_FOUND"));
        activate("b", kid.cookies(), codes("b", 1).getFirst()).andExpect(status().isOk());
        resetByTeacher(ownerB, "b", kid.id()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOGIN_OTHER_CENTER"));
        resetByTeacher(teacherA, "a", emailStudent.studentId()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PARENT_EMAIL_EXISTS"));
        resetByTeacher(teacherA, "a", UUID.randomUUID()).andExpect(status().isNotFound());

        assertThat(canReset("a", teacherA)).containsEntry(kid.id().toString(), true).containsEntry(emailStudent.studentId().toString(), false);
        assertThat(canReset("b", ownerB)).containsEntry(kid.id().toString(), false);
        // Tên hiện nguyên chỉ ở trung tâm nơi bé tự tạo: danh sách, chi tiết khoá và danh sách mã của trung tâm khác chỉ thấy dạng che.
        assertThat(report("a", teacherA, "/api/admin/reports/students")).contains("cao4827");
        assertThat(report("b", ownerB, "/api/admin/reports/students")).contains("ca***27").doesNotContain("cao4827");
        assertThat(report("b", ownerB, "/api/admin/reports/students/" + kid.id() + "/courses/" + courseB)).contains("ca***27").doesNotContain("cao4827");
        UUID batchB = jdbc.queryForObject("SELECT batch_id FROM activation_codes WHERE activated_by = ? AND center_id = ?", UUID.class, kid.id(), centerB);
        assertThat(report("b", ownerB, "/api/admin/code-batches/" + batchB + "/codes")).contains("ca***27").doesNotContain("cao4827");

        resetByTeacher(teacherA, "a", kid.id()).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.username").value("cao4827"));
        String temporary = json.readTree(lastBody).get("password").asText();
        assertThat(temporary).matches("[0-9]{6}");
        refresh(kid.refresh()).andExpect(status().isUnauthorized());
        login("cao4827", PASSWORD).andExpect(status().isBadRequest());
        Kid back = loggedIn("cao4827", temporary);
        assertThat(back.session().at("/student/mustChangePassword").asBoolean()).isTrue();
        changePassword(back, temporary, temporary).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_UNCHANGED"));
        assertThat(jdbc.queryForObject("SELECT must_change FROM student_logins WHERE student_id = ?", Boolean.class, kid.id())).isTrue();
        changePassword(back, temporary, NEXT_PASSWORD).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT must_change FROM student_logins WHERE student_id = ?", Boolean.class, kid.id())).isFalse();
        assertThat(jdbc.queryForObject("SELECT created_center_id FROM student_logins WHERE student_id = ?", UUID.class, kid.id())).isEqualTo(centerA);

        assertThat(jdbc.queryForList("SELECT payload::text FROM audit_log WHERE action = 'student.login_reset'", String.class)).hasSize(1)
                .noneMatch(p -> p.contains("cao4827") || p.contains(temporary));

        setting("child_login.center_resets_per_day", 2);
        resetByTeacher(teacherA, "a", kid.id()).andExpect(status().isOk());
        resetByTeacher(teacherA, "a", kid.id()).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOGIN_RESET_TOO_OFTEN"));

        linkParentWith(kid.id(), "cao4827", json.readTree(successBody).get("password").asText());
        resetByTeacher(teacherA, "a", kid.id()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PARENT_EMAIL_EXISTS"));
        assertThat(canReset("a", teacherA)).containsEntry(kid.id().toString(), false);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private String lastBody;
    private String successBody;

    private Cookie member(UUID center, String email, String role) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(center, id, role, "ACTIVE");
        return staff.login(email);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private void setting(String key, int value) {
        jdbc.update("UPDATE platform_settings SET value = to_jsonb(CAST(? AS int)) WHERE key = ?", value, key);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private String codeStatus(String code) {
        return jdbc.queryForObject("SELECT status FROM activation_codes WHERE code = ?", String.class, code);
    }

    private UUID course(String suffix, Cookie by, String title) throws Exception {
        String body = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    private List<String> codes(String suffix, int quantity) throws Exception {
        return codes(suffix, quantity, "ACTIVATION");
    }

    private List<String> codes(String suffix, int quantity, String validityFrom) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("courseId", suffix.equals("a") ? courseA : courseB);
        request.put("quantity", quantity);
        request.put("durationMonths", 6);
        request.put("validityFrom", validityFrom);
        request.put("requestId", UUID.randomUUID());
        String body = mvc.perform(post("/api/admin/code-batches").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(suffix.equals("a") ? ownerA : ownerB)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return jdbc.queryForList("SELECT code FROM activation_codes WHERE batch_id = ? ORDER BY seq", String.class, UUID.fromString(json.readTree(body).get("id").asText()));
    }

    private MockHttpServletRequestBuilder anonymous(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return request.header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private ResultActions register(String suffix, String code, String username, String password, boolean accept) throws Exception {
        return mvc.perform(anonymous(post("/api/student/auth/register"), Map.of("code", code, "username", username, "password", password, "acceptTerms", accept))
                .header("X-Forwarded-Host", host(suffix)));
    }

    private Kid kid(MvcResult result, String body, String field) throws Exception {
        JsonNode node = json.readTree(body);
        JsonNode session = field == null ? node : node.get(field);
        return new Kid(UUID.fromString(session.at("/student/id").asText()), result.getResponse().getCookie("moov_st"), result.getResponse().getCookie("moov_sr"),
                result.getResponse().getCookie("moov_dv"), session);
    }

    private Kid newKid(String username) throws Exception {
        String code = codes("a", 1).getFirst();
        jdbc.update("DELETE FROM rate_limits");
        MvcResult result = register("a", code, username, PASSWORD, true).andExpect(status().isOk()).andReturn();
        return kid(result, result.getResponse().getContentAsString(), "session");
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(anonymous(post("/api/student/auth/login"), Map.of("username", username, "password", password)));
    }

    private Kid loggedIn(String username, String password) throws Exception {
        MvcResult result = login(username, password).andExpect(status().isOk()).andReturn();
        return kid(result, result.getResponse().getContentAsString(), null);
    }

    private String code(ResultActions actions) throws Exception {
        JsonNode code = json.readTree(actions.andReturn().getResponse().getContentAsString()).get("code");
        return code == null ? "OK" : code.asText();
    }

    private ResultActions me(Kid kid) throws Exception {
        return mvc.perform(get("/api/student/auth/me").cookie(kid.cookies()));
    }

    private ResultActions refresh(Cookie refresh) throws Exception {
        return mvc.perform(post("/api/student/auth/refresh").header("Origin", ORIGIN).cookie(refresh));
    }

    private ResultActions changePassword(Kid kid, String current, String next) throws Exception {
        return mvc.perform(anonymous(post("/api/student/password"), Map.of("currentPassword", current, "password", next)).cookie(kid.cookies()));
    }

    private ResultActions forgot(String username) throws Exception {
        return mvc.perform(anonymous(post("/api/student/auth/password/forgot"), Map.of("username", username)));
    }

    private ResultActions reset(String username, String code, String password) throws Exception {
        return mvc.perform(anonymous(post("/api/student/auth/password/reset"), Map.of("username", username, "code", code, "password", password)));
    }

    private String payload(String template, String email, String field) {
        return jdbc.queryForObject("SELECT payload->>'" + field + "' FROM email_outbox WHERE template = ? AND to_email = ? ORDER BY created_at DESC LIMIT 1",
                String.class, template, email);
    }

    private String childCode(String email) {
        return outbox.revealValue("code", payload("child-password-otp", email, "code"));
    }

    private String parentCode(String email) {
        return outbox.revealValue("code", payload("parent-email-otp", email, "code"));
    }

    private ResultActions parentOtp(Kid kid, String email) throws Exception {
        return mvc.perform(anonymous(post("/api/student/parent-email/otp"), Map.of("email", email)).cookie(kid.cookies()));
    }

    private ResultActions parentLink(Kid kid, String email, String code, String password) throws Exception {
        return mvc.perform(anonymous(post("/api/student/parent-email"), Map.of("email", email, "code", code, "password", password)).cookie(kid.cookies()));
    }

    private void linkParent(Kid kid, String email) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        parentOtp(kid, email).andExpect(status().isAccepted());
        parentLink(kid, email, parentCode(email), PASSWORD).andExpect(status().isOk());
    }

    private void linkParentWith(UUID studentId, String username, String password) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        Kid kid = loggedIn(username, password);
        parentOtp(kid, PARENT).andExpect(status().isAccepted());
        parentLink(kid, PARENT, parentCode(PARENT), password).andExpect(status().isOk());
    }

    private MvcResult verifyOtpLogin(String email, Cookie device) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        mvc.perform(anonymous(post("/api/student/auth/otp"), Map.of("identifier", email))).andExpect(status().isAccepted());
        return mvc.perform(anonymous(post("/api/student/auth/otp/verify"), Map.of("identifier", email, "code", students.lastOtp(email))).cookie(device))
                .andExpect(status().isOk()).andReturn();
    }

    private Cookie unlockParent(StudentFixtures.Browser parent, String pin) throws Exception {
        mvc.perform(post("/api/student/parent/pin/otp").header("Origin", ORIGIN).cookie(parent.cookies())).andExpect(status().isAccepted());
        String code = outbox.revealValue("code", payload("parent-pin-otp", PARENT, "code"));
        mvc.perform(anonymous(post("/api/student/parent/pin"), Map.of("code", code, "pin", pin)).cookie(parent.cookies())).andExpect(status().isNoContent());
        return mvc.perform(anonymous(post("/api/student/parent/unlock"), Map.of("pin", pin)).cookie(parent.cookies()))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("moov_pm");
    }

    private ResultActions parentMode(MockHttpServletRequestBuilder request, StudentFixtures.Browser parent, Cookie pm, Object body) throws Exception {
        request.header("Origin", ORIGIN).cookie(parent.access(), parent.device(), pm);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private ResultActions activate(String suffix, Cookie[] cookies, String code) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        return mvc.perform(anonymous(post("/api/student/activate"), Map.of("code", code, "acceptTerms", true)).header("X-Forwarded-Host", host(suffix)).cookie(cookies));
    }

    private ResultActions resetByTeacher(Cookie by, String suffix, UUID studentId) throws Exception {
        ResultActions actions = mvc.perform(post("/api/admin/students/" + studentId + "/login/reset").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
        lastBody = actions.andReturn().getResponse().getContentAsString();
        if (actions.andReturn().getResponse().getStatus() == 200) {
            successBody = lastBody;
        }
        return actions;
    }

    /** Id học sinh ra {@code canResetLogin} ở danh sách của trung tâm. */
    private Map<String, Boolean> canReset(String suffix, Cookie by) throws Exception {
        String body = mvc.perform(get("/api/admin/reports/students").header("X-Forwarded-Host", host(suffix)).cookie(by))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<String, Boolean> out = new HashMap<>();
        for (JsonNode row : json.readTree(body).get("items")) {
            out.put(row.get("studentId").asText(), row.get("canResetLogin").asBoolean());
        }
        return out;
    }

    private String report(String suffix, Cookie by, String path) throws Exception {
        return mvc.perform(get(path).header("X-Forwarded-Host", host(suffix)).cookie(by)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private long ipHits(String prefix) {
        return jdbc.queryForObject("SELECT COALESCE(sum(hits), 0) FROM rate_limits WHERE limit_key LIKE ?", Long.class, prefix + "%");
    }

    private long liveTokens(UUID studentId) {
        return jdbc.queryForObject("SELECT count(*) FROM student_refresh_tokens WHERE student_id = ? AND revoked_at IS NULL", Long.class, studentId);
    }

    /** Token đã bị thu hồi: qua thời gian ân hạn của hai tab thì làm mới nhận 401. */
    private void assertRevoked(Cookie refresh) throws Exception {
        jdbc.update("UPDATE student_refresh_tokens SET revoked_at = revoked_at - interval '1 minute' WHERE token_hash = ?", TokenCodec.hash(refresh.getValue()));
        refresh(refresh).andExpect(status().isUnauthorized());
    }

    /** 204 mà không đặt cũng không xoá cookie nào. */
    private void keepsCookies(Cookie refresh) throws Exception {
        refresh(refresh).andExpect(status().isNoContent()).andExpect(result -> assertThat(result.getResponse().getCookies()).isEmpty());
    }

    /** Đợi đủ số request đang đứng chờ khoá trong DB. */
    private void awaitBlocked(int requests) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        // Đọc qua kết nối khác: trong transaction, pg_stat_activity là ảnh chụp ở lần đọc đầu.
        ExecutorService reader = Executors.newSingleThreadExecutor();
        try {
            while (reader.submit(() -> jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Integer.class)).get() < requests) {
                assertThat(System.nanoTime()).as("request không tới chỗ chờ khoá").isLessThan(deadline);
                Thread.sleep(20);
            }
        } catch (InterruptedException | ExecutionException e) {
            throw new IllegalStateException(e);
        } finally {
            reader.shutdown();
        }
    }

    private UUID addChild(StudentFixtures.Browser parent, Cookie pm, String name) throws Exception {
        return UUID.fromString(json.readTree(parentMode(post("/api/student/parent/family/children"), parent, pm, Map.of("name", name, "avatar", "fox"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
    }

    private interface Task<T> {
        Callable<T> at(int index);
    }

    private <T> List<T> parallel(int count, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Callable<T> call = task.at(i);
            futures.add(pool.submit(() -> {
                go.await();
                return call.call();
            }));
        }
        go.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get());
        }
        pool.shutdown();
        return results;
    }
}
