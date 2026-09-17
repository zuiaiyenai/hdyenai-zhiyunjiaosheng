package com.a09.tts.auth;

import com.a09.tts.api.AuthenticationException;
import com.a09.tts.pojo.User;
import com.a09.tts.security.LoginRateLimiter;
import com.a09.tts.security.PasswordPolicy;
import com.a09.tts.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthenticationServiceTest {
    private final TestUsers users = new TestUsers();
    private final InMemoryRefreshTokenStore refreshTokens = new InMemoryRefreshTokenStore();
    private final LoginRateLimiter limiter = mock(LoginRateLimiter.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final JwtUtil jwtUtil = new JwtUtil();
    private AuthenticationService service;

    @BeforeEach
    void setUp() {
        PasswordPolicy passwordPolicy = new PasswordPolicy(8, 128);
        ReflectionTestUtils.setField(jwtUtil, "secretKey", "test-secret-that-is-at-least-32-characters");
        ReflectionTestUtils.setField(jwtUtil, "expirationSeconds", 1800L);
        service = new AuthenticationService(users, refreshTokens, encoder,
                passwordPolicy, limiter, jwtUtil, 604800L);
    }

    @Test
    void publicRegistrationAlwaysCreatesUserAndRejectsDuplicate() {
        RegisterResponse created = service.register(new RegisterRequest("alice", "Password1"));

        assertEquals(Role.USER, created.role());
        assertEquals(Role.USER, users.findByUsername("alice").orElseThrow().getRole());
        AuthenticationException duplicate = assertThrows(AuthenticationException.class,
                () -> service.register(new RegisterRequest("alice", "Password1")));
        assertEquals("USERNAME_ALREADY_EXISTS", duplicate.errorCode());
    }

    @Test
    void unknownUserAndWrongPasswordHaveSamePublicError() {
        addUser("alice", "CorrectPassword1", Role.USER);

        AuthenticationException unknown = assertThrows(AuthenticationException.class,
                () -> service.login(new LoginRequest("missing", "WrongPassword1"), "127.0.0.1"));
        AuthenticationException wrong = assertThrows(AuthenticationException.class,
                () -> service.login(new LoginRequest("alice", "WrongPassword1"), "127.0.0.1"));

        assertEquals("INVALID_CREDENTIALS", unknown.errorCode());
        assertEquals(unknown.errorCode(), wrong.errorCode());
        assertEquals(unknown.getMessage(), wrong.getMessage());
    }

    @Test
    void blockedLoginDoesNotReadUserStore() {
        when(limiter.isBlocked("127.0.0.1")).thenReturn(true);

        AuthenticationException blocked = assertThrows(AuthenticationException.class,
                () -> service.login(new LoginRequest("alice", "Password1"), "127.0.0.1"));

        assertEquals("LOGIN_RATE_LIMITED", blocked.errorCode());
        assertEquals(0, users.lookupCount);
        verify(limiter, never()).recordFailure(anyString());
    }

    @Test
    void refreshRotatesTokenAndReloadsCurrentRole() {
        User user = addUser("admin-user", "Password1", Role.ADMIN);
        AuthenticationService.TokenPair login = service.login(
                new LoginRequest("admin-user", "Password1"), "127.0.0.1");
        user.setRole(Role.USER);

        AuthenticationService.TokenPair refreshed = service.refresh(login.rawRefreshToken());

        assertNotEquals(login.rawRefreshToken(), refreshed.rawRefreshToken());
        assertEquals(Role.USER, jwtUtil.parseAccessToken(refreshed.response().accessToken()).role());
        AuthenticationException replay = assertThrows(AuthenticationException.class,
                () -> service.refresh(login.rawRefreshToken()));
        assertEquals("REFRESH_TOKEN_INVALID", replay.errorCode());
    }

    @Test
    void refreshCanRotateThroughMultipleGenerations() {
        addUser("alice", "Password1", Role.USER);
        AuthenticationService.TokenPair first = service.login(
                new LoginRequest("alice", "Password1"), "127.0.0.1");

        AuthenticationService.TokenPair second = service.refresh(first.rawRefreshToken());
        AuthenticationService.TokenPair third = service.refresh(second.rawRefreshToken());

        assertNotEquals(first.rawRefreshToken(), second.rawRefreshToken());
        assertNotEquals(second.rawRefreshToken(), third.rawRefreshToken());
    }

    @Test
    void replayRevokesTheReplacementTokenFamily() {
        addUser("alice", "Password1", Role.USER);
        AuthenticationService.TokenPair first = service.login(
                new LoginRequest("alice", "Password1"), "127.0.0.1");
        AuthenticationService.TokenPair second = service.refresh(first.rawRefreshToken());

        assertEquals("REFRESH_TOKEN_INVALID", assertThrows(AuthenticationException.class,
                () -> service.refresh(first.rawRefreshToken())).errorCode());
        assertEquals("REFRESH_TOKEN_INVALID", assertThrows(AuthenticationException.class,
                () -> service.refresh(second.rawRefreshToken())).errorCode());
    }

    @Test
    void replayOnlyRevokesTheCompromisedLoginSession() {
        addUser("alice", "Password1", Role.USER);
        AuthenticationService.TokenPair firstSession = service.login(
                new LoginRequest("alice", "Password1"), "127.0.0.1");
        AuthenticationService.TokenPair secondSession = service.login(
                new LoginRequest("alice", "Password1"), "127.0.0.1");
        AuthenticationService.TokenPair firstReplacement = service.refresh(
                firstSession.rawRefreshToken());

        assertThrows(AuthenticationException.class,
                () -> service.refresh(firstSession.rawRefreshToken()));
        assertThrows(AuthenticationException.class,
                () -> service.refresh(firstReplacement.rawRefreshToken()));
        AuthenticationService.TokenPair secondReplacement = service.refresh(
                secondSession.rawRefreshToken());
        assertNotEquals(secondSession.rawRefreshToken(), secondReplacement.rawRefreshToken());
    }

    @Test
    void logoutRevokesCurrentRefreshToken() {
        addUser("alice", "Password1", Role.USER);
        AuthenticationService.TokenPair login = service.login(
                new LoginRequest("alice", "Password1"), "127.0.0.1");

        service.logout(login.rawRefreshToken());

        assertEquals("REFRESH_TOKEN_INVALID", assertThrows(AuthenticationException.class,
                () -> service.refresh(login.rawRefreshToken())).errorCode());
    }

    @Test
    void expiredRefreshTokenIsRejected() {
        addUser("alice", "Password1", Role.USER);
        ReflectionTestUtils.setField(service, "refreshExpirationSeconds", -1L);
        AuthenticationService.TokenPair login = service.login(
                new LoginRequest("alice", "Password1"), "127.0.0.1");

        assertEquals("REFRESH_TOKEN_EXPIRED", assertThrows(AuthenticationException.class,
                () -> service.refresh(login.rawRefreshToken())).errorCode());
    }

    @Test
    void disabledUserCannotLoginOrRefresh() {
        User user = addUser("alice", "Password1", Role.USER);
        AuthenticationService.TokenPair login = service.login(
                new LoginRequest("alice", "Password1"), "127.0.0.1");
        user.setStatus(UserStatus.DISABLED);

        assertEquals("USER_DISABLED", assertThrows(AuthenticationException.class,
                () -> service.login(new LoginRequest("alice", "Password1"), "127.0.0.1")).errorCode());
        assertEquals("REFRESH_TOKEN_INVALID", assertThrows(AuthenticationException.class,
                () -> service.refresh(login.rawRefreshToken())).errorCode());
    }

    private User addUser(String username, String password, Role role) {
        return users.create(new User(username, encoder.encode(password), role, UserStatus.ACTIVE));
    }

    private static class TestUsers implements UserAccountStore {
        private final AtomicInteger ids = new AtomicInteger();
        private final Map<Integer, User> byId = new ConcurrentHashMap<>();
        private final Map<String, User> byName = new ConcurrentHashMap<>();
        private int lookupCount;

        public Optional<User> findByUsername(String username) {
            lookupCount++;
            return Optional.ofNullable(byName.get(username));
        }
        public Optional<User> findById(Integer userId) { return Optional.ofNullable(byId.get(userId)); }
        public User create(User user) {
            if (byName.putIfAbsent(user.getUsername(), user) != null) {
                throw new IllegalStateException("duplicate");
            }
            user.setUserId(ids.incrementAndGet());
            byId.put(user.getUserId(), user);
            return user;
        }
        public void updatePassword(Integer userId, String passwordHash) {
            byId.get(userId).setPasswordHash(passwordHash);
        }
    }
}
