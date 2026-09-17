package com.a09.tts.auth;

public record AuthResponse(
        int code,
        String msg,
        String token,
        String accessToken,
        long expiresInSeconds,
        Integer userId,
        String username,
        Role role
) {
}
