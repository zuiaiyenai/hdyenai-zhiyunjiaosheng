package com.a09.tts.config;

import com.a09.tts.api.ApiError;
import com.a09.tts.api.AuthenticationException;
import com.a09.tts.auth.CurrentUser;
import com.a09.tts.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

@Component
public class JwtAuthenticationInterceptor implements HandlerInterceptor {
    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;

    @Value("${security.auth.enabled:true}")
    private boolean enabled;

    public JwtAuthenticationInterceptor(JwtUtil jwtUtil, ObjectMapper objectMapper) {
        this.jwtUtil = jwtUtil;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (!enabled || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")
                || authorization.substring(7).isBlank()) {
            return reject(response, new AuthenticationException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED,
                    "TOKEN_MISSING", "缺少访问令牌"));
        }
        try {
            CurrentUser currentUser = jwtUtil.parseAccessToken(authorization.substring(7));
            request.setAttribute(CurrentUser.REQUEST_ATTRIBUTE, currentUser);
            request.setAttribute("username", currentUser.username());
            return true;
        } catch (AuthenticationException exception) {
            return reject(response, exception);
        }

    }

    private boolean reject(HttpServletResponse response, AuthenticationException exception) throws Exception {
        response.setStatus(exception.status().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(),
                ApiError.of(exception.status().value(), exception.errorCode(), exception.getMessage()));
        return false;
    }
}
