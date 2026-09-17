package com.a09.tts.config;

import com.a09.tts.api.AuthenticationException;
import com.a09.tts.auth.CurrentUser;
import com.a09.tts.auth.Role;
import com.a09.tts.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationInterceptorTest {
    @Test
    void missingTokenHasStableErrorCode() throws Exception {
        JwtAuthenticationInterceptor interceptor = interceptor(mock(JwtUtil.class));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(new MockHttpServletRequest(), response, new Object()));
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("TOKEN_MISSING"));
    }

    @Test
    void expiredTokenKeepsMachineReadableErrorCode() throws Exception {
        JwtUtil jwt = mock(JwtUtil.class);
        when(jwt.parseAccessToken("expired")).thenThrow(new AuthenticationException(
                HttpStatus.UNAUTHORIZED, "TOKEN_EXPIRED", "expired"));
        JwtAuthenticationInterceptor interceptor = interceptor(jwt);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer expired");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertTrue(response.getContentAsString().contains("TOKEN_EXPIRED"));
    }

    @Test
    void validTokenStoresCurrentUserAndCompatibilityUsername() throws Exception {
        JwtUtil jwt = mock(JwtUtil.class);
        CurrentUser user = new CurrentUser(7, "alice", Role.USER);
        when(jwt.parseAccessToken("valid")).thenReturn(user);
        JwtAuthenticationInterceptor interceptor = interceptor(jwt);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid");

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
        assertSame(user, request.getAttribute(CurrentUser.REQUEST_ATTRIBUTE));
        assertEquals("alice", request.getAttribute("username"));
    }

    private JwtAuthenticationInterceptor interceptor(JwtUtil jwt) {
        JwtAuthenticationInterceptor interceptor = new JwtAuthenticationInterceptor(
                jwt, new ObjectMapper().findAndRegisterModules());
        ReflectionTestUtils.setField(interceptor, "enabled", true);
        return interceptor;
    }
}
