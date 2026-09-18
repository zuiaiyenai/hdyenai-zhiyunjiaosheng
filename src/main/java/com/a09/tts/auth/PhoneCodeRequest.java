package com.a09.tts.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PhoneCodeRequest(
        @NotBlank(message = "手机号不能为空")
        @Pattern(regexp = PhoneVerificationCodeService.PHONE_REGEX, message = "手机号格式错误")
        String phone
) {
}
