package com.moovpark.moovapp.shared;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionConfigGuardTest {

    private static final String DEV_PII = "ZGV2LW9ubHktcGlpLWtleS1kZXYtb25seS1waWkta2V5LTAx";
    private static final String REAL_PII = "dGVzdC1vbmx5LXBpaS1rZXktdGVzdC1vbmx5LXBpaS1rZXk=";

    private static MockEnvironment prod() {
        return new MockEnvironment()
                .withProperty("moovapp.auth.jwt-secret", "a-long-random-secret-a-long-random-secret")
                .withProperty("moovapp.pii.key", REAL_PII)
                .withProperty("moovapp.email.sender", "smtp");
    }

    private static final String DEV_VAPID_PUBLIC = "BKazDLMQqIenKE0ThE0avgdPiB3NxSTDCtoSAmd_NZ9UB6ywgx6mUV-rlBKB1krh1yg80-ridm5kdiQVqVwz9T8";
    private static final String DEV_VAPID_PRIVATE = "i336GMng9MVQPEjUvs0C1ZUzawm8plobpWn1imvUiAg";

    /** Web push (B26): trống cả hai là chủ ý (tắt); một nửa cặp, khoá dev công khai trong git, hay sender log đều bị chặn. */
    @Test
    void vapidKeysMustBeAPairAndNeverTheDevPairOutsideTheDevProfile() {
        assertThat(new ProductionConfigGuard(prod()).problems()).isEmpty();
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.push.vapid-public-key", "real-public")).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.push.vapid-public-key", "real-public").withProperty("moovapp.push.vapid-private-key", "real-private")).problems()).isEmpty();
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.push.vapid-public-key", DEV_VAPID_PUBLIC).withProperty("moovapp.push.vapid-private-key", "real-private")).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.push.vapid-public-key", "real-public").withProperty("moovapp.push.vapid-private-key", DEV_VAPID_PRIVATE)).problems()).hasSize(1);
        MockEnvironment log = prod().withProperty("moovapp.push.vapid-public-key", "real-public").withProperty("moovapp.push.vapid-private-key", "real-private").withProperty("moovapp.push.sender", "LOG");
        assertThat(new ProductionConfigGuard(log).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(log.withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
    }

    /** Tên miền riêng (C5): bỏ kiểm DNS cho ai cũng "xác minh" được tên miền của người khác, nên chỉ dev và test (có cờ allow-log-senders). */
    @Test
    void skippingTheDnsCheckOfCustomDomainsIsNeverAllowedInProd() {
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.domains.skip-dns-check", "false")).problems()).isEmpty();
        MockEnvironment skip = prod().withProperty("moovapp.domains.skip-dns-check", "true");
        assertThat(new ProductionConfigGuard(skip).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(skip.withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
    }

    /** Kho ảnh Pixabay (C3): bản http cần khoá; bản fake chỉ khi có cờ allow-log-senders. */
    @Test
    void theStockPhotoModeNeedsAKeyForHttpAndIsNeverFakeInProd() {
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.stock.mode", "off")).problems()).isEmpty();
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.stock.mode", "http")).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.stock.mode", "http").withProperty("moovapp.stock.pixabay-key", "real-key")).problems()).isEmpty();
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.stock.mode", "on")).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.stock.mode", "HTTP").withProperty("moovapp.stock.pixabay-key", "k")).problems()).isEmpty();
        MockEnvironment fake = prod().withProperty("moovapp.stock.mode", "fake");
        assertThat(new ProductionConfigGuard(fake).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(fake.withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
    }

    @Test
    void realConfigPasses() {
        assertThat(new ProductionConfigGuard(prod()).problems()).isEmpty();
    }

    @Test
    void devKeysAreRefusedOutsideTheDevProfile() {
        MockEnvironment env = prod()
                .withProperty("moovapp.auth.jwt-secret", "dev-only-jwt-secret-dev-only-jwt-secret")
                .withProperty("moovapp.pii.key", DEV_PII);
        assertThat(new ProductionConfigGuard(env).problems()).hasSize(2);
        assertThatThrownBy(() -> new ProductionConfigGuard(env).check()).isInstanceOf(IllegalStateException.class).hasMessageContaining("MOOV_PII_KEY");
    }

    @Test
    void logSendersAreRefusedUnlessExplicitlyAllowed() {
        MockEnvironment env = prod().withProperty("moovapp.email.sender", "log");
        assertThat(new ProductionConfigGuard(env).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(env.withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
    }

    /** Spring Boot chọn bean bằng @ConditionalOnProperty không phân biệt hoa thường: "LOG" vẫn bật bản in OTP ra log. */
    @Test
    void logSendersAreRefusedInAnyLetterCase() {
        for (String value : new String[] {"LOG", "Log", "lOg"}) {
            MockEnvironment env = prod().withProperty("moovapp.email.sender", value);
            assertThat(new ProductionConfigGuard(env).problems()).as(value).hasSize(1);
        }
    }

    /** Hạn mức OTP theo IP nâng lên cho VM load test: cùng cờ với sender log, không lọt vào prod. */
    @Test
    void raisedOtpIpLimitsAreRefusedUnlessTheLoadTestFlagIsSet() {
        MockEnvironment env = prod().withProperty("moovapp.student-auth.otp-per-ip-per-day", "100000")
                .withProperty("moovapp.student-auth.otp-verify-per-ip-per-quarter-hour", "100000");

        assertThat(new ProductionConfigGuard(env).problems()).hasSize(2);
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.student-auth.otp-per-ip-per-day", "30")).problems()).isEmpty();
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.student-auth.otp-per-ip-per-day", "50")).problems()).as("trong trần cho prod").isEmpty();
        assertThat(new ProductionConfigGuard(env.withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
    }

    /** Deploy tạo lại container api: file ở ổ đĩa container mất, URL ảnh và audio chết mà không có lỗi nào. */
    @Test
    void localStorageIsRefusedUnlessTheLoadTestFlagIsSet() {
        MockEnvironment env = prod().withProperty("moovapp.storage.type", "local");

        assertThat(new ProductionConfigGuard(env).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.storage.type", "LOCAL")).problems()).hasSize(1);
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.storage.type", "gcs")).problems()).isEmpty();
        assertThat(new ProductionConfigGuard(env.withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
    }

    @Test
    void vnpayNeedsARealSecretAndAnIpAllowlistOnceEnabled() {
        // Chưa bật VNPAY (không có tmn-code, hash-secret): không xét gì.
        assertThat(new ProductionConfigGuard(prod()).problems()).isEmpty();

        MockEnvironment on = prod().withProperty("moovapp.vnpay.tmn-code", "ABC12345")
                .withProperty("moovapp.vnpay.hash-secret", "mot-khoa-that-cua-vnpay").withProperty("moovapp.vnpay.ipn-allowed-ips", "113.52.45.78");
        assertThat(new ProductionConfigGuard(on).problems()).isEmpty();

        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.vnpay.tmn-code", "ABC12345")
                .withProperty("moovapp.vnpay.hash-secret", "dev-only-vnpay")
                .withProperty("moovapp.vnpay.ipn-allowed-ips", "1.2.3.4")).problems()).anyMatch(p -> p.contains("VNPAY_HASH_SECRET"));
        assertThat(new ProductionConfigGuard(on.withProperty("moovapp.vnpay.ipn-ip-enforce", "false")).problems())
                .anyMatch(p -> p.contains("VNPAY_IPN_IP_ENFORCE"));
        MockEnvironment noIps = prod().withProperty("moovapp.vnpay.tmn-code", "ABC12345").withProperty("moovapp.vnpay.hash-secret", "mot-khoa-that");
        assertThat(new ProductionConfigGuard(noIps).problems()).anyMatch(p -> p.contains("VNPAY_IPN_ALLOWED_IPS"));
    }

    @Test
    void theAiGatewayIsOffInProdAndRealOnlyOverHttpsWithAKey() {
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.ai.mode", "off")).problems()).isEmpty();
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.ai.mode", "http").withProperty("moovapp.ai.base-url", "https://ai.moovpark.com")
                .withProperty("moovapp.ai.api-key", "khoa-that")).problems()).isEmpty();
        // AI giả chấm điểm học sinh thật bằng số bịa.
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.ai.mode", "FAKE")).problems()).hasSize(1).first().asString().contains("moovapp.ai.mode=fake");
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.ai.mode", "fake").withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
        // Giọng nói và đề bài của học sinh đi qua đường này: phải https và có khoá.
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.ai.mode", "http").withProperty("moovapp.ai.base-url", "http://ai.moovpark.com")
                .withProperty("moovapp.ai.api-key", "k")).problems()).hasSize(1).first().asString().contains("https");
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.ai.mode", "http").withProperty("moovapp.ai.base-url", "https://ai.moovpark.com")).problems())
                .hasSize(1).first().asString().contains("api-key");
        assertThat(new ProductionConfigGuard(prod().withProperty("moovapp.ai.mode", "http").withProperty("moovapp.ai.base-url", "https://ai.moovpark.com")
                .withProperty("moovapp.ai.api-key", "dev-only-key")).problems()).hasSize(1);
    }

    @Test
    void devProfileKeepsItsDefaults() {
        MockEnvironment env = prod().withProperty("moovapp.email.sender", "log").withProperty("moovapp.pii.key", DEV_PII);
        env.setActiveProfiles("dev");
        assertThat(new ProductionConfigGuard(env).problems()).isEmpty();
    }
}
