/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.gateway;

import com.employment.ai.dto.AiDtos.AiJob;
import reactor.core.publisher.Flux;

/**
 * AI 厂商策略接口
 *
 * 🎤 答辩可讲：接口极简是关键——任何厂商/兜底实现只需回答两件事：
 * 「你是谁」以及「给我任务，还你一段文本增量流」。
 * 新增厂商（如 Kimi / GLM）= 新增一个实现类 + 一个 @Bean，
 * 零改动降级链（AiGatewayService 只按 Bean 列表装配）。
 */
public interface AiProvider {

    /** 供前端首帧徽章与管理端展示，如 DEEPSEEK / MIMO / SENSENOVA / MOCK */
    String name();

    /** 是否可用（未配置 Key 的厂商返回 false，自动从降级链出局） */
    boolean enabled();

    /** 连接失败/超时/HTTP 错误 → onError；正常结束 → onComplete */
    Flux<String> stream(AiJob job);
}
