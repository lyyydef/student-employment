/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.dto;

import java.util.List;

/**
 * AI 模块的请求/内部传输对象
 */
public final class AiDtos {

    private AiDtos() {
    }

    /** 业务场景。后三个只复用同一条流式通道，不另造模型调用。 */
    public enum AiScenario {
        RESUME_DIAGNOSIS,
        JOB_DESCRIPTION,
        ASSISTANT,
        JOB_FIT,
        INTERVIEW_PRACTICE,
        INTERVIEW_QUESTIONS,
        JD_REVISION,
        RESUME_FILL
    }

    /** 对话消息（role: system / user / assistant） */
    public record ChatMessage(String role, String content) {
    }

    /**
     * 网关内部任务：messages 首条固定为 system，由后端拼装，
     * 🎤 客户端永远无权注入 system 角色（提示词注入防线）。
     */
    public record AiJob(AiScenario scenario, List<ChatMessage> messages, String assistantFallback) {
        public AiJob(AiScenario scenario, List<ChatMessage> messages) {
            this(scenario, messages, null);
        }
    }

    /** 求职助手请求体：前端传最近 N 条历史 */
    public record ChatRequest(List<ChatMessage> messages, String page) {
    }

    /** JD 生成请求体 */
    public record JdRequest(String title, String company, String skills, String extra) {
    }

    /** 简历诊断请求体：resumeId 为空时诊断"默认对外"简历 */
    public record DiagnosisRequest(Long resumeId) {
    }

    /** 投前对照：用指定简历对照一份已审核职位，不返回分数 */
    public record JobFitRequest(Long jobId, Long resumeId) {
    }

    /**
     * 面试练习。applicationId 必须是当前学生自己的投递。
     * answer 为空时只出题；有内容时针对这一轮回答追问。
     */
    public enum PracticeStage { QUESTION, FOLLOW_UP, REPORT }
    public enum PracticeRound { SCREENING, TECHNICAL, FINAL }
    public enum PracticeDifficulty { BASIC, STANDARD, CHALLENGE }
    public record PracticeTurn(String question, String answer) { }

    public record InterviewPracticeRequest(Long applicationId, String answer, String previousQuestion,
                                           PracticeStage stage, PracticeRound round, PracticeDifficulty difficulty,
                                           List<PracticeTurn> history) { }

    public enum InterviewRound { TECHNICAL, COMPREHENSIVE }

    public record InterviewQuestionsRequest(Long jobId, InterviewRound round) {
    }

    /** 按真实简历质量改一份本企业职位描述，不比较薪资 */
    public record JdRevisionRequest(Long jobId) {
    }
}
