/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * AI 网关配置（键前缀 ai.gateway）
 *
 * 🎤 答辩可讲：配置与代码分离——厂商地址/模型/密钥全部外置，
 * 密钥经环境变量注入（{@code AI_DEEPSEEK_KEY} / {@code AI_MIMO_KEY}），
 * 代码与 Git 仓库零明文。
 * 未配置任何 Key 时两家 enabled=false，降级链自动收敛为 Mock → 开箱即跑。
 *
 * ⚠️ 不用 record：一是 record 的紧凑构造器不便对 null 的 Vendor 做兜底，
 *    二是 @DefaultValue 只在"整个对象缺失"时生效，
 *    若 yml 里写了 ai.gateway: 却没写 deepseek，绑定出的 Vendor 会是 null。
 *    用 class + getter 默认值可以两种写法都安全。
 */
@ConfigurationProperties(prefix = "ai.gateway")
public class AiProperties {

    private Vendor deepseek = new Vendor(null, null, null);
    private Vendor mimo = new Vendor(null, null, null);

    /** 商汤日日新 SenseNova。配置键仍叫 glm，避免改动热切换接口。 */
    private Vendor glm = new Vendor(null, null, null);
    private Vendor zhipu = new Vendor(null, null, null);
    private Vendor modelscope = new Vendor(null, null, null);

    /** 建连超时 */
    private Duration connectTimeout = Duration.ofSeconds(5);

    /** 首 token 超时 = 判定厂商不可用的阈值（降级只在此之前发生） */
    private Duration firstTokenTimeout = Duration.ofSeconds(15);

    /** 单次生成总预算，到点截断并正常收尾 */
    private Duration totalTimeout = Duration.ofSeconds(60);

    /** 每用户每分钟调用上限 */
    private int rateLimitPerMinute = 10;

    public Vendor getDeepseek() {
        return deepseek;
    }

    public void setDeepseek(Vendor deepseek) {
        this.deepseek = deepseek == null ? new Vendor(null, null, null) : deepseek;
    }

    public Vendor getMimo() {
        return mimo;
    }

    public void setMimo(Vendor mimo) {
        this.mimo = mimo == null ? new Vendor(null, null, null) : mimo;
    }

    public Vendor getGlm() {
        return glm;
    }

    public void setGlm(Vendor glm) {
        this.glm = glm == null ? new Vendor(null, null, null) : glm;
    }

    public Vendor getZhipu() {
        return zhipu;
    }

    public void setZhipu(Vendor zhipu) {
        this.zhipu = zhipu == null ? new Vendor(null, null, null) : zhipu;
    }

    public Vendor getModelscope() {
        return modelscope;
    }

    public void setModelscope(Vendor modelscope) {
        this.modelscope = modelscope == null ? new Vendor(null, null, null) : modelscope;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getFirstTokenTimeout() {
        return firstTokenTimeout;
    }

    public void setFirstTokenTimeout(Duration firstTokenTimeout) {
        this.firstTokenTimeout = firstTokenTimeout;
    }

    public Duration getTotalTimeout() {
        return totalTimeout;
    }

    public void setTotalTimeout(Duration totalTimeout) {
        this.totalTimeout = totalTimeout;
    }

    public int getRateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    public void setRateLimitPerMinute(int rateLimitPerMinute) {
        this.rateLimitPerMinute = rateLimitPerMinute;
    }

    /**
     * 单个厂商配置。DeepSeek / 小米 MiMo/ 智谱 GLM
     * 都兼容 OpenAI 的 /chat/completions + SSE，因此共用一套客户端代码。
     *
     * 🎤 答辩可讲：新增厂商的成本
     *   —— 只加 baseUrl / model / apiKey 三个参数就够（零代码）。
     *      只有当厂商有**私有请求参数**时才需要用到下面的两个可选项，
     *      例如 GLM 的"关闭思考"（thinking.type=disabled）。
     *      这就是"策略可替换"的收益：扩展靠配置，不靠改分支。
     */
    public static class Vendor {

        private String baseUrl;
        private String model;
        private String apiKey;

        /**
         * 关闭"思考"模式（仅对推理型模型有意义，如 GLM-4.5）。
         * 置 true 时请求体带上 {@code "thinking":{"type":"disabled"}}。
         * <p>
         * 实测（glm-4-plus）：关闭后**首字延迟 0ms 且全部输出都是答案**；
         * 不关闭时首字要等约 2.7~4s，而且思考会占用 max_tokens 预算，
         * 预算太小会导致 content 完全为空（踩过：max_tokens=400 时答案为空串）。
         */
        private boolean disableThinking = false;

        /**
         * 上游单次生成的最大 token 数（不配则用厂商默认值）。
         * 对推理型模型建议显式给足，避免"思考吃光预算、答案为空"。
         */
        private Integer maxTokens;

        public Vendor() {
        }

        public Vendor(String baseUrl, String model, String apiKey) {
            this.baseUrl = baseUrl;
            this.model = model;
            this.apiKey = apiKey;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public boolean isDisableThinking() {
            return disableThinking;
        }

        public void setDisableThinking(boolean disableThinking) {
            this.disableThinking = disableThinking;
        }

        public Integer getMaxTokens() {
            return maxTokens;
        }

        public void setMaxTokens(Integer maxTokens) {
            this.maxTokens = maxTokens;
        }

        /** 未配置 Key 视为不可用，自动从降级链中出局 */
        public boolean enabled() {
            return apiKey != null && !apiKey.isBlank();
        }
    }
}