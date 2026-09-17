package com.a09.tts.security;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

@Component
public class RefreshRateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RefreshRateLimiter.class);
    private static final String KEY_PREFIX = "zjys:rate:refresh:";

    private final MeterRegistry meterRegistry;

    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    @Autowired(required = false)
    @Qualifier("fixedWindowRateLimitScript")
    private RedisScript<List> rateLimitScript;

    @Value("${app.redis.enabled:false}")
    private boolean redisEnabled;

    @Value("${app.security.refresh-rate-limit.enabled:true}")
    private boolean enabled;

    @Value("${app.security.refresh-rate-limit.ip-max-requests:60}")
    private int ipMaxRequests;

    @Value("${app.security.refresh-rate-limit.token-max-requests:10}")
    private int tokenMaxRequests;

    @Value("${app.security.refresh-rate-limit.window:1m}")
    private Duration window;

    @Value("${app.security.refresh-rate-limit.fallback-max-entries:10000}")
    private int fallbackMaxEntries;

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private LongSupplier clock = System::currentTimeMillis;

    public RefreshRateLimiter(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @PostConstruct
    void validateConfiguration() {
        if (ipMaxRequests < 1 || tokenMaxRequests < 1
                || window == null || window.isZero() || window.isNegative()
                || fallbackMaxEntries < 2) {
            throw new IllegalArgumentException("刷新令牌限流配置必须为正数");
        }
    }

    public Decision check(String clientIp, String rawRefreshToken) {
        if (!enabled) {
            return Decision.allowed("disabled");
        }
        Decision ipDecision = checkBucket("ip", fingerprint(normalizeIp(clientIp)), ipMaxRequests);
        if (!ipDecision.allowed() || rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return ipDecision;
        }
        return checkBucket("token", fingerprint(rawRefreshToken), tokenMaxRequests);
    }

    void configureForTest(int ipMaxRequests, int tokenMaxRequests, Duration window,
                          int fallbackMaxEntries, LongSupplier clock) {
        this.enabled = true;
        this.redisEnabled = false;
        this.ipMaxRequests = ipMaxRequests;
        this.tokenMaxRequests = tokenMaxRequests;
        this.window = window;
        this.fallbackMaxEntries = fallbackMaxEntries;
        this.clock = clock;
    }

    private Decision checkBucket(String scope, String identity, int maxRequests) {
        String key = scope + ":" + identity;
        if (redisEnabled && redisTemplate != null && rateLimitScript != null) {
            try {
                List<?> result = redisTemplate.execute(rateLimitScript,
                        List.of(KEY_PREFIX + key),
                        Integer.toString(maxRequests), Long.toString(window.toMillis()));
                if (result == null || result.size() != 3) {
                    throw new IllegalStateException("Redis 返回了无效的刷新限流结果");
                }
                boolean allowed = Long.parseLong(result.get(0).toString()) == 1;
                long ttlMillis = Long.parseLong(result.get(2).toString());
                return decision(allowed,
                        Duration.ofMillis(ttlMillis > 0 ? ttlMillis : window.toMillis()),
                        scope, "redis");
            } catch (RuntimeException exception) {
                meterRegistry.counter("fctts.rate.limit.degraded",
                        "scope", "refresh_" + scope).increment();
                log.warn("Redis 刷新令牌限流不可用，切换到有界进程内限流");
            }
        }
        return checkLocal(key, maxRequests, scope);
    }

    private Decision checkLocal(String key, int maxRequests, String scope) {
        long now = clock.getAsLong();
        Window current = windows.get(key);
        if (current == null && windows.size() >= fallbackMaxEntries) {
            windows.entrySet().removeIf(entry -> now - entry.getValue().startedAt >= window.toMillis());
            if (windows.size() >= fallbackMaxEntries) {
                return decision(false, window, scope, "local_fallback_capacity");
            }
        }
        Window updated = windows.compute(key, (ignored, previous) -> {
            if (previous == null || now - previous.startedAt >= window.toMillis()) {
                return new Window(now, 1);
            }
            return new Window(previous.startedAt, previous.count + 1);
        });
        long remaining = Math.max(1, window.toMillis() - (now - updated.startedAt));
        return decision(updated.count <= maxRequests, Duration.ofMillis(remaining),
                scope, "local_fallback");
    }

    private Decision decision(boolean allowed, Duration retryAfter, String scope, String backend) {
        if (!allowed) {
            meterRegistry.counter("fctts.rate.limit.rejected",
                    "scope", "refresh_" + scope, "backend", backend).increment();
        }
        return new Decision(allowed, retryAfter, backend);
    }

    private String normalizeIp(String clientIp) {
        return clientIp == null || clientIp.isBlank()
                ? "unknown" : clientIp.trim().toLowerCase();
    }

    private String fingerprint(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("无法创建刷新令牌限流键", exception);
        }
    }

    private record Window(long startedAt, int count) {
    }

    public record Decision(boolean allowed, Duration retryAfter, String backend) {
        private static Decision allowed(String backend) {
            return new Decision(true, Duration.ZERO, backend);
        }
    }
}
