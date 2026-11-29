package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web push (B26): đăng ký (kiểm endpoint chống SSRF, khoá hợp lệ, mã hoá khi lưu, chuyển đăng ký khi máy dùng chung), xếp hàng cùng transaction với thông báo trong app,
 * worker gửi (nội dung giải mã đúng được, ngôn ngữ của em, 410 xoá đăng ký, lỗi tạm thời thử lại, bị từ chối thì bỏ), dữ liệu tách theo học sinh và trung tâm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PushIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String FCM = "https://fcm.googleapis.com/fcm/send/abc123";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    InAppNotifications notifications;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    PushOutboxProcessor processor;
    @Autowired
    LogPushSender sender;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    KeyPair browser;
    byte[] auth = new byte[16];

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
        browser = WebPushCrypto.generateKeyPair();
        new SecureRandom().nextBytes(auth);
        sender.sent.clear();
        sender.next = PushSender.Outcome.SENT;
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theConfigShowsTheVapidKeyAndWhetherThisStudentHasSubscribed() throws Exception {
        mvc.perform(get("/api/student/push").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.publicKey").value("BL8Fv0itCcY8vuve3KW_nGIzM2GjkkKD2o8gabEQava0yXFlF21z-JUqz20gXLzKgVfPpQ2kuklMLTPny_9JNpA"));
        owned(anna, "a", FCM).andExpect(jsonPath("$.subscribed").value(false));
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        // Đúng trình duyệt này, đúng em này, đúng trung tâm này: không phải "em có đăng ký ở đâu đó".
        owned(anna, "a", FCM).andExpect(jsonPath("$.subscribed").value(true));
        owned(anna, "b", FCM).andExpect(jsonPath("$.subscribed").value(false));
        owned(bob, "a", FCM).andExpect(jsonPath("$.subscribed").value(false));
        owned(anna, "a", "https://fcm.googleapis.com/fcm/send/other").andExpect(jsonPath("$.subscribed").value(false));
    }

    @Test
    void theEndpointAndKeysAreStoredEncryptedNeverInTheClear() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        Map<String, Object> row = jdbc.queryForMap("SELECT endpoint_enc, p256dh_enc, auth_enc, endpoint_hash FROM push_subscriptions");
        assertThat(new String((byte[]) row.get("endpoint_enc"), StandardCharsets.ISO_8859_1)).doesNotContain("fcm.googleapis.com");
        assertThat(new String((byte[]) row.get("p256dh_enc"), StandardCharsets.ISO_8859_1)).doesNotContain(WebPushCrypto.base64Url(WebPushCrypto.encodePublic(browser.getPublic())).substring(0, 20));
        assertThat((String) row.get("endpoint_hash")).hasSize(64).doesNotContain("fcm");
        // Đăng ký lần hai cùng trình duyệt là cập nhật, không thêm dòng.
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscriptions", Long.class)).isEqualTo(1);
    }

    @Test
    void endpointsOutsideThePushServicesAndBadKeysAreRefused() throws Exception {
        for (String endpoint : new String[]{"http://fcm.googleapis.com/x", "https://evil.example.com/x", "https://127.0.0.1/x", "https://fcm.googleapis.com:8443/x",
                "https://user:pw@fcm.googleapis.com/x", "https://notgoogleapis.com/x", "ftp://fcm.googleapis.com/x", "not a url", "https://fcm.googleapis.com/" + "a".repeat(1000)}) {
            subscribe(anna, "a", endpoint).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscriptions", Long.class)).isZero();
        String key = WebPushCrypto.base64Url(WebPushCrypto.encodePublic(browser.getPublic()));
        String goodAuth = WebPushCrypto.base64Url(auth);
        for (String[] bad : new String[][]{{"AAAA", goodAuth}, {key, "AAAA"}, {key.substring(0, 40), goodAuth}}) {
            mvc.perform(put("/api/student/push/subscription").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"endpoint\":\"" + FCM + "\",\"keys\":{\"p256dh\":\"" + bad[0] + "\",\"auth\":\"" + bad[1] + "\"}}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PUSH_SUBSCRIPTION_INVALID"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscriptions", Long.class)).isZero();
    }

    @Test
    void subscribingNeedsALoginAndAKnownCenter() throws Exception {
        mvc.perform(get("/api/student/push").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/student/push/subscription").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        owned(anna, "zzz", FCM).andExpect(status().isNotFound());
        mvc.perform(post("/api/student/push/status").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"x\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void aStudentHasAtMostTenBrowsers() throws Exception {
        for (int i = 0; i < 10; i++) {
            subscribe(anna, "a", "https://fcm.googleapis.com/fcm/send/device" + i).andExpect(status().isNoContent());
        }
        subscribe(anna, "a", "https://fcm.googleapis.com/fcm/send/device10").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PUSH_LIMIT"));
        // Cập nhật một trình duyệt đã có thì vẫn được.
        subscribe(anna, "a", "https://fcm.googleapis.com/fcm/send/device3").andExpect(status().isNoContent());
    }

    @Test
    void aNewNotificationIsQueuedInTheSameTransactionOnlyForSubscribersAndOnlyOnce() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        push(anna, centerA, "k1");
        push(anna, centerA, "k1"); // trùng khoá: không có thông báo mới, không đẩy thêm
        push(bob, centerA, "k1"); // bob chưa đăng ký
        push(anna, centerB, "k1"); // trung tâm khác, anna chỉ đăng ký ở A
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_outbox", Long.class)).isEqualTo(1);
        // Rollback thì không đẩy (cùng transaction).
        try {
            tx.executeWithoutResult(s -> {
                notifications.push(anna.studentId(), centerA, InAppNotifications.Kind.RANK_UP, Map.of(), "rolled-back");
                throw new IllegalStateException("rollback");
            });
        } catch (IllegalStateException expected) {
            // mong đợi
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_outbox", Long.class)).isEqualTo(1);
    }

    @Test
    void theWorkerSendsAnEncryptedMessageTheBrowserCanReadInTheStudentsLanguage() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        push(anna, centerA, "k1");
        assertThat(processor.runOnce()).isEqualTo(1);

        assertThat(sender.sent).hasSize(1);
        LogPushSender.Sent sent = sender.sent.get(0);
        assertThat(sent.endpoint()).isEqualTo(FCM);
        assertThat(sent.authorization()).startsWith("vapid t=").contains(", k=BL8Fv0it");
        byte[] plain = WebPushCrypto.decrypt(sent.body(), browser.getPrivate(), WebPushCrypto.encodePublic(browser.getPublic()), auth);
        JsonNode message = json.readTree(new String(plain, StandardCharsets.UTF_8));
        assertThat(message.get("title").asText()).isEqualTo(jdbc.queryForObject("SELECT COALESCE(app_name, name) FROM centers WHERE id = ?", String.class, centerA));
        assertThat(message.get("body").asText()).isEqualTo("Em vừa lên hạng mới. Vào xem nhé!");
        assertThat(message.get("url").asText()).isEqualTo("/notifications");
        assertThat(message.toString()).doesNotContain("student").doesNotContain(anna.studentId().toString());
        assertThat(jdbc.queryForObject("SELECT status FROM push_outbox", String.class)).isEqualTo("SENT");
        // Đã gửi thì lượt sau không gửi lại.
        assertThat(processor.runOnce()).isZero();

        jdbc.update("UPDATE students SET locale = 'en' WHERE id = ?", anna.studentId());
        push(anna, centerA, "k2");
        processor.runOnce();
        byte[] english = WebPushCrypto.decrypt(sender.sent.get(1).body(), browser.getPrivate(), WebPushCrypto.encodePublic(browser.getPublic()), auth);
        assertThat(json.readTree(new String(english, StandardCharsets.UTF_8)).get("body").asText()).isEqualTo("You just moved up a rank. Come take a look!");
    }

    @Test
    void aGoneEndpointDeletesTheSubscriptionATemporaryErrorRetriesAndARejectionGivesUp() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        push(anna, centerA, "k1");
        sender.next = PushSender.Outcome.RETRY;
        assertThat(processor.runOnce()).isZero();
        Map<String, Object> row = jdbc.queryForMap("SELECT status, attempts FROM push_outbox");
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(1);
        // Chưa tới giờ thử lại: lượt sau không nhận.
        assertThat(processor.runOnce()).isZero();
        assertThat(sender.sent).hasSize(1);

        jdbc.update("UPDATE push_outbox SET next_attempt_at = now() - interval '1 second'");
        sender.next = PushSender.Outcome.REJECTED;
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT status FROM push_outbox", String.class)).isEqualTo("FAILED");

        push(anna, centerA, "k2");
        sender.next = PushSender.Outcome.GONE;
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscriptions", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_outbox", Long.class)).isZero();
    }

    @Test
    void aMessageQueuedForOneStudentIsNeverDeliveredToTheNextOwnerOfTheBrowser() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        push(anna, centerA, "k1");
        // Dòng đã được nhận việc (SENDING) rồi đăng ký mới chuyển sang bob: huỷ ở lúc gửi, không gửi.
        jdbc.update("UPDATE push_subscriptions SET student_id = ?", bob.studentId());
        assertThat(processor.runOnce()).isZero();
        assertThat(sender.sent).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_outbox", Long.class)).isZero();
    }

    @Test
    void aRowClaimedByADeadInstanceIsPickedUpAgainAfterTheLockExpires() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        push(anna, centerA, "k1");
        jdbc.update("UPDATE push_outbox SET status = 'SENDING', attempts = 1, locked_until = now() + interval '5 minutes'");
        assertThat(processor.runOnce()).isZero();
        jdbc.update("UPDATE push_outbox SET locked_until = now() - interval '1 second'");
        assertThat(processor.runOnce()).isEqualTo(1);
    }

    @Test
    void aSharedBrowserMovesToTheNextStudentAndTheFirstOnesPendingMessagesAreDropped() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        push(anna, centerA, "k1");
        subscribe(bob, "a", FCM).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT student_id FROM push_subscriptions", UUID.class)).isEqualTo(bob.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_outbox", Long.class)).isZero();
        push(anna, centerA, "k2");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_outbox", Long.class)).isZero();
        push(bob, centerA, "k2");
        assertThat(processor.runOnce()).isEqualTo(1);
    }

    @Test
    void unsubscribingStopsPushAndOnlyTheOwnerCanDoIt() throws Exception {
        subscribe(anna, "a", FCM).andExpect(status().isNoContent());
        // Em khác (hay trung tâm khác) không huỷ được đăng ký của anna.
        unsubscribe(bob, "a", FCM).andExpect(status().isNoContent());
        unsubscribe(anna, "b", FCM).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscriptions", Long.class)).isEqualTo(1);
        unsubscribe(anna, "a", FCM).andExpect(status().isNoContent());
        unsubscribe(anna, "a", FCM).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscriptions", Long.class)).isZero();
        push(anna, centerA, "k1");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_outbox", Long.class)).isZero();
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private void push(StudentFixtures.Browser student, UUID center, String key) {
        tx.execute(s -> notifications.push(student.studentId(), center, InAppNotifications.Kind.RANK_UP, Map.of("from", 4, "to", 1), key));
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions subscribe(StudentFixtures.Browser by, String suffix, String endpoint) throws Exception {
        String key = WebPushCrypto.base64Url(WebPushCrypto.encodePublic(browser.getPublic()));
        return mvc.perform(put("/api/student/push/subscription").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.createObjectNode().put("endpoint", endpoint).set("keys", json.createObjectNode().put("p256dh", key).put("auth", WebPushCrypto.base64Url(auth))).toString()));
    }

    private ResultActions owned(StudentFixtures.Browser by, String suffix, String endpoint) throws Exception {
        return mvc.perform(post("/api/student/push/status").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.createObjectNode().put("endpoint", endpoint).toString()));
    }

    private ResultActions unsubscribe(StudentFixtures.Browser by, String suffix, String endpoint) throws Exception {
        return mvc.perform(delete("/api/student/push/subscription").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.createObjectNode().put("endpoint", endpoint).toString()));
    }
}
