package com.a09.tts.auth;

import com.a09.tts.api.AuthenticationException;
import com.a09.tts.pojo.User;
import com.a09.tts.security.LoginRateLimiter;
import com.a09.tts.security.PasswordPolicy;
import com.a09.tts.util.HashUtil;
import com.a09.tts.util.JwtUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class AuthenticationService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String DUMMY_BCRYPT = "$2a$12$7EqJtq98hPqEX7fNZaFWoO5q8S7qJjSgMUVX8AOdlL43Vv4UjVQ8e";

    private final UserAccountStore users;
    private final RefreshTokenStore refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final LoginRateLimiter loginRateLimiter;
    private final PhoneVerificationCodeService phoneCodes;
    private final JwtUtil jwtUtil;

    private final long refreshExpirationSeconds;

    public AuthenticationService(UserAccountStore users, RefreshTokenStore refreshTokens,
                                 PasswordEncoder passwordEncoder, PasswordPolicy passwordPolicy,
                                 LoginRateLimiter loginRateLimiter,
                                 PhoneVerificationCodeService phoneCodes, JwtUtil jwtUtil,
                                 @Value("${jwt.refresh-token-expiration-seconds:604800}")
                                 long refreshExpirationSeconds) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.loginRateLimiter = loginRateLimiter;
        this.phoneCodes = phoneCodes;
        this.jwtUtil = jwtUtil;
        this.refreshExpirationSeconds = refreshExpirationSeconds;
    }

    public RegisterResponse register(RegisterRequest request) {
        String username = request.username().trim();
        passwordPolicy.validate(request.password());
        if (users.findByUsername(username).isPresent()) {
            throw error(HttpStatus.BAD_REQUEST, "USERNAME_ALREADY_EXISTS", "用户名已存在");
        }
        User user = new User(username, passwordEncoder.encode(request.password()),
                Role.USER, UserStatus.ACTIVE);
        try {
            users.create(user);
        } catch (DuplicateKeyException | IllegalStateException exception) {
            throw error(HttpStatus.BAD_REQUEST, "USERNAME_ALREADY_EXISTS", "用户名已存在");
        }
        return new RegisterResponse(201, "注册成功", user.getUserId(), user.getUsername(), user.getRole());
    }

    public TokenPair login(LoginRequest request, String clientIp) {
        if (loginRateLimiter.isBlocked(clientIp)) {
            throw error(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_RATE_LIMITED",
                    "登录失败次数过多，请稍后再试");
        }
        User user = users.findByUsername(request.username().trim()).orElse(null);
        String storedHash = user == null ? DUMMY_BCRYPT : user.getPasswordHash();
        boolean matches = passwordMatchesAndUpgrade(user, request.password(), storedHash);
        if (user == null || !matches) {
            loginRateLimiter.recordFailure(clientIp);
            throw error(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "用户名或密码错误");
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw error(HttpStatus.FORBIDDEN, "USER_DISABLED", "用户已被禁用");
        }
        loginRateLimiter.clear(clientIp);
        return issue(user);
    }

    public PhoneCodeResponse sendPhoneCode(PhoneCodeRequest request) {
        PhoneVerificationCodeService.IssuedCode issued = phoneCodes.issue(request.phone());
        return new PhoneCodeResponse(200, "验证码已生成（演示模式）",
                issued.code(), issued.expiresInSeconds());
    }

    @Transactional
    public TokenPair loginWithPhone(PhoneLoginRequest request, String clientIp) {
        if (loginRateLimiter.isBlocked(clientIp)) {
            throw error(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_RATE_LIMITED",
                    "登录失败次数过多，请稍后再试");
        }
        String phone = phoneCodes.normalizeAndValidate(request.phone());
        if (!phoneCodes.verifyAndConsume(phone, request.code())) {
            loginRateLimiter.recordFailure(clientIp);
            throw error(HttpStatus.UNAUTHORIZED, "PHONE_CODE_INVALID", "验证码错误或已过期");
        }

        User user = users.findByPhone(phone).orElseGet(() -> createPhoneUser(phone));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw error(HttpStatus.FORBIDDEN, "USER_DISABLED", "用户已被禁用");
        }
        loginRateLimiter.clear(clientIp);
        return issue(user);
    }

    @Transactional(noRollbackFor = RefreshTokenReplayException.class)
    public TokenPair refresh(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw error(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "刷新令牌无效");
        }
        RefreshTokenRecord old = refreshTokens.findByHashForUpdate(hash(rawToken))
                .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED,
                        "REFRESH_TOKEN_INVALID", "刷新令牌无效"));
        Instant now = Instant.now();
        if (!old.getExpiresAt().isAfter(now)) {
            throw error(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_EXPIRED", "刷新令牌已过期");
        }
        if (old.getRevokedAt() != null) {
            if (old.getReplacedByTokenId() != null) {
                refreshTokens.revokeFamily(old.getFamilyId(), now);
                throw new RefreshTokenReplayException();
            }
            throw error(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "刷新令牌已失效");
        }
        if (!refreshTokens.consume(old.getTokenId(), now)) {
            throw new IllegalStateException("刷新令牌并发消费状态不一致");
        }
        User user = users.findById(old.getUserId())
                .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED,
                        "REFRESH_TOKEN_INVALID", "刷新令牌无效"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw error(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "刷新令牌无效");
        }
        TokenPair replacement = issue(user, old.getFamilyId());
        if (!refreshTokens.markReplacement(old.getTokenId(), replacement.refreshTokenId())) {
            throw new IllegalStateException("刷新令牌替换关系保存失败");
        }
        return replacement;
    }

    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        refreshTokens.findByHash(hash(rawToken))
                .ifPresent(token -> refreshTokens.consume(token.getTokenId(), Instant.now()));
    }

    private boolean passwordMatchesAndUpgrade(User user, String rawPassword, String storedHash) {
        if (storedHash != null && storedHash.startsWith("$2")) {
            return passwordEncoder.matches(rawPassword, storedHash);
        }
        boolean matches = user != null && storedHash != null
                && new HashUtil().sha256(rawPassword).equals(storedHash);
        if (matches) {
            users.updatePassword(user.getUserId(), passwordEncoder.encode(rawPassword));
        }
        return matches;
    }

    private User createPhoneUser(String phone) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        User user = new User("手机用户" + phone.substring(7) + "_" + suffix,
                passwordEncoder.encode(randomSecret()), Role.USER, UserStatus.ACTIVE);
        user.setPhone(phone);
        try {
            return users.create(user);
        } catch (DuplicateKeyException | IllegalStateException exception) {
            return users.findByPhone(phone).orElseThrow(() -> exception);
        }
    }

    private String randomSecret() {
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private TokenPair issue(User user) {
        return issue(user, UUID.randomUUID().toString());
    }

    private TokenPair issue(User user, String familyId) {
        String accessToken = jwtUtil.generateAccessToken(user);
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String rawRefreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        String tokenId = UUID.randomUUID().toString();
        RefreshTokenRecord record = new RefreshTokenRecord(tokenId, user.getUserId(), familyId,
                hash(rawRefreshToken), Instant.now().plusSeconds(refreshExpirationSeconds));
        refreshTokens.save(record);
        AuthResponse response = new AuthResponse(200, "登录成功", accessToken, accessToken,
                jwtUtil.expirationSeconds(), user.getUserId(), user.getUsername(), user.getRole());
        return new TokenPair(response, rawRefreshToken, tokenId);
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("无法处理刷新令牌", exception);
        }
    }

    private AuthenticationException error(HttpStatus status, String code, String message) {
        return new AuthenticationException(status, code, message);
    }

    private static final class RefreshTokenReplayException extends AuthenticationException {
        private RefreshTokenReplayException() {
            super(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "刷新令牌已失效");
        }
    }

    public record TokenPair(AuthResponse response, String rawRefreshToken, String refreshTokenId) {
    }
}
