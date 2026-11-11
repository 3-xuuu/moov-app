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
        Map<String, Object> params = Map.of("centerName", "Lớp <b>Vui</b> & Bạn", "code", "ABCD-EFGH-JKLM-NPQR",
                "activateUrl", "https://center-a.app.moovpark.com/activate");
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
            // Tiêu đề không chứa tên trung tâm (người dùng nhập, và là header thư).
            assertThat(rendered.subject()).doesNotContain("Vui").doesNotContain("ABCD");
            assertThat(rendered.html()).contains("ABCD-EFGH-JKLM-NPQR")
                    .contains("href=\"https://center-a.app.moovpark.com/activate?code=ABCDEFGHJKLMNPQR\"")
                    .contains("Lớp &lt;b&gt;Vui&lt;/b&gt; &amp; Bạn").doesNotContain("<b>Vui</b>");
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

    private void enqueue(String to, Map<String, Object> params) {
        tx.executeWithoutResult(s -> outbox.enqueue(to, "welcome", "vi", params));
    }

    private int count(String where) {
        return jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE " + where, Integer.class);
    }
}
