package com.a09.tts.controller;

import com.a09.tts.auth.AuthenticationService;
import com.a09.tts.auth.AuthResponse;
import com.a09.tts.auth.LoginRequest;
import com.a09.tts.auth.PhoneCodeRequest;
import com.a09.tts.auth.PhoneCodeResponse;
import com.a09.tts.auth.PhoneLoginRequest;
import com.a09.tts.auth.RegisterRequest;
import com.a09.tts.auth.Role;
import com.a09.tts.security.ClientIpResolver;
import com.a09.tts.security.RefreshRateLimiter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthenticationControllerTest {
    private final AuthenticationService service = mock(AuthenticationService.class);
    private final ClientIpResolver ipResolver = mock(ClientIpResolver.class);
    private final RefreshRateLimiter refreshRateLimiter = mock(RefreshRateLimiter.class);
    private AuthenticationController controller;

    @BeforeEach
    void setUp() {
        controller = new AuthenticationController(service, ipResolver, refreshRateLimiter);
        ReflectionTestUtils.setField(controller, "refreshCookieName", "refresh_token");
        ReflectionTestUtils.setField(controller, "secureCookie", false);
        ReflectionTestUtils.setField(controller, "refreshExpirationSeconds", 604800L);
    }

    @Test
    void loginReturnsAccessTokenAndHttpOnlyRefreshCookie() {
        LoginRequest request = new LoginRequest("alice", "Password1");
        MockHttpServletRequest servletRequest = new MockHttpServletRequest();
        when(ipResolver.resolve(servletRequest)).thenReturn("127.0.0.1");
        when(service.login(request, "127.0.0.1")).thenReturn(pair("access", "refresh-secret"));

        var response = controller.login(request, servletRequest);

        String cookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertTrue(cookie.contains("refresh_token=refresh-secret"));
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("SameSite=Strict"));
        assertTrue(cookie.contains("Path=/"));
        assertFalse(response.getBody().toString().contains("refresh-secret"));
    }

    @Test
    void phoneLoginReturnsTheSameSecureTokenContract() {
        PhoneLoginRequest login = new PhoneLoginRequest("13800138000", "123456");
        MockHttpServletRequest servletRequest = new MockHttpServletRequest();
        when(ipResolver.resolve(servletRequest)).thenReturn("127.0.0.1");
        when(service.loginWithPhone(login, "127.0.0.1"))
                .thenReturn(pair("phone-access", "phone-refresh"));

        var response = controller.loginWithPhone(login, servletRequest);

        assertTrue(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE)
                .contains("refresh_token=phone-refresh"));
        assertTrue(response.getBody().accessToken().equals("phone-access"));
    }

    @Test
    void phoneCodeEndpointReturnsDemoCode() {
        PhoneCodeRequest request = new PhoneCodeRequest("13800138000");
        PhoneCodeResponse expected = new PhoneCodeResponse(
                200, "验证码已生成（演示模式）", "123456", 120);
        when(service.sendPhoneCode(request)).thenReturn(expected);

        assertTrue(controller.sendPhoneCode(request).equals(expected));
    }

    @Test
    void refreshRotatesCookieAndLogoutRevokesIt() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "old-refresh"));
        when(ipResolver.resolve(request)).thenReturn("127.0.0.1");
        when(refreshRateLimiter.check("127.0.0.1", "old-refresh"))
                .thenReturn(new RefreshRateLimiter.Decision(true, java.time.Duration.ZERO, "test"));
        when(service.refresh("old-refresh")).thenReturn(pair("new-access", "new-refresh"));

        var refreshed = controller.refresh(request);
        assertTrue(refreshed.getHeaders().getFirst(HttpHeaders.SET_COOKIE).contains("new-refresh"));
        verify(service).refresh("old-refresh");

        var loggedOut = controller.logout(request);
        verify(service).logout("old-refresh");
        assertTrue(loggedOut.getHeaders().getFirst(HttpHeaders.SET_COOKIE).contains("Max-Age=0"));
        assertNull(loggedOut.getBody());
    }

    @Test
    void refreshRateLimitUsesStableErrorCodeBeforeTokenConsumption() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "old-refresh"));
        when(ipResolver.resolve(request)).thenReturn("127.0.0.1");
        when(refreshRateLimiter.check("127.0.0.1", "old-refresh"))
                .thenReturn(new RefreshRateLimiter.Decision(false,
                        java.time.Duration.ofSeconds(30), "test"));

        var exception = assertThrows(com.a09.tts.api.AuthenticationException.class,
                () -> controller.refresh(request));

        assertTrue(exception.status().value() == 429);
        assertTrue(exception.errorCode().equals("REFRESH_RATE_LIMITED"));
        verify(service, org.mockito.Mockito.never()).refresh(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void publicRegistrationDtoCannotAcceptRoleOrStatus() {
        assertTrue(Arrays.stream(RegisterRequest.class.getRecordComponents())
                .map(component -> component.getName())
                .noneMatch(name -> name.equals("role") || name.equals("status") || name.equals("permission")));
    }

    private AuthenticationService.TokenPair pair(String accessToken, String refreshToken) {
        AuthResponse response = new AuthResponse(200, "登录成功", accessToken, accessToken,
                1800, 1, "alice", Role.USER);
        return new AuthenticationService.TokenPair(response, refreshToken, "token-id");
    }
}
