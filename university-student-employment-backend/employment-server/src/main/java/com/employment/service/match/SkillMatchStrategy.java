/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.match;

import com.employment.entity.Job;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 技能匹配策略：学生技能标签与职位要求技能匹配，每个命中 15 分，上限 60 分
 * 在任职要求中匹配本次请求已归一、去重的技能。
 */
@Order(2)
@Component
public class SkillMatchStrategy implements JobMatchStrategy {

    private static final int PER_SKILL_SCORE = 15;
    private static final int MAX_SKILL_SCORE = 60;

    @Override
    public int getWeight() {
        return MAX_SKILL_SCORE;
    }

    @Override
    public int match(MatchProfile profile, Job job) {
        if (profile.skillPatterns().isEmpty() || job.getRequirement() == null || job.getRequirement().isBlank()) {
            return 0;
        }

        String jobReq = Normalizer.normalize(job.getRequirement(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        int score = 0;
        for (var skill : profile.skillPatterns()) {
            if (skill.matcher(jobReq).find()) {
                score += PER_SKILL_SCORE;
                if (score >= MAX_SKILL_SCORE) {
                    return MAX_SKILL_SCORE;
                }
            }
        }
        return score;
    }

    @Override
    public String getName() {
        return "技能匹配";
    }
}
