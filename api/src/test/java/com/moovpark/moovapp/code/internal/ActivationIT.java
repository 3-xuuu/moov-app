package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.CourseTranslations;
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
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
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

/**
 * Học sinh kích hoạt mã (Câu 6–11, plan mục 4.7; case bắt buộc ở mục 7.1): kích hoạt song song chỉ một bên thắng, mã của
 * trung tâm B không kích hoạt được ở A, sai quá 5 lần bị khoá, gia hạn không mất ngày, tick đồng ý Điều khoản.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ActivationIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    StudentFixtures students;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    UUID courseA;
    UUID courseB;
    StudentFixtures.Browser mai;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, outbox);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerA = owner(centerA, "owner-a@example.com");
        ownerB = owner(centerB, "owner-b@example.com");
        jdbc.update("UPDATE centers SET credit_balance = 1000 WHERE id IN (?, ?)", centerA, centerB);
        courseA = createCourse("a", ownerA, "Cambridge Starters");
        courseB = createCourse("b", ownerB, "STEAM 1");
        mai = students.login("student1@example.com", null);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Kích hoạt ─────────────────────────────────────────────────────────────

    @Test
    void activatingACodeGrantsTheCourseForTheBatchDurationAndRecordsConsent() throws Exception {
        String code = batch("a", ownerA, courseA, 3, 12, "ACTIVATION").getFirst();
        int creditBefore = balance(centerA);

        // Học sinh gõ chữ thường, có gạch, có khoảng trắng.
        activate("a", mai, " " + display(code).toLowerCase() + " ", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.courseTitle").value("Cambridge Starters")).andExpect(jsonPath("$.centerName").value("Center center-a"))
                .andExpect(jsonPath("$.renewed").value(false));

        assertThat(jdbc.queryForMap("SELECT status, activated_by, activated_at IS NOT NULL AS has_time FROM activation_codes WHERE code = ?", code))
                .containsEntry("status", "ACTIVATED").containsEntry("activated_by", mai.studentId()).containsEntry("has_time", true);
        Map<String, Object> enrollment = jdbc.queryForMap("SELECT student_id, center_id, course_id, access_start, access_end FROM enrollments");
        assertThat(enrollment).containsEntry("student_id", mai.studentId()).containsEntry("center_id", centerA).containsEntry("course_id", courseA);
        assertThat(instant(enrollment.get("access_end"))).isBetween(Instant.now().plus(Duration.ofDays(364)), Instant.now().plus(Duration.ofDays(367)));
        assertThat(jdbc.queryForMap("SELECT terms_version FROM student_center_profiles WHERE student_id = ? AND center_id = ?", mai.studentId(), centerA))
                .containsEntry("terms_version", "draft-1");
        assertThat(jdbc.queryForMap("SELECT actor_type, actor_id, center_id, payload->>'renewed' AS renewed FROM audit_log WHERE action = 'code.activate'"))
                .containsEntry("actor_type", "STUDENT").containsEntry("actor_id", mai.studentId()).containsEntry("center_id", centerA).containsEntry("renewed", "false");
        assertThat(balance(centerA)).as("kích hoạt không đụng credit").isEqualTo(creditBefore);
        getAs("a", mai, "/api/student/enrollments").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].courseTitle").value("Cambridge Starters"))
                .andExpect(jsonPath("$[0].expired").value(false));
    }

    @Test
    void theFirstActivationAtACenterNeedsTheTermsTickAndAfterThatNot() throws Exception {
        List<String> codes = batch("a", ownerA, courseA, 2, 6, "ACTIVATION");
        getAs("a", mai, "/api/student/activation").andExpect(status().isOk())
                .andExpect(jsonPath("$.termsVersion").value("draft-1")).andExpect(jsonPath("$.termsAccepted").value(false));

        activate("a", mai, codes.get(0), false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
        assertThat(codeStatus(codes.get(0))).as("chưa tick thì mã chưa bị chiếm").isEqualTo("AVAILABLE");
        assertThat(count("student_center_profiles")).isZero();

        activate("a", mai, codes.get(0), true).andExpect(status().isOk());
        getAs("a", mai, "/api/student/activation").andExpect(jsonPath("$.termsAccepted").value(true));
        // Khoá sắp hết hạn nên cần xác nhận gia hạn (xem test gia hạn); ô tick Điều khoản thì không cần nữa.
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '3 days'");
        activate("a", mai, codes.get(1), false, true, null).andExpect(status().isOk());

        // Điều khoản đổi phiên bản thì phải tick lại.
        jdbc.update("UPDATE student_center_profiles SET terms_version = 'older'");
        getAs("a", mai, "/api/student/activation").andExpect(jsonPath("$.termsAccepted").value(false));
    }

    @Test
    void consentAtOneCenterDoesNotCoverAnother() throws Exception {
        String codeA = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
        String codeB = batch("b", ownerB, courseB, 1, 12, "ACTIVATION").getFirst();
        activate("a", mai, codeA, true).andExpect(status().isOk());

        activate("b", mai, codeB, false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
        activate("b", mai, codeB, true).andExpect(status().isOk());

        assertThat(count("student_center_profiles")).isEqualTo(2);
        // Một tài khoản, hai trung tâm, danh sách khoá tách riêng (Câu 19).
        getAs("a", mai, "/api/student/enrollments").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].courseTitle").value("Cambridge Starters"));
        getAs("b", mai, "/api/student/enrollments").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].courseTitle").value("STEAM 1"));
    }

    @Test
    void aCodeFromAnotherCenterIsIndistinguishableFromANonexistentOne() throws Exception {
        String codeB = batch("b", ownerB, courseB, 1, 12, "ACTIVATION").getFirst();

        ResultActions other = activate("a", mai, codeB, true).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        String otherBody = other.andReturn().getResponse().getContentAsString();
        String unknownBody = activate("a", mai, "ABCD-2345-EFGH-6789", true).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();

        assertThat(json.readTree(otherBody).get("detail")).isEqualTo(json.readTree(unknownBody).get("detail"));
        assertThat(codeStatus(codeB)).isEqualTo("AVAILABLE");
        assertThat(count("enrollments")).isZero();
    }

    @Test
    void malformedCodesAreInvalidNotServerErrors() throws Exception {
        for (String bad : List.of("1234", "ABCD-2345-EFGH-678I", "ABCD-2345-EFGH-6789-XXXX", "0000000000000000", "'; DROP TABLE courses;--", "ĐÂY-LÀ-MÃ-SAI")) {
            jdbc.update("DELETE FROM rate_limits");
            activate("a", mai, bad, true).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        }
        activate("a", mai, " ", true).andExpect(status().isBadRequest());
    }

    // ── Trạng thái của mã ─────────────────────────────────────────────────────

    @Test
    void usedCancelledAndExpiredCodesAreRefusedWithAReason() throws Exception {
        List<String> codes = batch("a", ownerA, courseA, 2, 12, "ACTIVATION");
        activate("a", mai, codes.get(0), true).andExpect(status().isOk());
        StudentFixtures.Browser other = students.login("student2@example.com", null);

        activate("a", other, codes.get(0), true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_ALREADY_USED"));

        cancel("a", ownerA, codes.get(1)).andExpect(status().isOk());
        jdbc.update("DELETE FROM rate_limits");
        activate("a", other, codes.get(1), true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_CANCELLED"));

        String expiring = batch("a", ownerA, courseA, 1, 3, "ISSUE").getFirst();
        jdbc.update("UPDATE code_batches SET expires_at = now() - interval '1 day' WHERE id = (SELECT batch_id FROM activation_codes WHERE code = ?)", expiring);
        jdbc.update("DELETE FROM rate_limits");
        activate("a", other, expiring, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_EXPIRED"));
        assertThat(codeStatus(expiring)).isEqualTo("AVAILABLE");
        assertThat(count("enrollments")).isEqualTo(1);
    }

    @Test
    void aBatchCountedFromIssueDateGrantsAccessUntilTheBatchEndsNotLonger() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 3, "ISSUE").getFirst();
        Instant fixedEnd = Instant.now().plus(Duration.ofDays(20));
        jdbc.update("UPDATE code_batches SET expires_at = ? WHERE id = (SELECT batch_id FROM activation_codes WHERE code = ?)", java.sql.Timestamp.from(fixedEnd), code);

        activate("a", mai, code, true).andExpect(status().isOk());

        assertThat(instant(jdbc.queryForObject("SELECT access_end FROM enrollments", Object.class))).isCloseTo(fixedEnd, org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.SECONDS));
    }

    @Test
    void aCodeForACourseRemovedForModerationStaysAvailableAndGrantsNothing() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
        jdbc.update("UPDATE courses SET removed_at = now() WHERE id = ?", courseA);

        activate("a", mai, code, true).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_NOT_AVAILABLE"));

        assertThat(codeStatus(code)).isEqualTo("AVAILABLE");
        assertThat(count("enrollments")).isZero();
        assertThat(count("student_center_profiles")).isZero();
    }

    @Test
    void aSuspendedOrClosedCenterDoesNotGrantNewAccess() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();

        for (String state : List.of("SUSPENDED", "CLOSED")) {
            jdbc.update("UPDATE centers SET status = ? WHERE id = ?", state, centerA);
            activate("a", mai, code, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
        }
        assertThat(codeStatus(code)).isEqualTo("AVAILABLE");
        // Lỗi trạng thái trung tâm không phải đoán mã nên không tính vào 5 lần sai.
        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        activate("a", mai, code, true).andExpect(status().isOk());
    }

    // ── Gia hạn ───────────────────────────────────────────────────────────────

    @Test
    void aSecondCodeForACourseWithPlentyOfTimeLeftIsRefusedAndStaysUnused() throws Exception {
        List<String> codes = batch("a", ownerA, courseA, 2, 6, "ACTIVATION");
        activate("a", mai, codes.get(0), true).andExpect(status().isOk());
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '8 days'");
        Instant end = instant(jdbc.queryForObject("SELECT access_end FROM enrollments", Object.class));

        // Hơn 5 lượt: không phải đoán mã nên không khoá em. Gửi confirmRenew (web cũ) cũng không dùng được mã.
        for (int i = 0; i < 6; i++) {
            activate("a", mai, codes.get(1), false, i % 2 == 1, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"))
                    .andExpect(jsonPath("$.details.courseTitle").isNotEmpty()).andExpect(jsonPath("$.details.currentEnd").value(end.toString()))
                    .andExpect(jsonPath("$.details.renewFrom").value(end.minus(Duration.ofDays(7)).toString()));
        }
        assertThat(codeStatus(codes.get(1))).isEqualTo("AVAILABLE");
        assertThat(instant(jdbc.queryForObject("SELECT access_end FROM enrollments", Object.class))).isEqualTo(end);

        // Mã còn nguyên: em khác dùng được.
        activate("a", students.login("student2@example.com", null), codes.get(1), true).andExpect(status().isOk());
    }

    @Test
    void twoCodesForTheSameCourseEnteredAtOnceUseOnlyOneCode() throws Exception {
        List<String> codes = new ArrayList<>(batch("a", ownerA, courseA, 4, 6, "ACTIVATION"));

        List<Integer> statuses = inParallel(4, () -> {
            String code;
            synchronized (codes) {
                code = codes.removeFirst();
            }
            return activate("a", mai, code, true).andReturn().getResponse().getStatus();
        });

        assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activation_codes WHERE status = 'AVAILABLE'", Long.class)).isEqualTo(3);
    }

    @Test
    void aSecondCodeForACourseAboutToExpireAsksForConfirmationAndOnlyThenRenews() throws Exception {
        List<String> codes = batch("a", ownerA, courseA, 2, 6, "ACTIVATION");
        activate("a", mai, codes.get(0), true).andExpect(status().isOk());
        // Trong cửa sổ gia hạn (thư nhắc 7 ngày đã gửi).
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '6 days'");
        UUID enrollmentId = jdbc.queryForObject("SELECT id FROM enrollments", UUID.class);
        Instant firstEnd = instant(jdbc.queryForObject("SELECT access_end FROM enrollments", Object.class));

        // Chưa xác nhận: từ chối kèm hạn hiện tại và hạn mới, mã CHƯA bị dùng, quyền học không đổi, không tính vào 5 lần sai.
        activate("a", mai, codes.get(1), false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_ACTIVE"))
                .andExpect(jsonPath("$.details.courseTitle").isNotEmpty()).andExpect(jsonPath("$.details.currentEnd").isNotEmpty())
                .andExpect(jsonPath("$.details.newEnd").isNotEmpty()).andExpect(jsonPath("$.details.months").value(6));
        assertThat(jdbc.queryForObject("SELECT status FROM activation_codes WHERE code = ?", String.class, codes.get(1).replace("-", ""))).isEqualTo("AVAILABLE");
        assertThat(instant(jdbc.queryForObject("SELECT access_end FROM enrollments", Object.class))).isEqualTo(firstEnd);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'code.activate'", Long.class)).isEqualTo(1);
        for (int i = 0; i < 6; i++) {
            activate("a", mai, codes.get(1), false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_ACTIVE"));
        }

        // Xác nhận: gia hạn, giữ đúng dòng (tiến độ gắn với dòng này).
        activate("a", mai, codes.get(1), false, true, null).andExpect(status().isOk()).andExpect(jsonPath("$.renewed").value(true));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM enrollments", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT id FROM enrollments", UUID.class)).as("tiến độ gắn với dòng này nên không được tạo dòng mới").isEqualTo(enrollmentId);
        Instant secondEnd = instant(jdbc.queryForObject("SELECT access_end FROM enrollments", Object.class));
        // 6 tháng thêm vào phần còn lại: không mất ngày nào (khoảng 181–184 ngày).
        assertThat(Duration.between(firstEnd, secondEnd)).isBetween(Duration.ofDays(180), Duration.ofDays(185));
    }

    @Test
    void renewingAfterExpiryCountsFromNowNotFromTheOldEnd() throws Exception {
        List<String> codes = batch("a", ownerA, courseA, 2, 3, "ACTIVATION");
        activate("a", mai, codes.get(0), true).andExpect(status().isOk());
        jdbc.update("UPDATE enrollments SET access_start = now() - interval '200 days', access_end = now() - interval '100 days'");
        getAs("a", mai, "/api/student/enrollments").andExpect(jsonPath("$[0].expired").value(true));

        activate("a", mai, codes.get(1), false).andExpect(status().isOk());

        assertThat(instant(jdbc.queryForObject("SELECT access_end FROM enrollments", Object.class)))
                .isBetween(Instant.now().plus(Duration.ofDays(88)), Instant.now().plus(Duration.ofDays(93)));
        getAs("a", mai, "/api/student/enrollments").andExpect(jsonPath("$[0].expired").value(false));
    }

    // ── Tranh chấp ────────────────────────────────────────────────────────────

    @Test
    void whenManyStudentsActivateTheSameCodeAtOnceExactlyOneWins() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
        List<StudentFixtures.Browser> kids = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            kids.add(students.login("kid" + i + "@example.com", null));
        }
        List<Integer> index = new ArrayList<>(List.of(0, 1, 2, 3));

        List<Integer> statuses = inParallel(4, () -> {
            int who;
            synchronized (index) {
                who = index.removeFirst();
            }
            return activate("a", kids.get(who), code, true).andReturn().getResponse().getStatus();
        });

        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(3);
        assertThat(count("enrollments")).isEqualTo(1);
        assertThat(codeStatus(code)).isEqualTo("ACTIVATED");
        // Người thua không để lại đồng ý Điều khoản hay enrollment: transaction của họ rollback.
        assertThat(count("student_center_profiles")).isEqualTo(1);
    }

    @Test
    void cancellingAndActivatingTheSameCodeAtOnceNeverBothSucceed() throws Exception {
        for (int round = 0; round < 5; round++) {
            String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
            jdbc.update("DELETE FROM rate_limits");
            int creditAfterIssue = balance(centerA);
            List<Integer> turn = new ArrayList<>(List.of(0, 1));

            List<Integer> statuses = inParallel(2, () -> {
                int who;
                synchronized (turn) {
                    who = turn.removeFirst();
                }
                return (who == 0 ? activate("a", mai, code, true) : cancel("a", ownerA, code)).andReturn().getResponse().getStatus();
            });

            String finalStatus = codeStatus(code);
            if (finalStatus.equals("ACTIVATED")) {
                assertThat(statuses).containsExactlyInAnyOrder(200, 409);
                assertThat(balance(centerA)).as("kích hoạt thắng: không hoàn credit").isEqualTo(creditAfterIssue);
            } else {
                assertThat(finalStatus).isEqualTo("CANCELLED");
                assertThat(statuses).containsExactlyInAnyOrder(200, 409);
                assertThat(balance(centerA)).as("huỷ thắng: hoàn đúng 1 credit").isEqualTo(creditAfterIssue + 1);
            }
        }
    }

    // ── Giới hạn thử sai ──────────────────────────────────────────────────────

    @Test
    void fiveWrongCodesLockActivationEvenForTheRightCode() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();

        for (int i = 0; i < 5; i++) {
            activate("a", mai, "ABCD-2345-EFGH-67" + (80 + i), true).andExpect(status().isNotFound());
        }
        activate("a", mai, code, true).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("ACTIVATION_LOCKED"));
        assertThat(codeStatus(code)).isEqualTo("AVAILABLE");

        // Hết 15 phút thì thử lại được.
        jdbc.update("UPDATE rate_limits SET window_start = now() - interval '16 minutes'");
        activate("a", mai, code, true).andExpect(status().isOk());
    }

    @Test
    void aBurstOfWrongGuessesFromOneStudentOnlyGetsFiveTries() throws Exception {
        List<Integer> statuses = inParallel(20, () -> activate("a", mai, "ABCD-2345-EFGH-6799", true).andReturn().getResponse().getStatus());

        // Trước đây hỏi "đã quá chưa" rồi mới đếm sau khi sai: cả 20 request cùng qua cửa. Nay giữ chỗ nguyên tử.
        assertThat(statuses).filteredOn(s -> s == 404).hasSize(5);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(15);
    }

    @Test
    void rightCodesDoNotUseUpTheStudentsTries() throws Exception {
        for (int i = 0; i < 6; i++) {
            String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
            // Từ mã thứ hai là gia hạn cùng khoá (cần xác nhận); mã đúng không tính vào 5 lần sai.
            activate("a", mai, code, true, i > 0, null).andExpect(status().isOk());
            jdbc.update("UPDATE enrollments SET access_end = now() + interval '3 days'");
        }
    }

    @Test
    void theFailureCountIsPerStudentAndAlsoPerIp() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
        StudentFixtures.Browser other = students.login("student2@example.com", null);
        for (int i = 0; i < 5; i++) {
            activate("a", mai, "ABCD-2345-EFGH-67" + (80 + i), true).andExpect(status().isNotFound());
        }

        // Mai bị khoá, nhưng một học sinh khác ở IP khác vẫn kích hoạt được.
        activate("a", mai, code, true).andExpect(status().isTooManyRequests());
        activate("a", other, code, true, "203.0.113.9").andExpect(status().isOk());

        // Cùng IP với kẻ đoán mã thì bị khoá theo IP dù là học sinh khác.
        jdbc.update("DELETE FROM rate_limits");
        String second = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
        for (int i = 0; i < 5; i++) {
            activate("a", mai, "ABCD-2345-EFGH-67" + (80 + i), true, "198.51.100.7").andExpect(status().isNotFound());
        }
        activate("a", other, second, true, "198.51.100.7").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("ACTIVATION_LOCKED"));
    }

    // ── Đăng nhập và host ─────────────────────────────────────────────────────

    @Test
    void activationNeedsALoginAndACenterHost() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();

        mvc.perform(post("/api/student/activate").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"acceptTerms\":true}")).andExpect(status().isUnauthorized());
        // Host của trang Moov không phải trung tâm nào.
        mvc.perform(post("/api/student/activate").header("X-Forwarded-Host", "app.moovpark.com").header("Origin", ORIGIN).cookie(mai.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\",\"acceptTerms\":true}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        assertThat(codeStatus(code)).isEqualTo("AVAILABLE");
    }

    // ── Tra Pass Code ở trang chủ app.moovpark.com ───────────────────────────

    @Test
    void lookupFromThePlatformHomeFindsTheCodesCenterWithoutTellingItsStatus() throws Exception {
        String codeA = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
        String codeB = batch("b", ownerB, courseB, 1, 12, "ACTIVATION").getFirst();

        // Gõ như ô kích hoạt: chữ thường, có gạch, có khoảng trắng.
        lookup(" " + display(codeA).toLowerCase() + " ", null).andExpect(status().isOk()).andExpect(jsonPath("$.slug").value("center-a"));
        lookup(codeB, null).andExpect(status().isOk()).andExpect(jsonPath("$.slug").value("center-b"));

        // Mã đã huỷ vẫn dẫn về trung tâm của nó: lý do không dùng được do app của trung tâm báo, trang chủ không nói trạng thái.
        cancel("a", ownerA, codeA).andExpect(status().isOk());
        lookup(codeA, null).andExpect(status().isOk()).andExpect(jsonPath("$.slug").value("center-a")).andExpect(jsonPath("$.status").doesNotExist());

        lookup("ABCD-2345", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        lookup("2222-2222-2222-2222", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        assertThat(codeStatus(codeB)).as("tra mã không chiếm mã").isEqualTo("AVAILABLE");
    }

    @Test
    void lookupIsLimitedPerIp() throws Exception {
        String code = batch("a", ownerA, courseA, 1, 12, "ACTIVATION").getFirst();
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'code.lookups_per_minute'");
        jdbc.update("DELETE FROM rate_limits");
        try {
            for (int i = 0; i < 3; i++) {
                lookup(code, "203.0.113.7").andExpect(status().isOk());
            }
            lookup(code, "203.0.113.7").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
            lookup(code, "203.0.113.8").andExpect(status().isOk());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'code.lookups_per_minute'");
        }
    }

    // ── Tiện ích ──────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private static String display(String code) {
        return CodeFormat.display(code);
    }

    @Test
    void theActivationScreensNameTheCourseInTheStudentsLanguage() throws Exception {
        CourseTranslations.publish(jdbc, courseA, Map.of("fr", "Débutants", "en", "Beginners"));
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", mai.studentId());
        List<String> codes = batch("a", ownerA, courseA, 3, 6, "ACTIVATION");

        activate("a", mai, codes.get(0), true).andExpect(status().isOk()).andExpect(jsonPath("$.courseTitle").value("Débutants"));
        getAs("a", mai, "/api/student/enrollments").andExpect(jsonPath("$[0].courseTitle").value("Débutants"));
        activate("a", mai, codes.get(1), false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"))
                .andExpect(jsonPath("$.details.courseTitle").value("Débutants"));
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '6 days'");
        activate("a", mai, codes.get(1), false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_ACTIVE"))
                .andExpect(jsonPath("$.details.courseTitle").value("Débutants"));
        // Ngôn ngữ em chọn cho khoá thắng ngôn ngữ app, như trang chủ.
        jdbc.update("UPDATE enrollments SET language = 'en'");
        getAs("a", mai, "/api/student/enrollments").andExpect(jsonPath("$[0].courseTitle").value("Beginners"));
        // Đổi ngôn ngữ gốc mà chưa xuất bản lại: vẫn theo ngôn ngữ của bản đã xuất bản.
        jdbc.update("UPDATE courses SET teaching_language = 'en' WHERE id = ?", courseA);
        getAs("a", mai, "/api/student/enrollments").andExpect(jsonPath("$[0].courseTitle").value("Beginners"));
    }

    @Test
    void aCourseWithoutAFrenchNameShowsEnglishAndOneWithoutTranslationsShowsTheOriginal() throws Exception {
        CourseTranslations.publish(jdbc, courseA, Map.of("en", "Beginners"));
        UUID untranslated = createCourse("a", ownerA, "Cambridge Movers");
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", mai.studentId());

        activate("a", mai, batch("a", ownerA, courseA, 1, 6, "ACTIVATION").getFirst(), true).andExpect(jsonPath("$.courseTitle").value("Beginners"));
        activate("a", mai, batch("a", ownerA, untranslated, 1, 6, "ACTIVATION").getFirst(), true).andExpect(jsonPath("$.courseTitle").value("Cambridge Movers"));
    }

    private Cookie owner(UUID centerId, String email) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, "OWNER", "ACTIVE");
        return staff.login(email);
    }

    private UUID createCourse(String suffix, Cookie by, String title) throws Exception {
        String body = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    /** Tạo lô qua API quản trị thật rồi trả các mã (dạng liền) theo thứ tự in. */
    private List<String> batch(String suffix, Cookie by, UUID course, int quantity, int months, String validityFrom) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("courseId", course);
        request.put("quantity", quantity);
        request.put("durationMonths", months);
        request.put("validityFrom", validityFrom);
        request.put("requestId", UUID.randomUUID());
        String body = mvc.perform(post("/api/admin/code-batches").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        JsonNode batch = json.readTree(body);
        return jdbc.queryForList("SELECT code FROM activation_codes WHERE batch_id = ?::uuid ORDER BY seq", String.class, batch.get("id").asText());
    }

    private ResultActions cancel(String suffix, Cookie by, String code) throws Exception {
        UUID id = jdbc.queryForObject("SELECT id FROM activation_codes WHERE code = ?", UUID.class, code);
        return mvc.perform(post("/api/admin/codes/" + id + "/cancel").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
    }

    private ResultActions activate(String suffix, StudentFixtures.Browser by, String code, boolean acceptTerms) throws Exception {
        return activate(suffix, by, code, acceptTerms, null);
    }

    private ResultActions activate(String suffix, StudentFixtures.Browser by, String code, boolean acceptTerms, String ip) throws Exception {
        return activate(suffix, by, code, acceptTerms, false, ip);
    }

    private ResultActions activate(String suffix, StudentFixtures.Browser by, String code, boolean acceptTerms, boolean confirmRenew, String ip) throws Exception {
        var request = post("/api/student/activate").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code, "acceptTerms", acceptTerms, "confirmRenew", confirmRenew)));
        if (ip != null) {
            request.header("X-Client-IP", ip);
        }
        return mvc.perform(request);
    }

    /** Gọi từ trang Moov (không phải host trung tâm), không đăng nhập. */
    private ResultActions lookup(String code, String ip) throws Exception {
        var request = post("/api/public/codes/lookup").header("X-Forwarded-Host", "app.moovpark.com").header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code)));
        if (ip != null) {
            request.header("X-Client-IP", ip);
        }
        return mvc.perform(request);
    }

    private ResultActions getAs(String suffix, StudentFixtures.Browser by, String path) throws Exception {
        return mvc.perform(get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private String codeStatus(String code) {
        return jdbc.queryForObject("SELECT status FROM activation_codes WHERE code = ?", String.class, code);
    }

    private int balance(UUID centerId) {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static Instant instant(Object timestamp) {
        return ((java.sql.Timestamp) timestamp).toInstant();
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
