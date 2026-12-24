/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.gateway;

import com.employment.ai.dto.AiDtos.AiJob;
import reactor.core.publisher.Flux;

import java.time.Duration;

/**
 * 打字机兜底实现
 *
 * 🎤 答辩可讲（演示保障）：断网 / 断 Key / 厂商故障时，三大 AI 功能
 * 的演示效果无损——这就是网关抽象层的价值：对前端而言
 * MOCK 与 DEEPSEEK **完全同构**（同样的帧、同样的逐字节奏）。
 * 30ms/字的节奏与真实模型流式观感一致。
 *
 * 文案与平台真实业务规则对齐（每日 10 投递 / 撤回 7 天冷却 / 邀约 24h 确认），
 * 答辩时即使全链路降级到 Mock，输出内容也经得起推敲。
 */
public class MockProvider implements AiProvider {

    private static final String RESUME = """
            【总体评价】简历结构完整，项目经历与目标岗位匹配度中上，具备进入面试环节的基础竞争力。
            · 亮点一：项目经历有量化表述（QPS、响应时间），在校园简历中是明显差异化优势。
            · 亮点二：技能清单覆盖主流技术栈，与后端岗位关键词重合度较高。
            · 亮点三：教育背景与岗位专业要求一致，简历筛选通过率高。
            【待改进】
            · "负责后端开发"表述偏笼统，建议改写为"基于 Spring Boot 开发订单微服务，接口平均响应由 300ms 优化至 80ms"。
            · 缺少 Redis、消息队列等岗位高频关键词，建议在技能清单中补充。
            · 自我评价压缩到 3 行以内，突出可验证事实而非形容词。
            【关键词建议】Spring Boot、MySQL 索引优化、Redis 缓存、RabbitMQ、分布式事务。""";

    private static final String JD = """
            【职位描述】
            · 参与公司核心业务系统的设计与开发，保障高并发场景下的稳定性；
            · 参与需求评审与技术方案设计，推动代码质量持续改进；
            · 与产品、测试团队协作，按时高质量交付迭代需求。
            【任职要求】
            · 本科及以上学历，计算机相关专业，基础扎实；
            · 熟悉 Java、Spring Boot、MySQL，了解 Redis 等中间件；
            · 具备良好的沟通与团队协作能力，有实习经验者优先。""";

    @Override
    public String name() {
        return "MOCK";
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public Flux<String> stream(AiJob job) {
        String text = switch (job.scenario()) {
            case RESUME_DIAGNOSIS -> RESUME;
            case JOB_DESCRIPTION, JD_REVISION -> JD;
            case ASSISTANT -> job.assistantFallback() == null
                    ? "当前使用平台规则问答。请告诉我你想了解的页面或业务流程。"
                    : job.assistantFallback();
            case JOB_FIT -> """
                    【缺的经历】
                    · 职位要求里提到的项目成果，简历里还没有对应的量化结果。
                    【写得太泛】
                    · 「负责开发」可以改成「完成某个模块，并写明用户量或响应时间」。
                    【要不要投】
                    可以投，但先改一处。不要把这句话理解成匹配分数。""";
            // 规则模板无法从附件中提取真实字段。
            case RESUME_FILL -> "";
            case INTERVIEW_PRACTICE -> practiceText(job);
            case INTERVIEW_QUESTIONS -> """
                    1. 讲一个与岗位有关的项目。追问：你亲自完成了什么？观察：分工与成果是否清楚。
                    2. 如果交付出现异常，你会怎么定位？追问：如何验证改动？观察：证据与复盘是否完整。
                    3. 遇到陌生任务时，你会怎样安排第一周？追问：如何同步风险？观察：学习与协作方式。""";
        };
        // 🎤 真流式：逐字 30ms，观感等同在线模型（而不是"一次性返回 + 前端假打字机"）
        return Flux.fromStream(text.chars().mapToObj(c -> String.valueOf((char) c)))
                .delayElements(Duration.ofMillis(30));
    }

    private static String practiceText(AiJob job) {
        var messages = job.messages();
        String task = messages.getFirst().content();
        String context = messages.getLast().content();
        if (task.startsWith("练习阶段 REPORT")) {
            return "【本地练习反馈】\n"
                    + "岗位相关性：检查回答与任职要求的联系。\n"
                    + "表达结构：用情境、任务、行动、结果组织回答。\n"
                    + "证据细节：说明你亲自做了什么，并补上一项可验证的结果。\n"
                    + "建议重练：用 90 秒讲清楚一个与岗位有关的成果。";
        }
        if (task.startsWith("练习阶段 FOLLOW_UP")) {
            return "你刚才提到的经历中，哪一步是你独立完成的？你用什么证据判断它确实有效？";
        }
        if (task.startsWith("练习阶段 QUESTION")) {
            if (context.contains("\n面试类型：复试")) return "请讲一个能体现岗位技能的真实项目。你为什么采用当时的做法，如何验证结果？";
            if (context.contains("\n面试类型：终面")) return "当队友对交付优先级有不同看法时，你会怎么协调？请举一个真实例子。";
            return "你为什么选择这个岗位？请用一段自己的经历说明你能为它做什么。";
        }
        return "1. 介绍一个与岗位相关的项目。\n2. 你会如何验证项目成果？\n3. 遇到需求变化，你会如何沟通？";
    }
}
