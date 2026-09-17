package com.a09.tts.controller;

import com.a09.tts.auth.CurrentUser;
import com.a09.tts.auth.RequireRole;
import com.a09.tts.auth.Role;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/auth")
@RequireRole(Role.ADMIN)
public class AdminAuthController {
    @GetMapping("/me")
    public CurrentUser me(HttpServletRequest request) {
        return CurrentUser.require(request);
    }
}
