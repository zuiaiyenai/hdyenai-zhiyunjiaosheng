package com.a09.tts.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefreshRateLimiterTest {
    @Test
    void limitsIpAndTokenFingerprintsWithoutStoringRawToken() {
        AtomicLong now = new AtomicLong(1_000);
        RefreshRateLimiter limiter = new RefreshRateLimiter(new SimpleMeterRegistry());
        limiter.configureForTest(5, 2, Duration.ofMinutes(1), 100, now::get);

        assertTrue(limiter.check("127.0.0.1", "token-a").allowed());
        assertTrue(limiter.check("127.0.0.1", "token-a").allowed());
        assertFalse(limiter.check("127.0.0.1", "token-a").allowed());
        assertTrue(limiter.check("127.0.0.1", "token-b").allowed());

        now.addAndGet(Duration.ofMinutes(1).toMillis() + 1);
        assertTrue(limiter.check("127.0.0.1", "token-a").allowed());
    }

    @Test
    void ipLimitStopsTokenSpraying() {
        RefreshRateLimiter limiter = new RefreshRateLimiter(new SimpleMeterRegistry());
        limiter.configureForTest(2, 10, Duration.ofMinutes(1), 100, System::currentTimeMillis);

        assertTrue(limiter.check("127.0.0.1", "token-a").allowed());
        assertTrue(limiter.check("127.0.0.1", "token-b").allowed());
        assertFalse(limiter.check("127.0.0.1", "token-c").allowed());
        assertTrue(limiter.check("127.0.0.2", "token-c").allowed());
    }
}
