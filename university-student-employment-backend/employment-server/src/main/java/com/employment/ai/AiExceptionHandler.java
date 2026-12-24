/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai;

import com.employment.ai.gateway.AiException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 模块异常兜底（模块自持，不依赖全局异常处理器）
 *
 * 🎤 答辩可讲：为什么单独一个 @RestControllerAdvice？
 *   ① 后端1.md 的参考实现把 @ExceptionHandler 写在 @RestController **内部**，
 *      实测**不生效**——Spring 只从 @ControllerAdvice/@RestControllerAdvice
 *      标注的类里收集异常处理方法，控制器内的 @ExceptionHandler 只有在
 *      "该控制器抛出异常且本类内存在处理方法"这一特定解析路径下才被考虑，
 *      经 @PreAuthorize 代理与拦截器后往往落到全局兜底，表现为 500。
 *      独立 advice 类才是稳定可靠的写法。
 *   ② 加 @Order(HIGHEST_PRECEDENCE) 是为了抢在 GlobalExceptionHandler 的
 *      `@ExceptionHandler(Exception.class)` 之前命中。两者都没写 @Order 时
 *      优先级相同（LOWEST_PRECEDENCE），谁赢取决于 bean 名字典序——
 *      显式声明优先级，不靠巧合。
 *
 * ⚠️ 必须用 ResponseEntity 把 code **同时写进 HTTP 状态码**：
 *    若只返回 Map，异常响应会是 HTTP 200 + JSON 体，而 AI 端点声明的是
 *    text/event-stream —— 前端 fetch 会把这段 JSON 当成"没有任何事件的事件流"，
 *    表现为"请求成功但一个字都没有"的静默失败。
 *    前端 api/ai.ts 也按 Content-Type 识别错误体，两端配合才能透出 401/403/429 文案。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AiExceptionHandler {

    @ExceptionHandler(AiException.class)
    public ResponseEntity<Map<String, Object>> handle(AiException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", e.code());
        body.put("message", e.getMessage());
        body.put("data", null);
        return ResponseEntity.status(e.code()).body(body);
    }
}
