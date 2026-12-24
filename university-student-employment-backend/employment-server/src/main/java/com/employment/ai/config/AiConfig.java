/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.config;

import com.employment.ai.gateway.AiProvider;
import com.employment.ai.gateway.MockProvider;
import com.employment.ai.gateway.OpenAiCompatProvider;
import io.netty.channel.ChannelOption;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import reactor.netty.http.client.HttpClient;

/**
 * AI 网关装配
 *
 * 🎤 答辩可讲：为什么不引 Spring-AI？
 * —— 本项目需要**精确控制"首 token 前降级"的语义**与统一的 SSE 帧协议，
 *    手写网关约 300 行即可完全掌控，且不引入额外的依赖升级风险。
 *
 * ⚠️ 容器仍是 Servlet MVC：spring-boot-starter-web 在依赖中，
 *    WebFlux 只被用作流式 HTTP 客户端（WebClient），不会接管请求处理，
 *    SSE 依然由 SseEmitter 承载。
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    /**
     * 专用 Netty HttpClient
     * <p>
     * responseTimeout 的作用边界很关键：它只在**尚未收到任何响应数据**时生效，
     * 一旦上游首字节到达，长流不会被它掐断。因此把它设为 firstTokenTimeout，
     * 正好表达"这么久还没吐第一个字就判定厂商不可用"。
     */
    @Bean
    public HttpClient aiHttpClient(AiProperties properties) {
        return HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS,
                        (int) properties.getConnectTimeout().toMillis())
                .responseTimeout(properties.getFirstTokenTimeout());
    }

    @Bean
    public AiProvider deepSeekProvider(AiProperties properties, HttpClient aiHttpClient) {
        AiProperties.Vendor vendor = properties.getDeepseek();
        return new OpenAiCompatProvider("DEEPSEEK", vendor.getBaseUrl(), vendor.getModel(),
                vendor.getApiKey(), aiHttpClient, vendor.isDisableThinking(), vendor.getMaxTokens());
    }

    @Bean
    public AiProvider mimoProvider(AiProperties properties, HttpClient aiHttpClient) {
        AiProperties.Vendor vendor = properties.getMimo();
        return new OpenAiCompatProvider("MIMO", vendor.getBaseUrl(), vendor.getModel(),
                vendor.getApiKey(), aiHttpClient, vendor.isDisableThinking(), vendor.getMaxTokens());
    }

    /**
     * 商汤日日新 SenseNova 6.8 Flash Lite。
     * 协议与原来的 GLM 一样。配置仍读 ai.gateway.glm，页面上显示为 SENSENOVA。
     */
    @Bean
    public AiProvider senseNovaProvider(AiProperties properties, HttpClient aiHttpClient) {
        AiProperties.Vendor vendor = properties.getGlm();
        return new OpenAiCompatProvider("SENSENOVA", vendor.getBaseUrl(), vendor.getModel(),
                vendor.getApiKey(), aiHttpClient,
                vendor.isDisableThinking(), vendor.getMaxTokens());
    }

    @Bean
    public AiProvider zhipuProvider(AiProperties properties, HttpClient aiHttpClient) {
        AiProperties.Vendor vendor = properties.getZhipu();
        return new OpenAiCompatProvider("GLM", vendor.getBaseUrl(), vendor.getModel(),
                vendor.getApiKey(), aiHttpClient, vendor.isDisableThinking(), vendor.getMaxTokens());
    }

    @Bean
    public AiProvider modelScopeProvider(AiProperties properties, HttpClient aiHttpClient) {
        AiProperties.Vendor vendor = properties.getModelscope();
        return new OpenAiCompatProvider("MODELSCOPE", vendor.getBaseUrl(), vendor.getModel(),
                vendor.getApiKey(), aiHttpClient, vendor.isDisableThinking(), vendor.getMaxTokens());
    }

    @Bean
    public AiProvider mockProvider() {
        return new MockProvider();
    }

    /**
     * SSE 推流线程池（同时承担并发准入）
     *
     * 🎤 呼应后端方案预警「@Async 线程池需配拒绝策略」：
     * 队列容量 0 + 默认 AbortPolicy → 16 路并发打满后**立即拒绝**，
     * 控制器捕获 TaskRejectedException 后返回 429，
     * 绝不占住 Tomcat 容器线程干等 60 秒。
     *
     * 线程数为 16 而非更大，是因为单个任务会**阻塞整个连接时长**（最长 60s），
     * 用有限池 + 立即拒绝把资源上限显式钉死，比无限堆积更可控。
     * 推流任务本身在 Spring MVC 的异步线程上执行 lambda，
     * 这里 execute() 是同步等待其完成的（见 AiController.launch 的线程模型说明）。
     */
    @Bean(name = "aiStreamExecutor")
    public ThreadPoolTaskExecutor aiStreamExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(16);
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("ai-stream-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }
}
