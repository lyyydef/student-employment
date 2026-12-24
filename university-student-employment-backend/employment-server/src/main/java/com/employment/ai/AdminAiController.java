/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai;

import com.employment.ai.gateway.AiException;
import com.employment.ai.gateway.AiGatewayService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;

/**
 * 管理端 · AI 模型热切换
 *
 * 角色边界由 SecurityConfig 的 `/api/v1/admin/**` → hasRole("ADMIN") 保障，
 * 无需在此重复声明。
 */
@RestController
@RequestMapping("/api/v1/admin/ai")
public class AdminAiController {

    private final AiGatewayService gateway;

    public AdminAiController(AiGatewayService gateway) {
        this.gateway = gateway;
    }

    /** 当前模式 + 各厂商就绪状态（未配 Key 的厂商为 false，管理端据此灰显防误切） */
    @GetMapping("/provider")
    public Map<String, Object> getProvider() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mode", gateway.mode().name());
        body.put("available", gateway.availability());
        return body;
    }

    /**
     * 🎤 AtomicReference 内存态热切换：PUT 即生效，无需重启——
     * 答辩现场可切 MOCK / 真实双模式对比演示，也可故意配错 Key 展示容灾。
     */
    @PutMapping("/provider")
    public Map<String, Object> setProvider(@RequestBody(required = false) Map<String, String> body) {
        String mode = body == null ? null : body.get("mode");
        if (mode == null || mode.isBlank()) {
            throw new AiException(400, "mode 不能为空，仅支持 AUTO / FREE_FIRST / DEEPSEEK / MIMO / SENSENOVA / MOCK");
        }
        try {
            gateway.switchMode(mode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new AiException(400, "mode 仅支持 AUTO / FREE_FIRST / DEEPSEEK / MIMO / SENSENOVA / MOCK");
        }
        return Map.of("mode", gateway.mode().name());
    }
}