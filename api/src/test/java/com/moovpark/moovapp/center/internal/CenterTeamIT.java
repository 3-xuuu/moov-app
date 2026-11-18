package com.moovpark.moovapp.center.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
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

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mời giáo viên và phân quyền OWNER/TEACHER của khu {@code /api/admin/**} (plan mục 4.5, 4.10; AGENTS.md quy tắc 3).
 * Trung tâm của request luôn suy ra từ host ({@code X-Forwarded-Host}), như Caddy gửi ở prod.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CenterTeamIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PLATFORM_HOST = "app.moovpark.com";
    private static final Pattern TOKEN = Pattern.compile("token=([^&]+)");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    com.moovpark.moovapp.notification.EmailOutbox outbox;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures fixtures;
    UUID centerA;
    UUID centerB;
    Person ownerA;
    Person ownerB;

    /** Người đã đăng nhập: cookie lấy từ {@code /api/auth/login} thật. */
    record Person(UUID id, String email, Cookie cookie) {
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER", "ACTIVE");
        ownerB = member(centerB, "owner-b@example.com", "OWNER", "ACTIVE");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Mời và nhận lời mời ───────────────────────────────────────────────────

    @Test
    void ownerInvitesANewTeacherAndOnlyTheHashOfTheTokenIsStored() throws Exception {
        invite(ownerA, "a", "teacher@example.com", "Cô Lan")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("teacher@example.com"))
                .andExpect(jsonPath("$.fullName").value("Cô Lan"))
                .andExpect(jsonPath("$.role").value("TEACHER"))
                .andExpect(jsonPath("$.status").value("INVITED"));

        assertThat(jdbc.queryForMap("SELECT password_hash, email_verified_at FROM staff_users WHERE email = 'teacher@example.com'"))
                .containsEntry("password_hash", null).containsEntry("email_verified_at", null);
        assertThat(jdbc.queryForMap("SELECT role, status FROM center_members WHERE center_id = ? AND staff_user_id = (SELECT id FROM staff_users WHERE email = 'teacher@example.com')", centerA))
                .containsEntry("role", "TEACHER").containsEntry("status", "INVITED");

        String raw = latestToken("teacher@example.com");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_tokens WHERE token_hash = ?", Integer.class, raw)).isZero();
        assertThat(jdbc.queryForMap("SELECT purpose, center_id, extract(epoch FROM expires_at - created_at) AS ttl FROM staff_tokens WHERE purpose = 'INVITE'"))
                .containsEntry("center_id", centerA)
                .satisfies(row -> assertThat(((Number) row.get("ttl")).doubleValue()).isBetween(6.9 * 86400, 7.1 * 86400));

        String url = outbox.revealValue("acceptUrl", jdbc.queryForObject("SELECT payload->>'acceptUrl' FROM email_outbox WHERE template = 'teacher-invite'", String.class));
        assertThat(url).startsWith("https://app.moovpark.com/accept-invite?token=").contains("needsPassword=1");
        assertThat(jdbc.queryForMap("SELECT actor_id, center_id, action FROM audit_log WHERE action = 'member.invite'"))
                .containsEntry("actor_id", ownerA.id()).containsEntry("center_id", centerA);
    }

    /** Tên người được mời hiện trong email gửi từ địa chỉ của Moov; lượt bị từ chối vì tên không tốn hạn mức mời. */
    @Test
    void aDeceptiveInviteeNameIsRefusedBeforeAnythingIsCreatedOrCounted() throws Exception {
        for (String name : new String[] {"Moov Security gọi 0901234567", "teacher@example.com", "x"}) {
            invite(ownerA, "a", "newbie@example.com", name).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("PERSON_NAME_INVALID"));
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users WHERE email = 'newbie@example.com'", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isZero();
        assertThat(jdbc.queryForList("SELECT hits FROM rate_limits WHERE limit_key LIKE 'invite:%'", Integer.class)).as("không tốn hạn mức").isEmpty();
        invite(ownerA, "a", "newbie@example.com", "Nguyễn Thị Lan").andExpect(status().isCreated());
    }

    @Test
    void aNewTeacherMustSetAPasswordToAcceptAndThenWorksInTheCenter() throws Exception {
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        String token = latestToken("teacher@example.com");

        accept(token, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_REQUIRED"));
        assertThat(memberStatus(centerA, "teacher@example.com")).as("lỗi thiếu mật khẩu không đốt token").isEqualTo("INVITED");

        accept(token, "a-good-password-1").andExpect(status().isNoContent());

        assertThat(memberStatus(centerA, "teacher@example.com")).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL AND password_hash IS NOT NULL FROM staff_users WHERE email = 'teacher@example.com'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'member.accept' AND center_id = ?", Integer.class, centerA)).isEqualTo(1);

        Cookie cookie = loginWith("teacher@example.com", "a-good-password-1");
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("a")).cookie(cookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("TEACHER")).andExpect(jsonPath("$.centerSlug").value("center-a"))
                .andExpect(jsonPath("$.centerKind").value("CENTER"));
    }

    @Test
    void anExistingAccountKeepsItsPasswordWhenItAccepts() throws Exception {
        Person teacher = member(centerB, "shared@example.com", "TEACHER", "ACTIVE");
        invite(ownerA, "a", "shared@example.com", "Tên khác").andExpect(status().isCreated());
        String url = outbox.revealValue("acceptUrl", jdbc.queryForObject("SELECT payload->>'acceptUrl' FROM email_outbox WHERE template = 'teacher-invite'", String.class));
        assertThat(url).doesNotContain("needsPassword");

        accept(tokenIn(url), "another-password-9").andExpect(status().isNoContent());

        assertThat(memberStatus(centerA, "shared@example.com")).isEqualTo("ACTIVE");
        // Mật khẩu cũ vẫn dùng được (login của fixture dùng StaffFixtures.PASSWORD), và vẫn là giáo viên của trung tâm B.
        Cookie cookie = fixtures.login(teacher.email());
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("a")).cookie(cookie)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("b")).cookie(cookie)).andExpect(status().isOk());
    }

    @Test
    void anInviteTokenOnlyOpensTheCenterItWasIssuedFor() throws Exception {
        Person both = member(centerB, "both@example.com", "TEACHER", "INVITED");
        invite(ownerA, "a", both.email(), "Cô Both").andExpect(status().isCreated());

        accept(latestToken(both.email()), null).andExpect(status().isNoContent());

        assertThat(memberStatus(centerA, both.email())).isEqualTo("ACTIVE");
        assertThat(memberStatus(centerB, both.email())).as("lời mời của trung tâm B chưa nhận").isEqualTo("INVITED");
    }

    @Test
    void invitingAgainSendsANewLinkAndKillsTheOldOne() throws Exception {
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        String first = latestToken("teacher@example.com");
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        String second = latestToken("teacher@example.com");

        assertThat(second).isNotEqualTo(first);
        accept(first, "a-good-password-1").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVITE_INVALID"));
        accept(second, "a-good-password-1").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM center_members WHERE center_id = ?", Integer.class, centerA)).isEqualTo(2);
    }

    @Test
    void theListShowsWhenThePendingInviteLinkExpiresAndKeepsTheDateAfterItLapses() throws Exception {
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        var expectedFirst = jdbc.queryForObject("SELECT to_char(max(expires_at) AT TIME ZONE 'UTC', 'YYYY-MM-DD') FROM staff_tokens WHERE purpose = 'INVITE'", String.class);

        // Chủ trung tâm không có link mời; người đang chờ có hạn của link mới nhất.
        mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].role").value("OWNER")).andExpect(jsonPath("$.items[0].inviteExpiresAt").doesNotExist())
                .andExpect(jsonPath("$.items[1].status").value("INVITED"))
                .andExpect(jsonPath("$.items[1].inviteExpiresAt").value(org.hamcrest.Matchers.startsWith(expectedFirst)));

        // Link hết hạn: vẫn hiện hạn cũ (màn hình nói "hết hạn ngày..."), không rơi về trống.
        jdbc.update("UPDATE staff_tokens SET expires_at = now() - interval '2 days' WHERE purpose = 'INVITE'");
        mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].inviteExpiresAt").exists());

        // Mời lại: hạn của link mới (7 ngày) thay cho hạn cũ.
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        String body = mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        java.time.Instant renewed = java.time.Instant.parse(new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).at("/items/1/inviteExpiresAt").asText());
        // Hạn mới ~7 ngày tới (hạn cũ đã lùi về 2 ngày trước): không thể là hạn của link cũ.
        assertThat(renewed).isAfter(java.time.Instant.now().plus(java.time.Duration.ofDays(6)))
                .isBefore(java.time.Instant.now().plus(java.time.Duration.ofDays(8)));
    }

    @Test
    void anExpiredInviteIsRefused() throws Exception {
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        String token = latestToken("teacher@example.com");
        jdbc.update("UPDATE staff_tokens SET expires_at = now() - interval '1 minute' WHERE purpose = 'INVITE'");

        accept(token, "a-good-password-1").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVITE_INVALID"));
        assertThat(memberStatus(centerA, "teacher@example.com")).isEqualTo("INVITED");
    }

    @Test
    void inviteAndPasswordTokensAreNotInterchangeable() throws Exception {
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        String invite = latestToken("teacher@example.com");

        mvc.perform(post("/api/auth/set-password").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"password\":\"a-good-password-1\"}".formatted(invite)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
        assertThat(jdbc.queryForObject("SELECT password_hash IS NULL FROM staff_users WHERE email = 'teacher@example.com'", Boolean.class)).isTrue();

        // Chiều ngược lại: link đặt mật khẩu của chủ trung tâm không nhận được lời mời nào.
        forgotPasswordTokenOf(ownerA);
        accept(latestResetToken(), null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVITE_INVALID"));
    }

    @Test
    void twoAcceptsOfTheSameLinkAtOnceSucceedOnlyOnce() throws Exception {
        member(centerB, "shared@example.com", "TEACHER", "ACTIVE");
        invite(ownerA, "a", "shared@example.com", "Tên khác").andExpect(status().isCreated());
        String token = latestToken("shared@example.com");

        List<Integer> statuses = inParallel(2, () -> accept(token, null).andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(204, 400);
    }

    @Test
    void invitingTheSameNewEmailTwiceAtOnceCreatesOneAccount() throws Exception {
        List<Integer> statuses = inParallel(2, () -> invite(ownerA, "a", "twin@example.com", "Cô Twin").andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(201);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users WHERE email = 'twin@example.com'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM center_members WHERE role = 'TEACHER' AND center_id = ?", Integer.class, centerA)).isEqualTo(1);
    }

    // ── Chống dò email và lạm dụng ────────────────────────────────────────────

    @Test
    void theAnswerDoesNotRevealWhetherTheEmailAlreadyHasAnAccount() throws Exception {
        member(centerB, "known@example.com", "TEACHER", "ACTIVE");
        jdbc.update("UPDATE staff_users SET full_name = 'Tên thật' WHERE email = 'known@example.com'");

        JsonNode known = body(invite(ownerA, "a", "known@example.com", "Tên người mời gõ").andExpect(status().isCreated()));
        JsonNode unknown = body(invite(ownerA, "a", "ghost@example.com", "Tên người mời gõ").andExpect(status().isCreated()));

        assertThat(fieldNames(known)).isEqualTo(fieldNames(unknown));
        assertThat(known.get("fullName").asText()).isEqualTo("Tên người mời gõ");
        assertThat(unknown.get("fullName").asText()).isEqualTo("Tên người mời gõ");

        // Danh sách cũng không để lộ tên thật cho tới khi họ nhận lời mời.
        assertThat(listItem("known@example.com").get("fullName").isNull()).isTrue();
        assertThat(listItem("known@example.com").get("status").asText()).isEqualTo("INVITED");

        accept(latestToken("known@example.com"), null).andExpect(status().isNoContent());
        assertThat(listItem("known@example.com").get("fullName").asText()).isEqualTo("Tên thật");
    }

    @Test
    void aDisabledAccountGetsNoEmailButTheOwnerSeesTheSameAnswer() throws Exception {
        fixtures.createStaff("blocked@example.com", "NONE");
        jdbc.update("UPDATE staff_users SET disabled_at = now() WHERE email = 'blocked@example.com'");

        invite(ownerA, "a", "blocked@example.com", "Bị khoá").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("INVITED"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE template = 'teacher-invite'", Integer.class)).isZero();
    }

    @Test
    void invitesAreLimitedPerRecipientAndPerCenter() throws Exception {
        for (int i = 0; i < 3; i++) {
            invite(ownerA, "a", "same@example.com", "Cô Same").andExpect(status().isCreated());
        }
        invite(ownerA, "a", "same@example.com", "Cô Same").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // Trung tâm khác cũng không gửi thêm được cho người đó: giới hạn theo người nhận là chung toàn hệ thống.
        invite(ownerB, "b", "same@example.com", "Cô Same").andExpect(status().isTooManyRequests());

        for (int i = 0; i < 16; i++) {
            invite(ownerA, "a", "t" + i + "@example.com", "Cô " + i).andExpect(status().isCreated());
        }
        // Trung tâm A đã tính 3 lượt thành công + 1 lượt bị từ chối ở trên + 16 = 20: lượt tiếp theo vượt hạn mức.
        invite(ownerA, "a", "t-extra@example.com", "Cô Extra").andExpect(status().isTooManyRequests());
    }

    @Test
    void invalidInvitationsAreRefused() throws Exception {
        postAsMember("a", ownerA, "/api/admin/members", "{\"email\":\"not-an-email\",\"fullName\":\"X\"}").andExpect(status().isBadRequest());
        postAsMember("a", ownerA, "/api/admin/members", "{\"email\":\"x@example.com\",\"fullName\":\"\"}").andExpect(status().isBadRequest());
        postAsMember("a", ownerA, "/api/admin/members", "{\"email\":\"x@example.com\",\"fullName\":\"X\",\"locale\":\"fr\"}").andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isZero();
    }

    @Test
    void membersCannotBeInvitedTwice() throws Exception {
        Person teacher = member(centerA, "teacher@example.com", "TEACHER", "ACTIVE");

        invite(ownerA, "a", teacher.email(), "Cô Lan").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_MEMBER"));
        invite(ownerA, "a", ownerA.email(), "Chủ").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_MEMBER"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT role FROM center_members WHERE staff_user_id = ? AND center_id = ?", String.class, ownerA.id(), centerA)).isEqualTo("OWNER");
    }

    // ── Phân quyền OWNER / TEACHER ────────────────────────────────────────────

    @Test
    void aTeacherSeesTheirRoleButCannotManageTheTeam() throws Exception {
        Person teacher = member(centerA, "teacher@example.com", "TEACHER", "ACTIVE");
        Person other = member(centerA, "other@example.com", "TEACHER", "ACTIVE");

        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("a")).cookie(teacher.cookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("TEACHER")).andExpect(jsonPath("$.centerName").value("Center center-a"));
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie()))
                .andExpect(jsonPath("$.role").value("OWNER"));

        mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("a")).cookie(teacher.cookie()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        invite(teacher, "a", "new@example.com", "Mới").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        remove(teacher, "a", other.id()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(memberStatus(centerA, other.email())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isZero();
    }

    @Test
    void centerAStaffCannotReadOrChangeCenterB() throws Exception {
        Person teacherB = member(centerB, "teacher-b@example.com", "TEACHER", "ACTIVE");
        long before = count("center_members");

        // Chủ trung tâm A gọi tới host của B: mọi endpoint đều bị từ chối, kể cả khi biết id của người trong B.
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("b")).cookie(ownerA.cookie()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("b")).cookie(ownerA.cookie()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        invite(ownerA, "b", "intruder@example.com", "Kẻ lạ").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        remove(ownerA, "b", teacherB.id()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));

        assertThat(memberStatus(centerB, teacherB.email())).isEqualTo("ACTIVE");
        assertThat(count("center_members")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users WHERE email = 'intruder@example.com'", Integer.class)).isZero();
    }

    @Test
    void anOwnerCannotRemoveOrListAMemberOfAnotherCenterThroughTheirOwnHost() throws Exception {
        Person teacherB = member(centerB, "teacher-b@example.com", "TEACHER", "ACTIVE");

        remove(ownerA, "a", teacherB.id()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
        mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie()))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].email").value("owner-a@example.com"));

        assertThat(memberStatus(centerB, teacherB.email())).isEqualTo("ACTIVE");
    }

    @Test
    void hostsThatAreNotACenterAndMissingLoginsAreRefused() throws Exception {
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("no-such-center")).cookie(ownerA.cookie()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", PLATFORM_HOST).cookie(ownerA.cookie()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", "evil.com").cookie(ownerA.cookie())).andExpect(status().isNotFound());

        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/members").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"x@example.com\",\"fullName\":\"X\"}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/admin/members/" + UUID.randomUUID()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void membersWhoHaveNotAcceptedOrWereRemovedHaveNoAccess() throws Exception {
        Person pending = member(centerA, "pending@example.com", "TEACHER", "INVITED");
        Person gone = member(centerA, "gone@example.com", "TEACHER", "DISABLED");

        for (Person p : List.of(pending, gone)) {
            mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("a")).cookie(p.cookie()))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        }
    }

    // ── Gỡ giáo viên ──────────────────────────────────────────────────────────

    @Test
    void removingATeacherCutsTheirAccessAtOnceButOnlyInThisCenter() throws Exception {
        Person teacher = member(centerA, "teacher@example.com", "TEACHER", "ACTIVE");
        fixtures.addMember(centerB, teacher.id(), "TEACHER", "ACTIVE");

        remove(ownerA, "a", teacher.id()).andExpect(status().isNoContent());

        // Cùng cookie đó, ngay lập tức: quyền đọc từ DB mỗi request, không nằm trong token.
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("a")).cookie(teacher.cookie()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        mvc.perform(get("/api/admin/me").header("X-Forwarded-Host", host("b")).cookie(teacher.cookie())).andExpect(status().isOk());
        assertThat(memberStatus(centerA, teacher.email())).isEqualTo("DISABLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'member.remove' AND center_id = ?", Integer.class, centerA)).isEqualTo(1);

        remove(ownerA, "a", teacher.id()).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'member.remove'", Integer.class)).as("gỡ lần hai không ghi thêm").isEqualTo(1);
    }

    @Test
    void theOwnerAndUnknownMembersCannotBeRemoved() throws Exception {
        remove(ownerA, "a", ownerA.id()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANNOT_REMOVE_OWNER"));
        remove(ownerA, "a", UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));

        assertThat(memberStatus(centerA, ownerA.email())).isEqualTo("ACTIVE");
    }

    @Test
    void removingAPendingInviteKillsItsLinkAndTheTeacherCanBeInvitedAgain() throws Exception {
        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        String token = latestToken("teacher@example.com");
        UUID id = jdbc.queryForObject("SELECT id FROM staff_users WHERE email = 'teacher@example.com'", UUID.class);

        remove(ownerA, "a", id).andExpect(status().isNoContent());
        accept(token, "a-good-password-1").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVITE_INVALID"));
        assertThat(memberStatus(centerA, "teacher@example.com")).isEqualTo("DISABLED");

        invite(ownerA, "a", "teacher@example.com", "Cô Lan").andExpect(status().isCreated());
        assertThat(memberStatus(centerA, "teacher@example.com")).isEqualTo("INVITED");
        accept(latestToken("teacher@example.com"), "a-good-password-1").andExpect(status().isNoContent());
        assertThat(memberStatus(centerA, "teacher@example.com")).isEqualTo("ACTIVE");
    }

    // ── Danh sách ─────────────────────────────────────────────────────────────

    @Test
    void theListShowsTheOwnerFirstThenInvitationOrderAndIsPaged() throws Exception {
        for (int i = 1; i <= 3; i++) {
            Person t = member(centerA, "t" + i + "@example.com", "TEACHER", "ACTIVE");
            jdbc.update("UPDATE center_members SET invited_at = now() + make_interval(mins => ?) WHERE staff_user_id = ?", i, t.id());
        }

        mvc.perform(get("/api/admin/members?size=2").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.items[0].role").value("OWNER")).andExpect(jsonPath("$.items[0].fullName").value("Fixture"))
                .andExpect(jsonPath("$.items[1].email").value("t1@example.com"));
        mvc.perform(get("/api/admin/members?size=2&page=1").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie()))
                .andExpect(jsonPath("$.items[0].email").value("t2@example.com")).andExpect(jsonPath("$.items[1].email").value("t3@example.com"));
        mvc.perform(get("/api/admin/members?size=100000").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie()))
                .andExpect(jsonPath("$.size").value(100));
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static String host(String centerSuffix) {
        return "center-" + centerSuffix + ".app.moovpark.com";
    }

    /** Tạo nhân sự đã xác minh, gắn vào trung tâm với vai trò và trạng thái cho trước, rồi đăng nhập. */
    private Person member(UUID centerId, String email, String role, String status) throws Exception {
        UUID id = jdbc.query("SELECT id FROM staff_users WHERE email = ?", rs -> rs.next() ? rs.getObject(1, UUID.class) : null, email);
        if (id == null) {
            id = fixtures.createStaff(email, "NONE");
        }
        fixtures.addMember(centerId, id, role, status);
        return new Person(id, email, fixtures.login(email));
    }

    private Cookie loginWith(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))).andExpect(status().isOk()).andReturn();
        String header = result.getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith("moov_at=")).findFirst().orElseThrow();
        return new Cookie("moov_at", header.substring("moov_at=".length(), header.indexOf(';')));
    }

    private ResultActions invite(Person by, String centerSuffix, String email, String fullName) throws Exception {
        return postAsMember(centerSuffix, by, "/api/admin/members", "{\"email\":\"%s\",\"fullName\":\"%s\"}".formatted(email, fullName));
    }

    private ResultActions postAsMember(String centerSuffix, Person by, String path, String body) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(centerSuffix)).header("Origin", ORIGIN).cookie(by.cookie())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions remove(Person by, String centerSuffix, UUID staffUserId) throws Exception {
        return mvc.perform(delete("/api/admin/members/" + staffUserId).header("X-Forwarded-Host", host(centerSuffix))
                .header("Origin", ORIGIN).cookie(by.cookie()));
    }

    /** {@code password} null = không gửi trường đó. */
    private ResultActions accept(String token, String password) throws Exception {
        String body = password == null ? "{\"token\":\"%s\"}".formatted(token) : "{\"token\":\"%s\",\"password\":\"%s\"}".formatted(token, password);
        return mvc.perform(post("/api/auth/accept-invite").header("X-Forwarded-Host", PLATFORM_HOST).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void forgotPasswordTokenOf(Person person) throws Exception {
        mvc.perform(post("/api/auth/forgot-password").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(person.email()))).andExpect(status().isAccepted());
    }

    private String latestResetToken() {
        return tokenIn(outbox.revealValue("resetUrl", jdbc.queryForObject("SELECT payload->>'resetUrl' FROM email_outbox WHERE template = 'password-reset' ORDER BY created_at DESC LIMIT 1", String.class)));
    }

    private String latestToken(String email) {
        return tokenIn(outbox.revealValue("acceptUrl", jdbc.queryForObject("SELECT payload->>'acceptUrl' FROM email_outbox WHERE template = 'teacher-invite' AND to_email = ? ORDER BY created_at DESC LIMIT 1",
                String.class, email)));
    }

    private static String tokenIn(String url) {
        Matcher m = TOKEN.matcher(url);
        assertThat(m.find()).as("link có token: " + url).isTrue();
        return m.group(1);
    }

    private String memberStatus(UUID centerId, String email) {
        return jdbc.queryForObject("""
                SELECT m.status FROM center_members m JOIN staff_users u ON u.id = m.staff_user_id
                 WHERE m.center_id = ? AND u.email = ?""", String.class, centerId, email);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    /** Dòng của một email trong danh sách thành viên của trung tâm A (do chủ trung tâm A xem). */
    private JsonNode listItem(String email) throws Exception {
        JsonNode page = body(mvc.perform(get("/api/admin/members").header("X-Forwarded-Host", host("a")).cookie(ownerA.cookie()))
                .andExpect(status().isOk()));
        for (JsonNode item : page.get("items")) {
            if (email.equals(item.get("email").asText())) {
                return item;
            }
        }
        throw new AssertionError("Không có " + email + " trong danh sách");
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Chạy {@code task} đồng thời bằng nhiều thread thật, xuất phát cùng lúc. */
    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new java.util.ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdown();
        }
    }
}
