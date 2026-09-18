package com.a09.tts.controller;

import com.a09.tts.auth.AuthenticationService;
import com.a09.tts.auth.AuthResponse;
import com.a09.tts.auth.CurrentUser;
import com.a09.tts.auth.LoginRequest;
import com.a09.tts.auth.PhoneCodeRequest;
import com.a09.tts.auth.PhoneCodeResponse;
import com.a09.tts.auth.PhoneLoginRequest;
import com.a09.tts.auth.RegisterRequest;
import com.a09.tts.auth.RegisterResponse;
import com.a09.tts.api.AuthenticationException;
import com.a09.tts.security.ClientIpResolver;
import com.a09.tts.security.RefreshRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Cookie;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequestMapping({"/auth", "/user"})
public class AuthenticationController {
    private final AuthenticationService authenticationService;
    private final ClientIpResolver clientIpResolver;
    private final RefreshRateLimiter refreshRateLimiter;

    @Value("${jwt.refresh-cookie-name:refresh_token}")
    private String refreshCookieName;

    @Value("${jwt.refresh-cookie-secure:false}")
    private boolean secureCookie;

    @Value("${jwt.refresh-token-expiration-seconds:604800}")
    private long refreshExpirationSeconds;

    public AuthenticationController(AuthenticationService authenticationService,
                                    ClientIpResolver clientIpResolver,
                                    RefreshRateLimiter refreshRateLimiter) {
        this.authenticationService = authenticationService;
        this.clientIpResolver = clientIpResolver;
        this.refreshRateLimiter = refreshRateLimiter;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authenticationService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request,
                                              HttpServletRequest servletRequest) {
        AuthenticationService.TokenPair pair = authenticationService.login(
                request, clientIpResolver.resolve(servletRequest));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(pair.rawRefreshToken()).toString())
                .body(pair.response());
    }

    @PostMapping("/phone/code")
    public PhoneCodeResponse sendPhoneCode(@Valid @RequestBody PhoneCodeRequest request) {
        return authenticationService.sendPhoneCode(request);
    }

    @PostMapping("/phone/login")
    public ResponseEntity<AuthResponse> loginWithPhone(@Valid @RequestBody PhoneLoginRequest request,
                                                       HttpServletRequest servletRequest) {
        AuthenticationService.TokenPair pair = authenticationService.loginWithPhone(
                request, clientIpResolver.resolve(servletRequest));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(pair.rawRefreshToken()).toString())
                .body(pair.response());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest request) {
        String rawRefreshToken = refreshToken(request);
        RefreshRateLimiter.Decision decision = refreshRateLimiter.check(
                clientIpResolver.resolve(request), rawRefreshToken);
        if (!decision.allowed()) {
            throw new AuthenticationException(HttpStatus.TOO_MANY_REQUESTS,
                    "REFRESH_RATE_LIMITED", "刷新请求过于频繁，请稍后重试");
        }
        AuthenticationService.TokenPair pair = authenticationService.refresh(rawRefreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(pair.rawRefreshToken()).toString())
                .body(pair.response());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        authenticationService.logout(refreshToken(request));
        ResponseCookie expired = ResponseCookie.from(refreshCookieName, "")
                .httpOnly(true).secure(secureCookie).sameSite("Strict").path("/")
                .maxAge(Duration.ZERO).build();
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, expired.toString()).build();
    }

    @GetMapping("/me")
    public CurrentUser me(HttpServletRequest request) {
        return CurrentUser.require(request);
    }

    private ResponseCookie refreshCookie(String token) {
        return ResponseCookie.from(refreshCookieName, token)
                .httpOnly(true).secure(secureCookie).sameSite("Strict").path("/")
                .maxAge(Duration.ofSeconds(refreshExpirationSeconds)).build();
    }

    private String refreshToken(HttpServletRequest request) {
        if (request.getCookies() == null) {
            return null;
        }
        for (Cookie cookie : request.getCookies()) {
            if (refreshCookieName.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
