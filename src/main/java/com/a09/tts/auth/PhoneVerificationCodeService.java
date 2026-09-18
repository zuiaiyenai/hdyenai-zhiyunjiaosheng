package com.a09.tts.auth;

import com.a09.tts.api.AuthenticationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Service
public class PhoneVerificationCodeService {
    public static final String PHONE_REGEX = "^1[3-9][0-9]{9}$";

    private static final String CODE_KEY_PREFIX = "zjys:auth:phone:code:";
    private static final String COOLDOWN_KEY_PREFIX = "zjys:auth:phone:cooldown:";
    private static final Pattern PHONE_PATTERN = Pattern.compile(PHONE_REGEX);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DefaultRedisScript<Long> VERIFY_AND_DELETE = new DefaultRedisScript<>(
            "local code = redis.call('get', KEYS[1]); " +
                    "if not code then return 0 end; " +
                    "if code ~= ARGV[1] then return -1 end; " +
                    "redis.call('del', KEYS[1]); return 1",
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final long codeTtlSeconds;
    private final long cooldownSeconds;

    public PhoneVerificationCodeService(StringRedisTemplate redisTemplate,
                                        @Value("${auth.phone.code-ttl-seconds:120}") long codeTtlSeconds,
                                        @Value("${auth.phone.cooldown-seconds:60}") long cooldownSeconds) {
        this.redisTemplate = redisTemplate;
        this.codeTtlSeconds = codeTtlSeconds;
        this.cooldownSeconds = cooldownSeconds;
    }

    public IssuedCode issue(String rawPhone) {
        String phone = normalizeAndValidate(rawPhone);
        Boolean firstRequest = redisTemplate.opsForValue().setIfAbsent(
                COOLDOWN_KEY_PREFIX + phone, "1", cooldownSeconds, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(firstRequest)) {
            throw new AuthenticationException(HttpStatus.TOO_MANY_REQUESTS,
                    "PHONE_CODE_RATE_LIMITED", "验证码发送过于频繁，请稍后再试");
        }
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        redisTemplate.opsForValue().set(
                CODE_KEY_PREFIX + phone, code, codeTtlSeconds, TimeUnit.SECONDS);
        return new IssuedCode(code, codeTtlSeconds);
    }

    public boolean verifyAndConsume(String rawPhone, String code) {
        String phone = normalizeAndValidate(rawPhone);
        if (code == null || !code.matches("[0-9]{6}")) {
            return false;
        }
        Long result = redisTemplate.execute(VERIFY_AND_DELETE,
                Collections.singletonList(CODE_KEY_PREFIX + phone), code);
        return Long.valueOf(1L).equals(result);
    }

    public String normalizeAndValidate(String rawPhone) {
        String phone = rawPhone == null ? "" : rawPhone.trim();
        if (!PHONE_PATTERN.matcher(phone).matches()) {
            throw new AuthenticationException(HttpStatus.BAD_REQUEST,
                    "PHONE_INVALID", "手机号格式错误");
        }
        return phone;
    }

    public record IssuedCode(String code, long expiresInSeconds) {
    }
}
