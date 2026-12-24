/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.port;

/**
 * AI 模块与简历模块的解耦接口
 *
 * 🎤 答辩可讲（端口-适配器）：AI 网关不直接依赖 ResumeMapper/ResumeService，
 * 而是依赖这个只有一行方法的端口。好处有三：
 *   ① 单测时可以用假实现喂任意简历文本，不必起 Spring 容器与数据库；
 *   ② 将来简历存储换形态（比如改成附件 OCR 提取文本）只换适配器；
 *   ③ 依赖方向单向——AI 模块可整体摘除而不影响主业务。
 */
public interface ResumeContentPort {

    /**
     * 返回简历全文（结构化字段拼接为纯文本）
     *
     * @param userId   登录用户 ID（不是 studentId——由适配器自行换算）
     * @param resumeId 目标简历 ID；为空表示取"默认对外"简历
     * @return 空串表示学生尚未填写简历（控制器据此返回 400 引导文案，而不是抛 500）
     */
    String loadText(Long userId, Long resumeId);

    /** 读取供平台助手参考的默认简历，不拼接单独存储的联系方式。 */
    String loadAssistantText(Long userId);
}
