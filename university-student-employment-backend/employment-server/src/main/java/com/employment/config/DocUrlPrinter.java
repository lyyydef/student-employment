/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 应用启动后输出 Knife4j / Swagger 文档链接
 */
@Slf4j
@Component
public class DocUrlPrinter {

    @Value("${server.port:8080}")
    private int port;

    @EventListener(ApplicationReadyEvent.class)
    public void printDocUrl() {
        log.info("========================================");
        log.info("  Knife4j 接口文档:  http://localhost:{}/doc.html", port);
        log.info("  Swagger UI:       http://localhost:{}/swagger-ui.html", port);
        log.info("  OpenAPI JSON:     http://localhost:{}/v3/api-docs", port);
        log.info("========================================");
    }
}