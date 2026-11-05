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
                .withProperty("moovapp.otp.sender", "zns")
                .withProperty("moovapp.email.sender", "smtp");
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
        MockEnvironment env = prod().withProperty("moovapp.otp.sender", "log").withProperty("moovapp.email.sender", "log");
        assertThat(new ProductionConfigGuard(env).problems()).hasSize(2);
        assertThat(new ProductionConfigGuard(env.withProperty("moovapp.allow-log-senders", "true")).problems()).isEmpty();
    }

    @Test
    void devProfileKeepsItsDefaults() {
        MockEnvironment env = prod().withProperty("moovapp.otp.sender", "log").withProperty("moovapp.pii.key", DEV_PII);
        env.setActiveProfiles("dev");
        assertThat(new ProductionConfigGuard(env).problems()).isEmpty();
    }
}
