/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.constant;

/**
 * 超时策略常量（单一来源）
 *
 * 🎤 答辩可讲：这些数字**必须只有一个来源**。
 *   同一套超时规则在系统里有两条执行路径：
 *     ① 定时任务 {@code TimeoutScanTask}（每天 02:00 扫描并置为超时）；
 *     ② 用户主动操作的接口（如学生点「确认参加」）。
 *   如果两条路径各写一份天数——哪怕一开始数值相同——
 *   迟早会漂移，典型症状就是"定时任务认为已超时、接口却还允许确认"，
 *   或者反过来"接口说超时、任务却没扫到"，用户看到自相矛盾的行为。
 *
 *   所以这里把阈值提到 common 模块，让**扫描与校验引用同一个常量**；
 *   数值本身与《最终方案》§五的 15/30/3/7/3 天逐条对应。
 */
public final class TimeoutPolicy {

    private TimeoutPolicy() {
    }

    /** 1. SUBMITTED 之后 15 天无企业查看 → EXPIRED（未查看超时） */
    public static final int NOT_VIEWED_TIMEOUT_DAYS = 15;

    /** 2. VIEWED 之后 30 天无邀约 → EXPIRED（已查看未邀约超时） */
    public static final int VIEWED_NO_INVITE_TIMEOUT_DAYS = 30;

    /** 3a. 面试邀约发出后 3 天未确认 → REJECTED（超时未确认面试） */
    public static final int INTERVIEW_CONFIRM_TIMEOUT_DAYS = 3;

    /** 3b. 面试完成后 7 天企业未反馈 → REJECTED（企业超时未反馈） */
    public static final int INTERVIEW_FEEDBACK_TIMEOUT_DAYS = 7;

    /** 4. Offer 发出后 3 天未确认 → REJECTED（超时未确认 Offer） */
    public static final int OFFER_CONFIRM_TIMEOUT_DAYS = 3;
}
