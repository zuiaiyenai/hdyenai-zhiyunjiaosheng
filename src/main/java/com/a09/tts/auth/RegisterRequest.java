package com.a09.tts.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(max = 64, message = "用户名不能超过64位")
        String username,
        @NotBlank(message = "密码不能为空")
        String password
) {
}
