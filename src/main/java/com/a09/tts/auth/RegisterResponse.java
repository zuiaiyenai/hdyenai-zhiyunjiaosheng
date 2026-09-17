package com.a09.tts.auth;

public record RegisterResponse(int code, String msg, Integer userId, String username, Role role) {
}
