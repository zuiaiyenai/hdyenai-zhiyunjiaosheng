package com.a09.tts.util;

import com.a09.tts.api.AuthenticationException;
import com.a09.tts.auth.CurrentUser;
import com.a09.tts.auth.Role;
import com.a09.tts.pojo.User;
import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.exceptions.TokenExpiredException;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Date;

@Component
public class JwtUtil {
    private static final String TOKEN_TYPE = "access";

    @Value("${jwt.secret}")
    private String secretKey;

    @Value("${jwt.access-token-expiration-seconds:${jwt.expiration-seconds:1800}}")
    private long expirationSeconds;

    public String generateAccessToken(User user) {
        return generateAccessToken(user, Instant.now());
    }

    public String generateAccessToken(User user, Instant issuedAt) {
        if (user.getUserId() == null || user.getRole() == null) {
            throw new IllegalArgumentException("生成访问令牌需要完整用户身份");
        }
        return JWT.create()
                .withSubject(user.getUserId().toString())
                .withClaim("username", user.getUsername())
                .withClaim("role", user.getRole().name())
                .withClaim("type", TOKEN_TYPE)
                .withIssuedAt(Date.from(issuedAt))
                .withExpiresAt(Date.from(issuedAt.plusSeconds(expirationSeconds)))
                .sign(Algorithm.HMAC256(secretKey));
    }

    public CurrentUser parseAccessToken(String token) {
        try {
            DecodedJWT jwt = JWT.require(Algorithm.HMAC256(secretKey)).build().verify(token);
            if (!TOKEN_TYPE.equals(jwt.getClaim("type").asString())) {
                throw invalid();
            }
            Integer userId = Integer.valueOf(jwt.getSubject());
            String username = jwt.getClaim("username").asString();
            Role role = Role.valueOf(jwt.getClaim("role").asString());
            if (username == null || username.isBlank()) {
                throw invalid();
            }
            return new CurrentUser(userId, username, role);
        } catch (TokenExpiredException exception) {
            throw new AuthenticationException(HttpStatus.UNAUTHORIZED, "TOKEN_EXPIRED",
                    "当前登录已过期，请刷新登录状态");
        } catch (AuthenticationException exception) {
            throw exception;
        } catch (JWTVerificationException | IllegalArgumentException | NullPointerException exception) {
            throw invalid();
        }
    }

    public long expirationSeconds() {
        return expirationSeconds;
    }

    private AuthenticationException invalid() {
        return new AuthenticationException(HttpStatus.UNAUTHORIZED, "TOKEN_INVALID", "访问令牌无效");
    }
}
