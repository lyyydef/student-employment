/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.gateway;

/**
 * AI 模块自持异常
 *
 * code 即统一响应体的 code（400/401/403/429/503），
 * 由 {@code AiController} 的 @ExceptionHandler 兜住并**映射为对应的 HTTP 状态码**
 * （这点很重要：若只返回 JSON 却仍是 HTTP 200，前端的 SSE 解析器会把它
 *  当成一个空的事件流，表现为"HTTP 200 但一个字都没有"的静默失败）。
 */
public class AiException extends RuntimeException {

    private final int code;

    public AiException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int code() {
        return code;
    }
}
