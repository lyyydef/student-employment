/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.match;

import com.employment.entity.Job;

/**
 * 智能匹配策略接口（P1 策略模式）
 * 根据学生信息与职位要求计算匹配得分
 * 所有策略得分累加，形成一个 0~100 的综合分数
 */
public interface JobMatchStrategy {

    /**
     * 匹配权重，用于排序时区分策略重要性
     */
    int getWeight();

    /**
     * 计算匹配得分
     *
     * @param profile 本次请求准备好的专业和技能
     * @param job     职位信息
     * @return 0 ~ getWeight() 之间的分数
     */
    int match(MatchProfile profile, Job job);

    /**
     * 策略名称
     */
    String getName();
}
