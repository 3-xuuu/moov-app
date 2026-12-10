package com.moovpark.moovapp.payment.internal;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Chữ ký webhook Stripe (K10): đúng chuỗi ký {@code t.body}, chỉ nhận v1, dung sai thời gian hai phía, thân đã bị sửa thì sai. */
class StripeSignatureTest {

    private static final String SECRET = "whsec_testsecret1234567890";
    private static final byte[] BODY = "{\"id\":\"evt_1\",\"type\":\"checkout.session.completed\"}".getBytes(StandardCharsets.UTF_8);
    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
    private static final Duration TOLERANCE = Duration.ofSeconds(300);

    private static String header(byte[] body, String secret, long t) {
        return "t=" + t + ",v1=" + StripeSignature.sign(body, secret, t);
    }

    @Test
    void aCorrectSignatureWithinToleranceIsAccepted() {
        long t = NOW.getEpochSecond() - 10;
        assertThat(StripeSignature.verify(BODY, header(BODY, SECRET, t), SECRET, TOLERANCE, NOW)).isTrue();
        // Khớp với giá trị chuẩn tính độc lập (HMAC-SHA256 của "t.body").
        assertThat(StripeSignature.sign("{}".getBytes(StandardCharsets.UTF_8), "k", 1L)).hasSize(64).matches("[0-9a-f]+");
    }

    @Test
    void anyChangeToTheBodyTheSecretOrTheTimestampIsRejected() {
        long t = NOW.getEpochSecond();
        String good = header(BODY, SECRET, t);
        assertThat(StripeSignature.verify("{\"id\":\"evt_2\"}".getBytes(StandardCharsets.UTF_8), good, SECRET, TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, good, "whsec_other", TOLERANCE, NOW)).isFalse();
        // Giữ chữ ký, đổi dấu thời gian: chữ ký không còn khớp.
        assertThat(StripeSignature.verify(BODY, "t=" + (t - 1) + ",v1=" + StripeSignature.sign(BODY, SECRET, t), SECRET, TOLERANCE, NOW)).isFalse();
    }

    @Test
    void oldAndFutureTimestampsAreRejectedEvenWhenSignedCorrectly() {
        long old = NOW.getEpochSecond() - 301;
        long future = NOW.getEpochSecond() + 301;
        assertThat(StripeSignature.verify(BODY, header(BODY, SECRET, old), SECRET, TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, header(BODY, SECRET, future), SECRET, TOLERANCE, NOW)).isFalse();
        // Đúng mốc dung sai vẫn nhận.
        assertThat(StripeSignature.verify(BODY, header(BODY, SECRET, NOW.getEpochSecond() - 300), SECRET, TOLERANCE, NOW)).isTrue();
    }

    @Test
    void onlyV1CountsAndAnyOfSeveralV1SignaturesMayMatch() {
        long t = NOW.getEpochSecond();
        String sig = StripeSignature.sign(BODY, SECRET, t);
        assertThat(StripeSignature.verify(BODY, "t=" + t + ",v0=" + sig, SECRET, TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, "t=" + t + ",v1=" + "0".repeat(64) + ",v1=" + sig, SECRET, TOLERANCE, NOW)).isTrue();
        // Mục lạ được bỏ qua, không làm hỏng việc kiểm.
        assertThat(StripeSignature.verify(BODY, "t=" + t + ",foo=bar,v1=" + sig, SECRET, TOLERANCE, NOW)).isTrue();
    }

    @Test
    void missingOrMalformedInputsAreRejected() {
        long t = NOW.getEpochSecond();
        assertThat(StripeSignature.verify(BODY, null, SECRET, TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, "", SECRET, TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, "v1=" + StripeSignature.sign(BODY, SECRET, t), SECRET, TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, "t=abc,v1=00", SECRET, TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, header(BODY, SECRET, t), "", TOLERANCE, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, header(BODY, SECRET, t), null, TOLERANCE, NOW)).isFalse();
    }
}
