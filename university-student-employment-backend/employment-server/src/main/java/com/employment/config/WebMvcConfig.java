/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web MVC 配置：CORS（白名单）和高频接口限流拦截器
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final RateLimitInterceptor rateLimitInterceptor;

    @Value("${employment.cors.allowed-origins:http://localhost:5173}")
    private List<String> allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins.toArray(new String[0]))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("Content-Disposition")
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitInterceptor)
                .addPathPatterns(
                        "/api/v1/auth/login",
                        "/api/v1/auth/login/phone",
                        "/api/v1/auth/login/password",
                        "/api/v1/auth/login/sms",
                        "/api/v1/auth/login/sms/code",
                        "/api/v1/auth/phone/code",
                        "/api/v1/auth/phone/bind",
                        "/api/v1/auth/password/change",
                        "/api/v1/auth/password/request-reset",
                        "/api/v1/auth/password/reset",
                        "/api/v1/auth/password/reset-from-notification",
                        "/api/v1/demo-sms/session",
                        "/api/v1/demo-sms/pair",
                        "/api/v1/auth/register",
                        "/api/v1/auth/refresh",
                        "/api/v1/jobs/suggestions",
                        "/api/v1/applications",
                        "/api/v1/interviews/*/invite",
                        // AI 三端点：IP 维度宽松挡脚本，真正的成本闸门是
                        // AiRateLimiter 的每用户 10 次/分钟（见 RateLimitInterceptor 注释）
                        "/api/v1/ai/resume/diagnosis",
                        "/api/v1/ai/resume/fill/*",
                        "/api/v1/ai/job-description",
                        "/api/v1/ai/job-description/revise",
                        "/api/v1/ai/job-fit",
                        "/api/v1/ai/interview-practice",
                        "/api/v1/ai/chat");
    }
}
