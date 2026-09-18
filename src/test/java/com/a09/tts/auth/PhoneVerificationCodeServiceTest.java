package com.a09.tts.auth;

import com.a09.tts.api.AuthenticationException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.Collections;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhoneVerificationCodeServiceTest {

    @Test
    void issueStoresSixDigitCodeWithTtlAndCooldown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent("zjys:auth:phone:cooldown:13800138000",
                "1", 60L, TimeUnit.SECONDS)).thenReturn(true);
        PhoneVerificationCodeService service =
                new PhoneVerificationCodeService(redis, 120, 60);

        PhoneVerificationCodeService.IssuedCode issued = service.issue("13800138000");

        assertTrue(issued.code().matches("[0-9]{6}"));
        assertEquals(120, issued.expiresInSeconds());
        verify(values).set(eq("zjys:auth:phone:code:13800138000"),
                matches("[0-9]{6}"), eq(120L), eq(TimeUnit.SECONDS));
    }

    @Test
    void issueRejectsRequestsDuringCooldown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent("zjys:auth:phone:cooldown:13800138000",
                "1", 60L, TimeUnit.SECONDS)).thenReturn(false);
        PhoneVerificationCodeService service =
                new PhoneVerificationCodeService(redis, 120, 60);

        AuthenticationException error = assertThrows(AuthenticationException.class,
                () -> service.issue("13800138000"));

        assertEquals("PHONE_CODE_RATE_LIMITED", error.errorCode());
    }

    @Test
    void successfulVerificationConsumesCodeAtomically() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(),
                eq(Collections.singletonList("zjys:auth:phone:code:13800138000")),
                eq("123456"))).thenReturn(1L);
        PhoneVerificationCodeService service =
                new PhoneVerificationCodeService(redis, 120, 60);

        assertTrue(service.verifyAndConsume("13800138000", "123456"));
    }
}
