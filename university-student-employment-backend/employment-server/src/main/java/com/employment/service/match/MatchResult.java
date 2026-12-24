/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.match;

import com.employment.entity.Job;
import com.employment.entity.Student;
import lombok.Builder;
import lombok.Getter;

/**
 * 匹配结果 DTO：包含总分和明细
 */
@Getter
@Builder
public class MatchResult {

    private int totalScore;

    /** 总分 100 */
    private int maxScore;

    /** 专业匹配得分明细 */
    private String majorDetail;

    /** 技能匹配得分明细 */
    private String skillDetail;

    /** 综合评级 */
    public String getRating() {
        if (totalScore >= 80) {
            return "高度推荐";
        } else if (totalScore >= 50) {
            return "推荐";
        } else if (totalScore >= 20) {
            return "可以考虑";
        }
        return "匹配度较低";
    }
}