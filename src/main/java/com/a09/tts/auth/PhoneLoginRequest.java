package com.a09.tts.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PhoneLoginRequest(
        @NotBlank(message = "手机号不能为空")
        @Pattern(regexp = PhoneVerificationCodeService.PHONE_REGEX, message = "手机号格式错误")
        String phone,
        @NotBlank(message = "验证码不能为空")
        @Pattern(regexp = "[0-9]{6}", message = "验证码必须为6位数字")
        String code
) {
}
