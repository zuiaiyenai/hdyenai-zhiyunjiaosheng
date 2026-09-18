package com.a09.tts.auth;

public record PhoneCodeResponse(
        int code,
        String msg,
        String mockCode,
        long expiresInSeconds
) {
}
