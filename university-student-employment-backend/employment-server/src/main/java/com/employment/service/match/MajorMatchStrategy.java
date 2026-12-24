/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.match;

import com.employment.entity.Job;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 专业匹配策略：学生专业与职位要求专业匹配得满分 40，否则 0
 */
@Order(1)
@Component
public class MajorMatchStrategy implements JobMatchStrategy {

    private static final int MAJOR_MATCH_SCORE = 40;

    @Override
    public int getWeight() {
        return MAJOR_MATCH_SCORE;
    }

    @Override
    public int match(MatchProfile profile, Job job) {
        String studentMajor = profile.major();
        String requiredMajor = job.getMajor();
        if (studentMajor == null || studentMajor.isBlank()
                || requiredMajor == null || requiredMajor.isBlank()) {
            return 0;
        }
        if (studentMajor.strip().contains(requiredMajor.strip())
                || requiredMajor.strip().contains(studentMajor.strip())) {
            return MAJOR_MATCH_SCORE;
        }
        return 0;
    }

    @Override
    public String getName() {
        return "专业匹配";
    }
}
