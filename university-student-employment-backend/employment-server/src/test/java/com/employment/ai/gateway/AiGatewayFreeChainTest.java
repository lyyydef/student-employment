/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.gateway;

import com.employment.ai.AdminAiController;
import com.employment.ai.config.AiProperties;
import com.employment.ai.dto.AiDtos.AiJob;
import com.employment.ai.dto.AiDtos.AiScenario;
import com.employment.ai.dto.AiDtos.ChatMessage;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AiGatewayFreeChainTest {
    private static final AiJob JOB = new AiJob(AiScenario.ASSISTANT, List.of(new ChatMessage("user", "Test only")));
    private final List<String> attempted = new ArrayList<>();

    @Test
    void freePlanOnlyTriesSenseNovaGlmModelScopeAndMock() {
        AiGatewayService gateway = gateway(true, failed(), failed(), failed());
        var api = new AdminAiController(gateway);
        assertThat(api.setProvider(Map.of("mode", "FREE_FIRST"))).containsEntry("mode", "FREE_FIRST");
        assertThat(gateway.complete(JOB).provider()).isEqualTo("MOCK");
        assertThat(attempted).containsExactly("SENSENOVA", "GLM", "MODELSCOPE", "MOCK");
    }

    @Test
    void successfulGlmStopsFallback() {
        AiGatewayService gateway = gateway(true, failed(), Flux.just("OK"), failed());
        assertThat(gateway.complete(JOB)).isEqualTo(new AiGatewayService.Completion("OK", "GLM"));
        assertThat(attempted).containsExactly("SENSENOVA", "GLM");
    }

    @Test
    void disabledGlmIsSkippedAndModelScopeCanAnswer() {
        AiGatewayService gateway = gateway(false, failed(), failed(), Flux.just("OK"));
        assertThat(gateway.complete(JOB).provider()).isEqualTo("MODELSCOPE");
        assertThat(attempted).containsExactly("SENSENOVA", "MODELSCOPE");
    }

    @Test
    void paidAutoPathDoesNotChange() {
        AiGatewayService gateway = gateway(true, Flux.just("OK"), failed(), failed());
        gateway.switchMode("AUTO");
        assertThat(gateway.complete(JOB).provider()).isEqualTo("SENSENOVA");
        assertThat(attempted).containsExactly("DEEPSEEK", "MIMO", "SENSENOVA");
    }

    private AiGatewayService gateway(boolean glmEnabled, Flux<String> sense, Flux<String> glm, Flux<String> modelScope) {
        return new AiGatewayService(List.of(
                provider("DEEPSEEK", true, failed()), provider("MIMO", true, failed()),
                provider("SENSENOVA", true, sense), provider("GLM", glmEnabled, glm),
                provider("MODELSCOPE", true, modelScope), provider("MOCK", true, Flux.just("local"))
        ), new AiProperties());
    }

    private Flux<String> failed() {
        return Flux.error(new IllegalStateException("synthetic provider failure"));
    }

    private AiProvider provider(String name, boolean enabled, Flux<String> answer) {
        return new AiProvider() {
            @Override public String name() { return name; }
            @Override public boolean enabled() { return enabled; }
            @Override public Flux<String> stream(AiJob job) {
                attempted.add(name);
                return answer;
            }
        };
    }
}
