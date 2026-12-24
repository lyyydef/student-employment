/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.gateway;

import com.employment.ai.config.AiProperties;
import com.employment.ai.dto.AiDtos.AiJob;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * ⭐ AI 网关核心：降级链 + SSE 帧桥接
 *
 * 🎤 全场最硬话术——AI 网关降级链：
 *   AUTO 模式：DeepSeek →（首 token 前失败 / 超时 / 429 自动切）→ 小米 MiMo
 *              →（同规则）→ Mock
 *
 * 两条铁律（答辩时重点讲）：
 * 1. 降级**只发生在"尚未向客户端吐出任何字"之前**——客户端无感知，体验无损；
 * 2. 已开始输出才失败 → 只能推 error 帧终止。因为换厂商会造成
 *    文字重复/拼接错乱，宁可让用户重试也不能给出半截胡话。
 *
 * 管理端热切换：AtomicReference 内存态，PUT 即生效无需重启。
 *
 * ── 实现要点（都是实测踩坑换来的，别改）──
 * ① 传输载体用 StreamingResponseBody + 直写 OutputStream，不用 SseEmitter：
 *    SseEmitter.complete() 在本工程无法关闭 HTTP 连接——客户端能收到
 *    data:[DONE] 但 TCP 永不 FIN，curl 要等 --max-time、Node 的 res.text()
 *    永久挂起（两套独立客户端复现过）。
 * ② **本方法必须阻塞到流失效为止**（用 blockLast 而非 subscribe）。
 *    Reactive 的 subscribe() 是异步的、立即返回；而 StreamingResponseBody
 *    的 lambda 一旦返回，Spring 就结束异步请求并关闭响应。
 *    早期版本用 subscribe()，日志表现为 frames=0、且 500ms 后才打印
 *    "Response not usable after async request completion"——数据全丢。
 *    所以这里把响应式流"拉直"成阻塞语义：timeout 用 TimeoutException 表达，
 *    正好对应"首 token 前失败 → 静默降级"的判断。
 */
@Service
public class AiGatewayService {

    public enum Mode {
        AUTO, FREE_FIRST, DEEPSEEK, MIMO, SENSENOVA, MOCK
    }

    private static final Logger log = LoggerFactory.getLogger(AiGatewayService.class);

    /** 厂商装配顺序即 AUTO 模式的降级优先级 */
    private final Map<String, AiProvider> providers = new LinkedHashMap<>();
    private final AiProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicReference<Mode> mode = new AtomicReference<>(Mode.FREE_FIRST);

    public AiGatewayService(List<AiProvider> providerBeans, AiProperties properties) {
        providerBeans.forEach(provider -> providers.put(provider.name(), provider));
        this.properties = properties;
        log.info("AI 网关就绪：模式={} 可用厂商={}", mode.get(), availability());
    }

    /* ─────────────── 模式管理（管理端调用） ─────────────── */

    public Mode mode() {
        return mode.get();
    }

    public void switchMode(String name) {
        mode.set(Mode.valueOf(name));
        log.info("AI 网关模式切换为 {}", name);
    }

    /** 各厂商是否可用（未配 Key 的为 false），供管理端防止误切 */
    /** 完整文本结果：正文和真正吐出第一个字的厂商。 */
    public record Completion(String text, String provider) {
    }

    /**
     * 等模型把整段文本吐完。只给需要完整结果的功能用，不走打字机。
     * 还是同一条降级链：没吐出字就换下一家。
     */
    public Completion complete(AiJob job) {
        StringBuilder text = new StringBuilder();
        streamToOutput(job, new OutputStream() {
            @Override
            public void write(int b) {
                text.append((char) b);
            }

            @Override
            public void write(byte[] buffer, int offset, int length) {
                text.append(new String(buffer, offset, length, StandardCharsets.UTF_8));
            }
        });
        return parseCompletion(text.toString());
    }

    /** 从 SSE 帧里只取正文，并记下实际出字的厂商。 */
    private Completion parseCompletion(String raw) {
        StringBuilder answer = new StringBuilder();
        String provider = "";
        for (String frame : raw.split("\n\n")) {
            for (String line : frame.split("\n")) {
                String trimmed = line.strip();
                if (!trimmed.startsWith("data:") || trimmed.contains("[DONE]")) {
                    continue;
                }
                String data = trimmed.substring("data:".length()).strip();
                try {
                    JsonNode node = objectMapper.readTree(data);
                    if (node.hasNonNull("delta")) {
                        answer.append(node.get("delta").asText());
                    } else if (node.hasNonNull("provider")) {
                        provider = node.get("provider").asText();
                    }
                } catch (Exception ignored) {
                    // 半截帧不算正文
                }
            }
        }
        return new Completion(answer.toString().strip(), provider);
    }

    public Map<String, Boolean> availability() {
        return providers.values().stream().collect(Collectors.toMap(
                AiProvider::name, AiProvider::enabled, (a, b) -> a, LinkedHashMap::new));
    }

    /** 解析当前模式对应的候选链 */
    private List<AiProvider> resolveChain() {
        return switch (mode.get()) {
            case DEEPSEEK -> chainOf("DEEPSEEK");
            case MIMO -> chainOf("MIMO");
            case SENSENOVA -> chainOf("SENSENOVA");
            case MOCK -> chainOf("MOCK");
            /**
             * 🎤 免费优先策略（FREE_FIRST）：
             *   SenseNova → GLM → 魔搭 → Mock
             *   适用场景：成本敏感、预算有限、或希望最大化利用免费额度。
             *   性能优先：在免费/同成本等级内，按响应速度和质量排序。
             */
            case FREE_FIRST -> Stream.of("SENSENOVA", "GLM", "MODELSCOPE", "MOCK")
                    .map(providers::get)
                    .filter(Objects::nonNull)
                    .filter(AiProvider::enabled)
                    .toList();
            /**
             * 🎤 降级链顺序的取舍（AUTO - 性能优先）：
             *   DeepSeek → 小米 MiMo → SenseNova → Mock
             *   放在 Mock 之前 —— 这样前两家额度耗尽/欠费时，
             *   用户拿到的仍是真实模型回答，而不是 Mock 的固定模板文本。
             */
            case AUTO -> Stream.of("DEEPSEEK", "MIMO", "SENSENOVA", "MOCK")
                    .map(providers::get)
                    .filter(Objects::nonNull)
                    .filter(AiProvider::enabled) // 🎤 未配 Key 的厂商自动出局
                    .toList();
        };
    }

    private List<AiProvider> chainOf(String name) {
        AiProvider provider = providers.get(name);
        return (provider != null && provider.enabled()) ? List.of(provider) : List.of();
    }

    /* ─────────────── 推流入口（阻塞，运行在 ai-stream 线程池上） ─────────────── */

    /**
     * 把一次 AI 任务的增量流桥接到 HTTP 响应体
     *
     * ⚠️ 本方法**阻塞**直到流结束或被降级链耗尽，必须由调用方在自己的线程上执行，
     *    且调用方必须等它返回后才能真正结束 HTTP 响应（见 AiController.launch）。
     */
    public void streamToOutput(AiJob job, OutputStream outputStream) {
        Session session = new Session(outputStream);
        tryProvider(session, resolveChain(), 0, job);
        log.info("AI 推流结束 scenario={} clientGone={} frames={} bytes={}",
                job.scenario(), session.clientGone, session.frames, session.bytes);
    }

    /**
     * 依次尝试候选链上的厂商（阻塞式）
     *
     * @param index 当前尝试的下标
     */
    private void tryProvider(Session session, List<AiProvider> chain, int index, AiJob job) {
        if (session.clientGone) {
            return;
        }
        if (index >= chain.size()) {
            log.warn("AI 降级链全部失败 scenario={}", job.scenario());
            sendError(session, "AI 服务暂时不可用，请稍后重试");
            return;
        }

        AiProvider provider = chain.get(index);
        long start = System.currentTimeMillis();
        // 是否已向客户端吐过字——决定"静默降级"还是"报错终止"
        AtomicBoolean committed = new AtomicBoolean(false);
        log.info("AI 尝试 provider={} scenario={}", provider.name(), job.scenario());

        try {
            provider.stream(job)
                    // 元素间（含首 token）超过 firstTokenTimeout 无数据即判失败。
                    // 用 timeout(per-element) 而非上游 responseTimeout，是为了让
                    // "首 token 时限"与"作答中途卡顿"共用同一阈值且语义清晰。
                    .timeout(properties.getFirstTokenTimeout())
                    // 总预算到点截断（截断后正常收尾，不是错误）
                    .take(properties.getTotalTimeout())
                    // ⚠️ blockLast：把响应式流拉直为阻塞语义，确保每次 send 都发生在
                    //    异步请求仍然存活的时间窗内（subscribe() 会立即返回，数据必丢）
                    .doOnNext(delta -> {
                        if (committed.compareAndSet(false, true)) {
                            sendProvider(session, provider.name()); // 🎤 首帧：告知前端实际服务方
                        }
                        sendDelta(session, delta);
                    })
                    .blockLast();

            if (committed.get()) {
                sendDone(session);
                log.info("AI[{}] 完成 {}ms", provider.name(), System.currentTimeMillis() - start);
            } else {
                // 空流也视为失败，继续降级
                log.warn("AI[{}] 返回空流 → 降级", provider.name());
                tryProvider(session, chain, index + 1, job);
            }
        } catch (RuntimeException error) {
            long cost = System.currentTimeMillis() - start;
            if (!committed.get()) {
                // 🎤 未吐字 → 静默切下一家，客户端完全无感
                log.warn("AI[{}] 首 token 前失败({}ms) → 降级：{}",
                        provider.name(), cost, error.toString());
                tryProvider(session, chain, index + 1, job);
            } else {
                log.warn("AI[{}] 流中途中断({}ms)", provider.name(), cost);
                sendError(session, "模型连接中断，请重新生成");
            }
        }
    }

    /* ─────────────── SSE 帧协议（与前端 api/ai.ts 逐帧对应） ───────────────
       data: {"provider":"DEEPSEEK"} | data: {"delta":"..."} | data: [DONE]
       event: error + data: {"message":"..."}
       ─────────────────────────────────────────────────────────────────── */

    /** 单次会话上下文 */
    private static final class Session {

        final Writer writer;
        /** 客户端已断开：后续帧不再写出 */
        volatile boolean clientGone;
        /** 已写出的帧数与字节数（观测用，定位"推流了但客户端收不到"） */
        int frames;
        int bytes;

        Session(OutputStream outputStream) {
            // UTF-8 直写，中文不会乱码；每帧 flush 保证逐字到达（打字机的关键）
            this.writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
        }
    }

    private void send(Session session, String event, String data) {
        if (session.clientGone) {
            return;
        }
        try {
            StringBuilder frame = new StringBuilder();
            if (event != null) {
                frame.append("event:").append(event).append('\n');
            }
            frame.append("data:").append(data).append("\n\n");
            session.writer.write(frame.toString());
            session.writer.flush();
            session.frames++;
            session.bytes += frame.length();
        } catch (IOException e) {
            // 客户端断开（关标签页/取消请求）：标记后不再写出
            log.info("AI 写出失败，判定客户端断开：{}", e.getMessage());
            session.clientGone = true;
        }
    }

    private void sendDelta(Session session, String text) {
        send(session, null, json(Map.of("delta", text)));
    }

    private void sendProvider(Session session, String provider) {
        send(session, null, json(Map.of("provider", provider)));
    }

    /**
     * 正常结束帧：data:[DONE]
     * 前端 api/ai.ts 以 `data === '[DONE]'` 作为流结束标志，两端严格对齐。
     */
    private void sendDone(Session session) {
        send(session, null, "[DONE]");
    }

    private void sendError(Session session, String message) {
        send(session, "error", json(Map.of("message", message)));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }
}