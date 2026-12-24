/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.gateway;

import com.employment.ai.dto.AiDtos.AiJob;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.netty.http.client.HttpClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容协议流式客户端
 *
 * 🎤 答辩可讲：DeepSeek 与小米 MiMo都兼容
 * `/chat/completions` + SSE，**一套代码适配两家**；
 * 新增任意 OpenAI 兼容厂商 = 换 baseUrl / model / key 三个参数。
 *
 * 首 token 超时的实现方式（关键设计）：
 *   连接器的 responseTimeout 只在**尚未收到任何响应数据**时生效，
 *   一旦首字节到达，后续长流不会再被它掐断；
 *   首 token 到达后用 `takeUntil(firstToken)` 主动终止该信号，
 *   于是"长回答被误判为超时"这个经典坑被规避。
 */
public class OpenAiCompatProvider implements AiProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatProvider.class);

    private final WebClient client;
    private final String name;
    private final String model;
    private final boolean enabled;
    /** 关闭"思考"模式（推理型模型，如 GLM-4.5） */
    private final boolean disableThinking;
    /** 上游单次生成最大 token 数（null = 用厂商默认） */
    private final Integer maxTokens;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public OpenAiCompatProvider(String name, String baseUrl, String model, String apiKey,
                                HttpClient httpClient) {
        this(name, baseUrl, model, apiKey, httpClient, false, null);
    }

    /**
     * @param disableThinking 关闭思考（推理型模型专用；见 AiProperties.Vendor 的说明）
     * @param maxTokens       上游最大 token；推理型模型务必给足，否则答案可能为空
     */
    public OpenAiCompatProvider(String name, String baseUrl, String model, String apiKey,
                                HttpClient httpClient, boolean disableThinking, Integer maxTokens) {
        this.name = name;
        this.model = model;
        this.enabled = apiKey != null && !apiKey.isBlank();
        this.disableThinking = disableThinking;
        this.maxTokens = maxTokens;

        String resolvedBase = (baseUrl == null || baseUrl.isBlank())
                ? "https://api.openai.com/v1" : baseUrl;

        this.client = WebClient.builder()
                .baseUrl(resolvedBase)
                .clientConnector(new org.springframework.http.client.reactive.ReactorClientHttpConnector(httpClient))
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + (apiKey == null ? "" : apiKey))
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public Flux<String> stream(AiJob job) {
        if (!enabled) {
            return Flux.error(new AiException(503, name + " 未配置 API Key"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", true);
        body.put("messages", buildMessages(job));
        if (maxTokens != null && maxTokens > 0) {
            body.put("max_tokens", maxTokens);
        }
        if (disableThinking) {
            // 智谱 GLM 的"关闭深度思考"参数。实测：开启思考时首字要等约 2.7~4s，
            // 关闭后首字 0ms 且全部输出都是答案 —— 对本项目的短文本流式体验差别很大。
            body.put("thinking", Map.of("type", "disabled"));
        }

        return client.post()
                .uri("/chat/completions")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(body)
                .retrieve()
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                })
                // 上游以 data: [DONE] 收尾，取到即结束
                .takeUntil(ev -> "[DONE]".equals(ev.data()))
                .mapNotNull(this::extractDelta)
                .filter(s -> !s.isEmpty())
                .doOnError(e -> log.warn("AI[{}] 上游异常: {}", name, e.toString()));
    }

    /** 拼装上游需要的 messages 数组 */
    private List<Map<String, String>> buildMessages(AiJob job) {
        return job.messages().stream()
                .map(m -> Map.of("role", m.role(), "content", m.content()))
                .toList();
    }

    /** 解析 OpenAI 格式增量：choices[0].delta.content */
    private String extractDelta(ServerSentEvent<String> event) {
        String data = event.data();
        if (data == null || data.isBlank()) {
            return "";
        }
        try {
            JsonNode node = objectMapper.readTree(data);
            return node.path("choices").path(0).path("delta").path("content").asText("");
        } catch (Exception e) {
            log.debug("上游帧解析跳过: {}", data);
            return "";
        }
    }
}
