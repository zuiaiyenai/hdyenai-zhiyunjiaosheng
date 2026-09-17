package com.a09.tts.config;

import com.a09.tts.auth.CurrentUser;
import com.a09.tts.auth.RequireRole;
import com.a09.tts.auth.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthorizationInterceptorTest {
    private final AuthorizationInterceptor interceptor = new AuthorizationInterceptor(
            new ObjectMapper().findAndRegisterModules());

    @Test
    void userCannotAccessAdminEndpoint() throws Exception {
        MockHttpServletRequest request = request(new CurrentUser(1, "alice", Role.USER));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, handler()));
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("FORBIDDEN"));
    }

    @Test
    void adminCanAccessAdminEndpoint() throws Exception {
        assertTrue(interceptor.preHandle(request(new CurrentUser(2, "root", Role.ADMIN)),
                new MockHttpServletResponse(), handler()));
    }

    private MockHttpServletRequest request(CurrentUser user) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(CurrentUser.REQUEST_ATTRIBUTE, user);
        return request;
    }

    private HandlerMethod handler() throws NoSuchMethodException {
        return new HandlerMethod(new AdminHandler(), AdminHandler.class.getMethod("admin"));
    }

    static class AdminHandler {
        @RequireRole(Role.ADMIN)
        public void admin() {
        }
    }
}
