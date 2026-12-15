package com.a09.tts.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
    private final JwtAuthenticationInterceptor authenticationInterceptor;
    private final UserRateLimitInterceptor rateLimitInterceptor;
    private final AuthorizationInterceptor authorizationInterceptor;

    public WebMvcConfig(JwtAuthenticationInterceptor authenticationInterceptor,
                        UserRateLimitInterceptor rateLimitInterceptor,
                        AuthorizationInterceptor authorizationInterceptor) {
        this.authenticationInterceptor = authenticationInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.authorizationInterceptor = authorizationInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authenticationInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/", "/index.html", "/login.html", "/favicon.ico", "/error",
                        "/auth/login", "/auth/register", "/auth/refresh", "/auth/logout",
                        "/auth/phone/code", "/auth/phone/login",
                        "/user/login", "/user/register", "/user/refresh", "/user/logout",
                        "/user/phone/code", "/user/phone/login", "/api/user/**",
                        "/internal/coach/search", "/actuator/health", "/css/**", "/js/**", "/assets/**",
                        "/images/**", "/static/**", "/ws/asr/stream")
                .order(1);
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/**").order(2);
        registry.addInterceptor(authorizationInterceptor).addPathPatterns("/**").order(3);
    }
}
