package com.a09.tts.auth;

import jakarta.servlet.http.HttpServletRequest;

public record CurrentUser(Integer userId, String username, Role role) {
    public static final String REQUEST_ATTRIBUTE = CurrentUser.class.getName();

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public static CurrentUser require(HttpServletRequest request) {
        Object value = request.getAttribute(REQUEST_ATTRIBUTE);
        if (value instanceof CurrentUser currentUser) {
            return currentUser;
        }
        throw new SecurityException("缺少认证用户");
    }
}
