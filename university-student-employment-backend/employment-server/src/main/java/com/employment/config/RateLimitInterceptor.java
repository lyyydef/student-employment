/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import com.employment.common.constant.ResultCode;
import com.employment.common.result.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 高频接口限流拦截器（IP + 方法 + 路径 维度）
 *
 * 覆盖范围（见 WebMvcConfig.addInterceptors）：
 *   登录 / 注册 / 刷新 Token / 投递 / 面试邀约 —— 默认额度 maxPerMinute=10
 *   AI 三个端点 —— 额度 aiMaxPerMinute=60（放宽，理由见下）
 *
 * 🎤 答辩可讲：为什么 AI 端点要单独放宽？
 *   限流要按"接口语义"而不是"一刀切"来配：
 *   · 投递/邀约是**写操作**，10 次/分钟已经远超正常人操作频率，收紧无害；
 *   · AI 对话是**交互式长连接**，一次多轮追问很容易超过 10 次，
 *     而真正的成本闸门是"每用户限流"（AiRateLimiter，10 次/分钟/用户）——
 *     它按 userId 算，登录后无法通过换 IP 绕过，比 IP 维度更准。
 *   IP 维度在这里只用于挡匿名脚本刷接口，所以给 60 的宽松额度。
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final FixedWindowRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    @Value("${employment.rate-limit.max-per-minute:10}")
    private int maxPerMinute;

    @Value("${employment.rate-limit.ai-max-per-minute:60}")
    private int aiMaxPerMinute;

    @Value("${employment.rate-limit.job-suggestion-max-per-minute:60}")
    private int jobSuggestionMaxPerMinute;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String uri = request.getRequestURI();
        if (uri.startsWith("/api/v1/demo-sms/") && "GET".equals(request.getMethod())) return true;
        int limit = switch (uri) {
            case "/api/v1/jobs/suggestions" -> jobSuggestionMaxPerMinute;
            default -> uri.startsWith("/api/v1/ai/") ? aiMaxPerMinute : maxPerMinute;
        };

        String bucket = switch (uri) {
            case "/api/v1/auth/login/phone", "/api/v1/auth/login/password" -> "/api/v1/auth/login";
            default -> uri;
        };
        String key = request.getRemoteAddr() + ":" + request.getMethod() + ":" + bucket;
        if (!rateLimiter.tryAcquire(key, limit)) {
            response.setStatus(ResultCode.TOO_MANY_REQUESTS);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(objectMapper.writeValueAsString(
                    Result.error(ResultCode.TOO_MANY_REQUESTS, "请求过于频繁，请稍后再试")));
            return false;
        }
        return true;
    }
}
