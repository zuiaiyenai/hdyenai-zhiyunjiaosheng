package com.a09.tts.auth;

import com.a09.tts.api.AuthenticationException;
import com.a09.tts.pojo.User;
import com.a09.tts.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtUtilTest {
    private final JwtUtil jwtUtil = new JwtUtil();
    private final User user = new User("alice", "unused", Role.ADMIN, UserStatus.ACTIVE);

    @BeforeEach
    void setUp() {
        user.setUserId(42);
        ReflectionTestUtils.setField(jwtUtil, "secretKey", "test-secret-that-is-at-least-32-characters");
        ReflectionTestUtils.setField(jwtUtil, "expirationSeconds", 1800L);
    }

    @Test
    void validAccessTokenCarriesStableIdentityAndRole() {
        CurrentUser parsed = jwtUtil.parseAccessToken(jwtUtil.generateAccessToken(user));
        assertEquals(42, parsed.userId());
        assertEquals("alice", parsed.username());
        assertEquals(Role.ADMIN, parsed.role());
    }

    @Test
    void tamperedAccessTokenIsInvalid() {
        String token = jwtUtil.generateAccessToken(user);
        String[] parts = token.split("\\.");
        char replacement = parts[2].charAt(0) == 'A' ? 'B' : 'A';
        String tampered = parts[0] + "." + parts[1] + "."
                + replacement + parts[2].substring(1);
        AuthenticationException exception = assertThrows(AuthenticationException.class,
                () -> jwtUtil.parseAccessToken(tampered));
        assertEquals("TOKEN_INVALID", exception.errorCode());
    }

    @Test
    void expiredAccessTokenHasMachineReadableErrorCode() {
        String token = jwtUtil.generateAccessToken(user, Instant.now().minusSeconds(3600));
        AuthenticationException exception = assertThrows(AuthenticationException.class,
                () -> jwtUtil.parseAccessToken(token));
        assertEquals("TOKEN_EXPIRED", exception.errorCode());
    }
}
