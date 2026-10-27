package com.moovpark.moovapp.platform;

import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class RateLimiterIT {

    private static final Duration WINDOW = Duration.ofMinutes(10);

    @Autowired
    RateLimiter limiter;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM rate_limits");
    }

    @Test
    void allowsUpToTheLimitThenBlocks() {
        assertThat(limiter.tryAcquire("k", 3, WINDOW)).isTrue();
        assertThat(limiter.tryAcquire("k", 3, WINDOW)).isTrue();
        assertThat(limiter.tryAcquire("k", 3, WINDOW)).isTrue();
        assertThat(limiter.tryAcquire("k", 3, WINDOW)).isFalse();
        assertThat(limiter.tryAcquire("k", 3, WINDOW)).isFalse();
    }

    @Test
    void keysAreIndependent() {
        assertThat(limiter.tryAcquire("a", 1, WINDOW)).isTrue();
        assertThat(limiter.tryAcquire("a", 1, WINDOW)).isFalse();
        assertThat(limiter.tryAcquire("b", 1, WINDOW)).isTrue();
    }

    @Test
    void counterResetsWhenTheWindowHasPassed() {
        limiter.tryAcquire("k", 1, WINDOW);
        assertThat(limiter.tryAcquire("k", 1, WINDOW)).isFalse();

        jdbc.update("UPDATE rate_limits SET window_start = now() - interval '11 minutes'");

        assertThat(limiter.tryAcquire("k", 1, WINDOW)).isTrue();
        assertThat(jdbc.queryForObject("SELECT hits FROM rate_limits", Integer.class)).isEqualTo(1);
    }

    @Test
    void checkThrowsTooManyRequests() {
        limiter.check("k", 1, WINDOW);

        assertThatThrownBy(() -> limiter.check("k", 1, WINDOW))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(429);
                    assertThat(e.code()).isEqualTo("RATE_LIMITED");
                });
    }

    @Test
    void concurrentRequestsAreCountedExactly() throws Exception {
        int limit = 10;
        int threads = 40;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return limiter.tryAcquire("hot", limit, WINDOW);
            }));
        }
        start.countDown();
        long allowed = 0;
        for (Future<Boolean> r : results) {
            allowed += r.get() ? 1 : 0;
        }
        pool.shutdown();

        assertThat(allowed).isEqualTo(limit);
    }

    @Test
    void sensitiveKeysAreStoredHashed() {
        String key = RateLimiter.key("login:email", "owner@example.com");

        assertThat(key).startsWith("login:email:").doesNotContain("owner@example.com").hasSize("login:email:".length() + 64);
        assertThat(RateLimiter.key("login:email", "owner@example.com")).isEqualTo(key);
        assertThat(RateLimiter.key("login:email", "other@example.com")).isNotEqualTo(key);
    }
}
