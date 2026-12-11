package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tài khoản gia đình (Nhóm 12, lát F): một email, nhiều hồ sơ con. Gia đình một con vào thẳng như trước; nhiều con thì chọn hồ sơ bằng phiên gia đình (cookie moov_fs); đổi con trong cửa sổ
 * sau OTP không cần PIN, sau đó phải nhập PIN chung của cả nhà; thêm, sửa, khoá con ở chế độ phụ huynh; hồ sơ gia đình khác là 404; tên con không lộ.
 */
@SpringBootTest
@AutoConfigureMockMvc
class FamilyIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST = "center-a.app.moovpark.com";
    private static final String EMAIL = "parent@example.com";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    FamilyService families;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    StudentMailAddresses mail;
    @Autowired
    FamilySessionPurger purger;
    final ObjectMapper json = new ObjectMapper();

    StudentFixtures students;
    StudentFixtures.Browser parent;
    Cookie pm;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        new StaffFixtures(mvc, jdbc, encoder).createCenter("center-a");
        students = new StudentFixtures(mvc, jdbc, outbox);
        parent = students.login(EMAIL, null);
        setUpPin(parent, "2580");
        pm = unlock(parent, "2580");
        jdbc.update("DELETE FROM email_outbox");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'family.max_children'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'family.pick_without_pin_minutes'");
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'parent.pin_lock_failures'");
    }

    @Test
    void aSingleChildFamilyLogsInDirectlyExactlyLikeBefore() throws Exception {
        assertThat(parent.session().get("student").get("id").asText()).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM family_accounts", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT owner_student_id = ? FROM family_accounts", Boolean.class, parent.studentId())).isTrue();
        assertThat(jdbc.queryForObject("SELECT family_id IS NOT NULL FROM students WHERE id = ?", Boolean.class, parent.studentId())).isTrue();
        MvcResult again = verifyLogin(EMAIL, parent.device()).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(again.getResponse().getContentAsString()).get("student").get("id").asText()).isEqualTo(parent.studentId().toString());
        assertThat(again.getResponse().getCookie("moov_fs")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM family_accounts", Long.class)).as("đăng nhập lại không tạo gia đình thứ hai").isEqualTo(1);
    }

    @Test
    void afterTheParentAddsAChildTheLoginAsksWhichProfileAndOnlyTheOtpOfTheFamilyOpensIt() throws Exception {
        UUID bin = addChild("Bin", "fox");
        MvcResult result = verifyLogin(EMAIL, parent.device()).andExpect(status().isOk()).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("student").isNull()).as("chưa có phiên học: phải chọn hồ sơ").isTrue();
        assertThat(body.get("profiles")).hasSize(2);
        assertThat(body.at("/profiles/1/name").asText()).isEqualTo("Bin");
        assertThat(body.at("/profiles/1/avatar").asText()).isEqualTo("fox");
        assertThat(result.getResponse().getCookie("moov_fs")).isNotNull();
        Cookie sessionCookie = result.getResponse().getCookie("moov_st");
        assertThat(sessionCookie == null || sessionCookie.getMaxAge() == 0).as("phiên học cũ bị xoá").isTrue();

        // Trong cửa sổ sau OTP: chọn con không cần PIN.
        Cookie fs = result.getResponse().getCookie("moov_fs");
        MvcResult selected = select(fs, bin, null, parent.device()).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(selected.getResponse().getContentAsString()).at("/student/id").asText()).isEqualTo(bin.toString());
        assertThat(selected.getResponse().getCookie("moov_st").getValue()).isNotBlank();
        // Hồ sơ con không có email riêng nhưng vẫn thấy dạng che của email gia đình.
        mvc.perform(get("/api/student/auth/me").cookie(selected.getResponse().getCookie("moov_st"), parent.device())).andExpect(status().isOk())
                .andExpect(jsonPath("$.student.contact").value(org.hamcrest.Matchers.containsString("•••")));
    }

    @Test
    void afterTheWindowChangingChildNeedsTheFamilyPinAndWrongGuessesAreCounted() throws Exception {
        UUID bin = addChild("Bin", "fox");
        Cookie fs = verifyLogin(EMAIL, parent.device()).andReturn().getResponse().getCookie("moov_fs");
        jdbc.update("UPDATE family_sessions SET verified_at = now() - interval '1 hour'");

        select(fs, bin, null, parent.device()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PIN_REQUIRED"));
        select(fs, bin, "1357", parent.device()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PIN_INVALID"));
        assertThat(jdbc.queryForObject("SELECT failed_streak FROM student_parent_pins WHERE student_id = ?", Integer.class, parent.studentId())).as("sai tính vào bộ đếm của cả nhà").isEqualTo(1);
        select(fs, bin, "2580", parent.device()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT failed_streak FROM student_parent_pins WHERE student_id = ?", Integer.class, parent.studentId())).isZero();

        // Đoán PIN qua đường đổi hồ sơ cũng bị khoá như đường mở khoá.
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'parent.pin_lock_failures'");
        select(fs, bin, "1111", parent.device()).andExpect(status().isBadRequest());
        select(fs, bin, "2222", parent.device()).andExpect(status().isBadRequest());
        // Đủ số lần sai: phiên gia đình bị thu hồi (phải OTP lại), và khoá PIN của cả nhà đã đặt nên mở khoá bằng PIN đúng cũng bị từ chối.
        select(fs, bin, "2580", parent.device()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("FAMILY_SESSION_INVALID"));
        mvc.perform(post("/api/student/parent/unlock").header("Origin", ORIGIN).cookie(parent.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"2580\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("PIN_LOCKED"));
    }

    @Test
    void aProfileOfAnotherFamilyIsNotFoundAndWithoutTheFamilyCookieNothingWorks() throws Exception {
        addChild("Bin", "fox");
        StudentFixtures.Browser stranger = students.login("other@example.com", null);
        Cookie fs = verifyLogin(EMAIL, parent.device()).andReturn().getResponse().getCookie("moov_fs");
        select(fs, stranger.studentId(), null, parent.device()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        mvc.perform(get("/api/student/auth/profiles").header("Origin", ORIGIN)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("FAMILY_SESSION_INVALID"));
        mvc.perform(post("/api/student/auth/profiles/" + parent.studentId() + "/select").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theFamilyPinIsSharedAndASiblingProfileCanUnlockWithIt() throws Exception {
        UUID bin = addChild("Bin", "fox");
        Cookie fs = verifyLogin(EMAIL, parent.device()).andReturn().getResponse().getCookie("moov_fs");
        MvcResult selected = select(fs, bin, null, parent.device()).andExpect(status().isOk()).andReturn();
        StudentFixtures.Browser sibling = new StudentFixtures.Browser(selected.getResponse().getCookie("moov_st"), null, parent.device(), json.readTree(selected.getResponse().getContentAsString()));
        mvc.perform(get("/api/student/parent/status").cookie(sibling.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.hasPin").value(true))
                .andExpect(jsonPath("$.unlocked").value(false));
        unlock(sibling, "2580");
        // Đổi PIN từ hồ sơ con cũng đổi PIN chung: PIN cũ hết dùng cho cả hồ sơ chủ.
        String code = requestPinOtp(sibling);
        mvc.perform(post("/api/student/parent/pin").header("Origin", ORIGIN).cookie(sibling.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\",\"pin\":\"7391\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/student/parent/unlock").header("Origin", ORIGIN).cookie(parent.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"2580\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/student/parent/unlock").header("Origin", ORIGIN).cookie(parent.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"7391\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void childrenAreCappedEvenWhenAddedAtTheSameTime() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'family.max_children'");
        addChild("Bin", "fox");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String name = "Con " + i;
            results.add(pool.submit(() -> {
                go.await();
                return childRequest(post("/api/student/parent/family/children"), name, "cat").andReturn().getResponse().getStatus();
            }));
        }
        go.countDown();
        int created = 0;
        for (Future<Integer> f : results) {
            created += f.get() == 201 ? 1 : 0;
        }
        pool.shutdown();
        assertThat(created).as("tối đa 3 hồ sơ: đã có 2, chỉ thêm được 1").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM students WHERE family_id IS NOT NULL AND disabled_at IS NULL", Long.class)).isEqualTo(3);
        childRequest(post("/api/student/parent/family/children"), "Thêm", "cat").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FAMILY_FULL"));
    }

    @Test
    void childNamesAndAvatarsAreValidatedAndTheNameIsNeverStoredInPlainText() throws Exception {
        childRequest(post("/api/student/parent/family/children"), "an@gmail.com", "fox").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CHILD_NAME_INVALID"));
        childRequest(post("/api/student/parent/family/children"), "0901234567", "fox").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CHILD_NAME_INVALID"));
        childRequest(post("/api/student/parent/family/children"), "Bin", "../x").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AVATAR_INVALID"));
        UUID bin = addChild("Bin Nguyễn", "fox");
        byte[] stored = jdbc.queryForObject("SELECT display_name_enc FROM students WHERE id = ?", byte[].class, bin);
        assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("Bin");
        // Sửa tên và hình.
        childRequest(put("/api/student/parent/family/children/" + bin), "Bin B", "owl").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Bin B")).andExpect(jsonPath("$.avatar").value("owl"));
        childRequest(put("/api/student/parent/family/children/" + UUID.randomUUID()), "Bin B", "owl").andExpect(status().isNotFound());
    }

    @Test
    void removingAChildLocksTheProfileButTheMainProfileAndTheOneInUseAreProtected() throws Exception {
        UUID bin = addChild("Bin", "fox");
        parentRequest(delete("/api/student/parent/family/children/" + parent.studentId())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_PROTECTED"));
        parentRequest(delete("/api/student/parent/family/children/" + bin)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT disabled_at IS NOT NULL FROM students WHERE id = ?", Boolean.class, bin)).as("khoá chứ không xoá dữ liệu").isTrue();
        parentRequest(get("/api/student/parent/family")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        Cookie fs = verifyLogin(EMAIL, parent.device()).andReturn().getResponse().getCookie("moov_fs");
        select(fs, bin, null, parent.device()).andExpect(status().isNotFound());
        parentRequest(delete("/api/student/parent/family/children/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void aChildDeviceThatLeavesTheFamilyCannotSwitchAnymore() throws Exception {
        UUID bin = addChild("Bin", "fox");
        Cookie fs = verifyLogin(EMAIL, parent.device()).andReturn().getResponse().getCookie("moov_fs");
        mvc.perform(post("/api/student/auth/family/leave").header("Origin", ORIGIN).cookie(fs)).andExpect(status().isNoContent());
        select(fs, bin, null, parent.device()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("FAMILY_SESSION_INVALID"));
        mvc.perform(get("/api/student/auth/profiles").header("Origin", ORIGIN).cookie(fs)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/student/auth/family/leave").header("Origin", ORIGIN)).andExpect(status().isNoContent());
    }

    @Test
    void mailForAChildProfileGoesToTheFamilyEmailAndTwoFirstLoginsMakeOneFamily() throws Exception {
        UUID bin = addChild("Bin", "fox");
        assertThat(mail.forEmail(List.of(bin, parent.studentId())).get(bin).email()).isEqualTo(EMAIL);
        assertThat(mail.forEmail(List.of(parent.studentId())).get(parent.studentId()).email()).isEqualTo(EMAIL);

        // Hai request đăng nhập cùng lúc cho một email chưa có gia đình: chỉ ra một gia đình.
        UUID lone = UUID.randomUUID();
        jdbc.update("INSERT INTO students (id, email_enc, email_idx, locale) VALUES (?, ?, ?, 'vi')", lone, new byte[]{1, 2, 3}, "idx-" + lone);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<UUID>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                go.await();
                return tx.execute(status -> families.ensureFamily(lone));
            }));
        }
        go.countDown();
        assertThat(futures.get(0).get()).isEqualTo(futures.get(1).get());
        pool.shutdown();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM family_accounts WHERE email_idx = ?", Long.class, "idx-" + lone)).isEqualTo(1);
    }


    @Test
    void signingOutEndsTheFamilySessionAndANewLoginReplacesTheOldOne() throws Exception {
        UUID bin = addChild("Bin", "fox");
        MvcResult first = verifyLogin(EMAIL, parent.device()).andReturn();
        Cookie fs1 = first.getResponse().getCookie("moov_fs");
        MvcResult second = mvc.perform(post("/api/student/auth/otp/verify").header("Origin", ORIGIN).cookie(parent.device(), fs1).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("identifier", EMAIL, "code", freshOtp())))).andExpect(status().isOk()).andReturn();
        Cookie fs2 = second.getResponse().getCookie("moov_fs");
        select(fs1, bin, null, parent.device()).andExpect(status().isUnauthorized());
        // Đăng xuất: phiên gia đình cũng hết, cookie còn sót không đổi được sang anh chị em.
        mvc.perform(post("/api/student/auth/logout").header("Origin", ORIGIN).cookie(fs2)).andExpect(status().isNoContent());
        select(fs2, bin, null, parent.device()).andExpect(status().isUnauthorized());
    }

    @Test
    void aStolenFamilyCookieCannotBurnThePinBudgetOfTheWholeFamily() throws Exception {
        UUID bin = addChild("Bin", "fox");
        Cookie fs = verifyLogin(EMAIL, parent.device()).andReturn().getResponse().getCookie("moov_fs");
        jdbc.update("UPDATE family_sessions SET verified_at = now() - interval '1 hour'");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'parent.pin_lock_failures'");
        for (int i = 0; i < 3; i++) {
            select(fs, bin, "1" + i + "11", parent.device()).andExpect(status().isBadRequest());
        }
        // Đủ số lần sai thì phiên bị thu hồi: phải OTP lại, và bộ đếm PIN của cả nhà không bị đốt tiếp.
        select(fs, bin, "2580", parent.device()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("FAMILY_SESSION_INVALID"));
    }

    @Test
    void thePurgerRemovesOldFamilySessions() throws Exception {
        jdbc.update("UPDATE family_sessions SET revoked_at = now() - interval '3 days'");
        assertThat(purger.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM family_sessions", Long.class)).isZero();
    }


    @Test
    void anExistingAccountIsAttachedWithTheOtpOfBothEmailsAndKeepsItsOwnProgress() throws Exception {
        StudentFixtures.Browser grandma = students.login("grandma@example.com", null);
        UUID grandmaChild = grandma.studentId();
        jdbc.update("DELETE FROM email_outbox");
        // Cùng email, hay email lạ: bị từ chối đúng cách.
        attachOtp(EMAIL).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ATTACH_SAME_EMAIL"));
        attachOtp("grandma@example.com").andExpect(status().isAccepted());
        String codeOwn = attachCode(EMAIL);
        String codeOther = attachCode("grandma@example.com");

        attachConfirm("grandma@example.com", "000000", codeOther).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_INVALID"));
        attachConfirm("grandma@example.com", codeOwn, codeOther).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(grandmaChild.toString()));
        assertThat(jdbc.queryForObject("SELECT family_id = (SELECT family_id FROM students WHERE id = ?) FROM students WHERE id = ?", Boolean.class, parent.studentId(), grandmaChild)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM family_accounts", Long.class)).as("gia đình cũ của tài khoản kia bị xoá").isEqualTo(1);
        parentRequest(get("/api/student/parent/family")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));

        // Email của tài khoản vừa gắn đăng nhập vào gia đình này và phải chọn hồ sơ.
        JsonNode body = json.readTree(verifyLogin("grandma@example.com", grandma.device()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(body.get("profiles")).hasSize(2);
    }

    @Test
    void aFamilyWithSeveralChildrenCannotBeAttachedAndAttachNeedsTheUnlockedParentMode() throws Exception {
        StudentFixtures.Browser other = students.login("other2@example.com", null);
        jdbc.update("UPDATE family_accounts SET owner_student_id = owner_student_id");
        UUID second = UUID.randomUUID();
        jdbc.update("INSERT INTO students (id, family_id, locale) SELECT ?, family_id, 'vi' FROM students WHERE id = ?", second, other.studentId());
        jdbc.update("DELETE FROM email_outbox");
        attachOtp("other2@example.com").andExpect(status().isAccepted());
        attachConfirm("other2@example.com", attachCode(EMAIL), attachCode("other2@example.com")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FAMILY_HAS_CHILDREN"));
        // Chưa mở khoá phụ huynh: không gửi mã, không gắn.
        mvc.perform(post("/api/student/parent/family/attach/otp").header("Origin", ORIGIN).header("X-Forwarded-Host", HOST).cookie(parent.access(), parent.device()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"x@example.com\"}")).andExpect(status().isForbidden());
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private ResultActions verifyLogin(String email, Cookie device) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("identifier", email))))
                .andExpect(status().isAccepted());
        String code = students.lastOtp(email);
        jdbc.update("DELETE FROM email_outbox WHERE template = 'student-otp' AND to_email = ?", email);
        return mvc.perform(post("/api/student/auth/otp/verify").header("Origin", ORIGIN).cookie(device).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("identifier", email, "code", code))));
    }

    /** Mã OTP mới cho EMAIL (gửi và đọc từ hàng đợi), để test tự gọi /otp/verify với cookie riêng. */
    private String freshOtp() throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("identifier", EMAIL))))
                .andExpect(status().isAccepted());
        String code = students.lastOtp(EMAIL);
        jdbc.update("DELETE FROM email_outbox WHERE template = 'student-otp' AND to_email = ?", EMAIL);
        return code;
    }

    private ResultActions attachOtp(String email) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        return mvc.perform(post("/api/student/parent/family/attach/otp").header("Origin", ORIGIN).header("X-Forwarded-Host", HOST).cookie(parent.access(), parent.device(), pm)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email))));
    }

    private String attachCode(String email) {
        String stored = jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox WHERE template = 'family-attach-otp' AND to_email = ? ORDER BY created_at DESC LIMIT 1", String.class, email);
        return outbox.revealValue("code", stored);
    }

    private ResultActions attachConfirm(String email, String codeOwn, String codeOther) throws Exception {
        return mvc.perform(post("/api/student/parent/family/attach").header("Origin", ORIGIN).header("X-Forwarded-Host", HOST).cookie(parent.access(), parent.device(), pm)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email, "codeOwn", codeOwn, "codeOther", codeOther))));
    }

    private ResultActions select(Cookie familyCookie, UUID child, String pin, Cookie device) throws Exception {
        return mvc.perform(post("/api/student/auth/profiles/" + child + "/select").header("Origin", ORIGIN).cookie(familyCookie, device).contentType(MediaType.APPLICATION_JSON)
                .content(pin == null ? "{}" : "{\"pin\":\"" + pin + "\"}"));
    }

    private UUID addChild(String name, String avatar) throws Exception {
        JsonNode created = json.readTree(childRequest(post("/api/student/parent/family/children"), name, avatar).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return UUID.fromString(created.get("id").asText());
    }

    private ResultActions childRequest(MockHttpServletRequestBuilder request, String name, String avatar) throws Exception {
        return mvc.perform(request.header("Origin", ORIGIN).header("X-Forwarded-Host", HOST).cookie(parent.access(), parent.device(), pm).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name, "avatar", avatar))));
    }

    private ResultActions parentRequest(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Origin", ORIGIN).header("X-Forwarded-Host", HOST).cookie(parent.access(), parent.device(), pm));
    }

    private void setUpPin(StudentFixtures.Browser who, String pin) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        String code = requestPinOtp(who);
        mvc.perform(post("/api/student/parent/pin").header("Origin", ORIGIN).cookie(who.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\",\"pin\":\"" + pin + "\"}"))
                .andExpect(status().isNoContent());
    }

    private String requestPinOtp(StudentFixtures.Browser who) throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        mvc.perform(post("/api/student/parent/pin/otp").header("Origin", ORIGIN).cookie(who.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"vi\"}")).andExpect(status().isAccepted());
        String stored = jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox WHERE template = 'parent-pin-otp' ORDER BY created_at DESC LIMIT 1", String.class);
        return outbox.revealValue("code", stored);
    }

    private Cookie unlock(StudentFixtures.Browser who, String pin) throws Exception {
        MvcResult result = mvc.perform(post("/api/student/parent/unlock").header("Origin", ORIGIN).cookie(who.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + pin + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return result.getResponse().getCookie("moov_pm");
    }
}
