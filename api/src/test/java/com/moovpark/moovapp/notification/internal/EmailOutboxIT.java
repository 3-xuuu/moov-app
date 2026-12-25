package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.OutgoingEmail;
import com.moovpark.moovapp.testsupport.RecordingEmailSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class EmailOutboxIT {

    @Autowired
    EmailOutbox outbox;
    @Autowired
    EmailOutboxProcessor processor;
    @Autowired
    RecordingEmailSender sender;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    EmailTemplates templates;
    @Autowired
    EmailOutboxPurger purger;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM email_outbox");
        sender.reset();
    }

    @Test
    void enqueueOutsideATransactionIsRefused() {
        assertThatThrownBy(() -> outbox.enqueue("a@example.com", "welcome", "vi", Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void rolledBackTransactionLeavesNoEmail() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            outbox.enqueue("a@example.com", "welcome", "vi", Map.of());
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(count("1 = 1")).isZero();
    }

    @Test
    void committedEmailIsSentOnceWithItsParams() {
        enqueue("  Parent@Example.com ", Map.of("link", "https://abc.app.moovpark.com/verify?t=x"));

        assertThat(processor.runOnce()).isEqualTo(1);
        assertThat(processor.runOnce()).isZero();

        List<OutgoingEmail> sent = sender.sent();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).to()).isEqualTo("parent@example.com");
        assertThat(sent.get(0).template()).isEqualTo("welcome");
        assertThat(sent.get(0).params()).containsEntry("link", "https://abc.app.moovpark.com/verify?t=x");
        assertThat(count("status = 'SENT' AND sent_at IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void failedSendIsRetriedLaterWithBackoff() {
        enqueue("a@example.com", Map.of());
        sender.failWith(new IOException("smtp down"));

        assertThat(processor.runOnce()).isZero();

        assertThat(count("status = 'PENDING' AND attempts = 1 AND next_attempt_at > now() + interval '1 minute' AND last_error LIKE '%IOException%'"))
                .isEqualTo(1);
        // chưa tới hạn thử lại: không gửi lại ngay
        sender.reset();
        assertThat(processor.runOnce()).isZero();
        jdbc.update("UPDATE email_outbox SET next_attempt_at = now() - interval '1 second'");
        assertThat(processor.runOnce()).isEqualTo(1);
    }

    @Test
    void emailGivesUpAfterTheMaximumAttempts() {
        enqueue("a@example.com", Map.of());
        jdbc.update("UPDATE email_outbox SET attempts = ?", EmailOutboxProcessor.MAX_ATTEMPTS - 1);
        sender.failWith(new IOException("smtp down"));

        processor.runOnce();

        assertThat(count("status = 'FAILED' AND attempts = " + EmailOutboxProcessor.MAX_ATTEMPTS)).isEqualTo(1);
        sender.reset();
        jdbc.update("UPDATE email_outbox SET next_attempt_at = now() - interval '1 second'");
        assertThat(processor.runOnce()).isZero();
    }

    @Test
    void emailClaimedByACrashedWorkerIsPickedUpAgain() {
        enqueue("a@example.com", Map.of());
        jdbc.update("UPDATE email_outbox SET status = 'SENDING', locked_until = now() - interval '1 second'");

        assertThat(processor.runOnce()).isEqualTo(1);
    }

    @Test
    void emailBeingSentByAnotherWorkerIsLeftAlone() {
        enqueue("a@example.com", Map.of());
        jdbc.update("UPDATE email_outbox SET status = 'SENDING', locked_until = now() + interval '5 minutes'");

        assertThat(processor.runOnce()).isZero();
    }

    @Test
    void concurrentWorkersNeverSendTheSameEmailTwice() throws Exception {
        int total = 45; // hơn 2 lượt BATCH_SIZE, để hai worker phải chia nhau
        for (int i = 0; i < total; i++) {
            enqueue("user" + i + "@example.com", Map.of("n", i));
        }
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Future<?>> workers = java.util.stream.IntStream.range(0, 3)
                .mapToObj(i -> pool.submit(() -> {
                    while (processor.runOnce() > 0) {
                        // chạy tới khi hết việc
                    }
                })).collect(java.util.stream.Collectors.toList());
        for (Future<?> worker : workers) {
            worker.get();
        }
        pool.shutdown();

        assertThat(sender.sent()).hasSize(total);
        assertThat(sender.sent().stream().map(OutgoingEmail::id).distinct()).hasSize(total);
        assertThat(count("status = 'SENT'")).isEqualTo(total);
    }

    @Test
    void activationCodeIsEncryptedAtRestRevealedForSendingAndRenderedEscaped() {
        Map<String, Object> params = Map.of("centerName", "Lớp <b>Vui</b> & Bạn", "courseTitle", "Starters <i>A1</i>",
                "code", "ABCD-EFGH-JKLM-NPQR", "activateUrl", "https://center-a.app.moovpark.com/activate");
        tx.executeWithoutResult(s -> outbox.enqueue("parent@example.com", EmailOutbox.CODE_TEMPLATE, "vi", params));

        String stored = jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class);
        assertThat(stored).contains("enc:").doesNotContain("ABCD").doesNotContain("EFGH");

        assertThat(processor.runOnce()).isEqualTo(1);
        OutgoingEmail email = sender.sent().getFirst();
        assertThat(email.params()).containsEntry("code", "ABCD-EFGH-JKLM-NPQR");
        // Giải mã chỉ trong bộ nhớ: dòng trong DB vẫn là bản mã.
        assertThat(jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class)).doesNotContain("ABCD");

        for (String locale : List.of("vi", "en")) {
            EmailTemplates.Rendered rendered = templates.render(new OutgoingEmail(email.id(), email.to(), email.template(), locale, email.params()));
            // Tiêu đề không chứa tên trung tâm hay tên khoá (người dùng nhập, và là header thư).
            assertThat(rendered.subject()).doesNotContain("Vui").doesNotContain("ABCD").doesNotContain("A1");
            assertThat(rendered.html()).contains("ABCD-EFGH-JKLM-NPQR")
                    .contains("href=\"https://center-a.app.moovpark.com/activate?code=ABCDEFGHJKLMNPQR\"")
                    .contains("Lớp &lt;b&gt;Vui&lt;/b&gt; &amp; Bạn").doesNotContain("<b>Vui</b>")
                    .contains("Starters &lt;i&gt;A1&lt;/i&gt;").doesNotContain("<i>A1</i>")
                    .doesNotContain("Tên trung tâm do trung tâm tự đặt, Moov không xác minh.")
                    .doesNotContain("The center name is set by the center itself; Moov does not verify it.");
        }
    }

    @Test
    void sentActivationCodeEmailsAreDeletedAfterAnHourAndStaleUnsentOnesAfterADay() {
        Map<String, Object> params = Map.of("centerName", "A", "code", "ABCD-EFGH-JKLM-NPQR", "activateUrl", "https://a.app.moovpark.com/activate");
        tx.executeWithoutResult(s -> {
            outbox.enqueue("sent-old@example.com", EmailOutbox.CODE_TEMPLATE, "vi", params);
            outbox.enqueue("sent-new@example.com", EmailOutbox.CODE_TEMPLATE, "vi", params);
            outbox.enqueue("stuck@example.com", EmailOutbox.CODE_TEMPLATE, "vi", params);
            outbox.enqueue("fresh@example.com", EmailOutbox.CODE_TEMPLATE, "vi", params);
            outbox.enqueue("other@example.com", "welcome", "vi", Map.of());
        });
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '2 hours' WHERE to_email = 'sent-old@example.com'");
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '5 minutes' WHERE to_email = 'sent-new@example.com'");
        jdbc.update("UPDATE email_outbox SET status = 'FAILED', created_at = now() - interval '2 days' WHERE to_email = 'stuck@example.com'");

        purger.purge();

        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox ORDER BY to_email", String.class))
                .containsExactly("fresh@example.com", "other@example.com", "sent-new@example.com");
    }

    @Test
    void parentPinOtpAndWeeklyReportEmailsAreCleanedLikeTheOtherFamilyMail() {
        tx.executeWithoutResult(s -> {
            outbox.enqueue("a@example.com", EmailOutbox.PARENT_PIN_OTP_TEMPLATE, "vi", Map.of("code", "123456", "minutes", 5));
            outbox.enqueue("b@example.com", EmailOutbox.WEEKLY_REPORT_TEMPLATE, "vi", Map.of("centerName", "B", "minutes", 1));
            outbox.enqueue("c@example.com", EmailOutbox.PARENT_PIN_OTP_TEMPLATE, "vi", Map.of("code", "654321", "minutes", 5));
        });
        assertThat(jdbc.queryForObject("SELECT payload->>'code' FROM email_outbox WHERE to_email = 'a@example.com'", String.class)).startsWith("enc:"); // mã đặt PIN được mã hoá
        jdbc.update("UPDATE email_outbox SET created_at = now() - interval '11 minutes' WHERE to_email = 'a@example.com'"); // quá 10 phút: xoá như OTP đăng nhập
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '2 hours' WHERE to_email = 'b@example.com'"); // báo cáo đã gửi từ 2 giờ trước
        // Mã được đặt sống 20 phút thì thư 11 phút tuổi vẫn còn việc: SMTP lỗi vài phút đầu thì còn gửi lại được.
        try {
            jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'student.otp_minutes'");
            purger.purge();
            assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox ORDER BY to_email", String.class)).containsExactly("a@example.com", "c@example.com");
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'student.otp_minutes'");
        }
        purger.purge();
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox", String.class)).containsExactly("c@example.com");
    }

    @Test
    void theAiPayLinkIsEncryptedAtRestAndCleanedAfterAnHourLikeOtherFamilyMail() {
        tx.executeWithoutResult(s -> {
            outbox.enqueue("a@example.com", EmailOutbox.AI_PAY_LINK_TEMPLATE, "vi", Map.of("payUrl", "https://app.moovpark.com/pay/ai/SECRETTOKEN", "credits", 300, "amountVnd", 219000, "price", "219000 đồng", "centerName", "B", "hours", 24));
            outbox.enqueue("b@example.com", EmailOutbox.AI_PAY_LINK_TEMPLATE, "vi", Map.of("payUrl", "https://app.moovpark.com/pay/ai/OTHERTOKEN", "credits", 100, "amountVnd", 79000, "price", "79000 đồng", "centerName", "B", "hours", 24));
        });
        String stored = jdbc.queryForObject("SELECT payload->>'payUrl' FROM email_outbox WHERE to_email = 'a@example.com'", String.class);
        assertThat(stored).startsWith("enc:").doesNotContain("SECRETTOKEN");
        assertThat(outbox.revealValue("payUrl", stored)).isEqualTo("https://app.moovpark.com/pay/ai/SECRETTOKEN");
        assertThat(EmailOutbox.STAFF_TOKEN_TEMPLATES).doesNotContain(EmailOutbox.AI_PAY_LINK_TEMPLATE); // dọn theo luật thư gia đình, không theo luật token nhân sự
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '2 hours' WHERE to_email = 'a@example.com'");
        purger.purge();
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox", String.class)).containsExactly("b@example.com");
    }

    @Test
    void sentCourseExpiringEmailsAreDeletedAfterAnHourToo() {
        Map<String, Object> params = Map.of("courseTitle", "A", "centerName", "B", "daysLeft", 3, "accessEnd", "01/12/2026", "activateUrl", "https://a.app.moovpark.com/activate");
        tx.executeWithoutResult(s -> {
            outbox.enqueue("parent-old@example.com", EmailOutbox.EXPIRY_TEMPLATE, "vi", params);
            outbox.enqueue("parent-new@example.com", EmailOutbox.EXPIRY_TEMPLATE, "vi", params);
        });
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '2 hours' WHERE to_email = 'parent-old@example.com'");
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '5 minutes' WHERE to_email = 'parent-new@example.com'");

        purger.purge();

        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox", String.class)).containsExactly("parent-new@example.com");
    }

    /**
     * Token trong link đặt mật khẩu, quên mật khẩu và mời giáo viên sống 24 giờ (7 ngày với lời mời), mà staff_tokens chỉ lưu
     * hash: nếu payload giữ link rõ thì ai đọc được DB, bản sao lưu hay replica chiếm được tài khoản (kể cả Moov admin).
     */
    @Test
    void staffTokenLinksAreEncryptedAtRestAndStillSentIntact() {
        String link = "https://app.moovpark.com/set-password?token=SECRETTOKEN123";
        tx.executeWithoutResult(s -> {
            outbox.enqueue("a@example.com", "password-reset", "vi", Map.of("fullName", "A", "resetUrl", link));
            outbox.enqueue("b@example.com", "owner-welcome", "vi", Map.of("fullName", "B", "centerName", "C", "centerUrl", "https://c.app.moovpark.com/admin", "setPasswordUrl", link));
            outbox.enqueue("c@example.com", "admin-welcome", "vi", Map.of("fullName", "C", "setPasswordUrl", link));
            outbox.enqueue("d@example.com", "teacher-invite", "vi", Map.of("inviterName", "D", "centerName", "C", "centerUrl", "https://c.app.moovpark.com/admin", "acceptUrl", link));
        });

        assertThat(jdbc.queryForList("SELECT payload::text FROM email_outbox", String.class))
                .hasSize(4).allSatisfy(stored -> assertThat(stored).contains("enc:").doesNotContain("SECRETTOKEN").doesNotContain("set-password"));

        while (processor.runOnce() > 0) {
            // gửi hết
        }
        assertThat(sender.sent()).hasSize(4).allSatisfy(email -> {
            String url = String.valueOf(email.params().getOrDefault("resetUrl", email.params().getOrDefault("setPasswordUrl", email.params().get("acceptUrl"))));
            assertThat(url).isEqualTo(link);
        });
        // Bản trong DB vẫn là bản mã sau khi gửi.
        assertThat(jdbc.queryForList("SELECT payload::text FROM email_outbox", String.class)).allSatisfy(stored -> assertThat(stored).doesNotContain("SECRETTOKEN"));
        // Giá trị không mã hoá (dòng cũ trước thay đổi này) vẫn đọc được.
        assertThat(outbox.revealValue("resetUrl", "https://x/y?token=old")).isEqualTo("https://x/y?token=old");
    }

    /** Dòng có bản mã không giải mã được (sai khoá sau khi khôi phục DB) không được chặn thư của người khác. */
    @Test
    void aRowThatCannotBeDecryptedFailsAloneAndDoesNotBlockTheQueue() {
        tx.executeWithoutResult(s -> outbox.enqueue("bad@example.com", "password-reset", "vi", Map.of("fullName", "Bad", "resetUrl", "https://app.moovpark.com/set-password?token=x")));
        jdbc.update("UPDATE email_outbox SET payload = jsonb_set(payload, '{resetUrl}', '\"enc:AAAAAAAAAAAAAAAAAAAAAAAA\"') WHERE to_email = 'bad@example.com'");
        tx.executeWithoutResult(s -> outbox.enqueue("good@example.com", "password-reset", "vi", Map.of("fullName", "Good", "resetUrl", "https://app.moovpark.com/set-password?token=y")));

        assertThat(processor.runOnce()).isEqualTo(1);

        assertThat(sender.sent()).extracting(OutgoingEmail::to).containsExactly("good@example.com");
        assertThat(jdbc.queryForObject("SELECT status FROM email_outbox WHERE to_email = 'bad@example.com'", String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT status FROM email_outbox WHERE to_email = 'good@example.com'", String.class)).isEqualTo("SENT");
        assertThat(processor.runOnce()).as("dòng hỏng không được nhận lại").isZero();
    }

    @Test
    void sentStaffTokenEmailsAreDeletedAfterAnHourAndStaleUnsentOnesAfterADay() {
        tx.executeWithoutResult(s -> {
            for (String template : EmailOutbox.STAFF_TOKEN_TEMPLATES) {
                outbox.enqueue("old-" + template + "@example.com", template, "vi", Map.of());
                outbox.enqueue("new-" + template + "@example.com", template, "vi", Map.of());
                outbox.enqueue("stuck-" + template + "@example.com", template, "vi", Map.of());
            }
            outbox.enqueue("register-existing@example.com", "register-existing", "vi", Map.of());
        });
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '2 hours' WHERE to_email LIKE 'old-%'");
        jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = now() - interval '5 minutes' WHERE to_email LIKE 'new-%'");
        jdbc.update("UPDATE email_outbox SET status = 'FAILED', created_at = now() - interval '2 days' WHERE to_email LIKE 'stuck-%'");

        purger.purge();

        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox ORDER BY to_email", String.class))
                .allSatisfy(email -> assertThat(email).matches("new-.*|register-existing@example.com"))
                .hasSize(EmailOutbox.STAFF_TOKEN_TEMPLATES.size() + 1);
    }

    private void enqueue(String to, Map<String, Object> params) {
        tx.executeWithoutResult(s -> outbox.enqueue(to, "welcome", "vi", params));
    }

    private int count(String where) {
        return jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE " + where, Integer.class);
    }
}
