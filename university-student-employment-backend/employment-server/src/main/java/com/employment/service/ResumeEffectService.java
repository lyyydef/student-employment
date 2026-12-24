/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.entity.Application;
import com.employment.entity.ApplicationStatusLog;
import com.employment.entity.Resume;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.ApplicationStatusLogMapper;
import com.employment.mapper.ResumeMapper;
import com.employment.vo.ResumeEffectVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 简历效果对比。
 *
 * <p>一份简历就是一条已有记录，投递时已经记下 resume_id。
 * 这里只回答“用这份投出去之后，有多少被查看”，不把 AI 建议本身当成效果。
 * 每份至少 3 次投递才参与前后比较，避免 1 次投递算出 100% 的假提升。
 */
@Service
@RequiredArgsConstructor
public class ResumeEffectService {

    static final int MIN_PER_RESUME = 3;

    private final ResumeService resumeService;
    private final ResumeMapper resumeMapper;
    private final ApplicationMapper applicationMapper;
    private final ApplicationStatusLogMapper statusLogMapper;

    public ResumeEffectVO effect(Long userId) {
        Student student = resumeService.requireStudent(userId);
        List<Resume> resumes = resumeMapper.selectList(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getStudentId, student.getId())
                .orderByAsc(Resume::getCreateTime)
                .orderByAsc(Resume::getId));
        if (resumes.size() < 2) {
            return empty(resumes.size(), "至少要有两份用过的简历，才能比较改前和改后");
        }

        List<Long> resumeIds = resumes.stream().map(Resume::getId).toList();
        List<Application> applications = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .eq(Application::getStudentId, student.getId())
                .in(Application::getResumeId, resumeIds));
        Set<Long> viewedIds = viewedIds(applications);

        Map<Long, List<Application>> byResume = applications.stream()
                .filter(app -> app.getResumeId() != null)
                .collect(Collectors.groupingBy(Application::getResumeId));

        List<ResumeEffectVO.ResumeStat> stats = new ArrayList<>();
        for (Resume resume : resumes) {
            List<Application> mine = byResume.getOrDefault(resume.getId(), List.of());
            int viewed = (int) mine.stream().filter(app -> viewedIds.contains(app.getId())).count();
            stats.add(ResumeEffectVO.ResumeStat.builder()
                    .resumeId(resume.getId())
                    .title(resume.getTitle() == null || resume.getTitle().isBlank() ? "未命名简历" : resume.getTitle())
                    .applied(mine.size())
                    .viewed(viewed)
                    .viewRate(mine.isEmpty() ? null : round1(100.0 * viewed / mine.size()))
                    .enough(mine.size() >= MIN_PER_RESUME)
                    .build());
        }

        List<ResumeEffectVO.ResumeStat> comparable = stats.stream()
                .filter(stat -> Boolean.TRUE.equals(stat.getEnough()))
                .toList();
        if (comparable.size() < 2) {
            return ResumeEffectVO.builder()
                    .resumeCount(resumes.size())
                    .comparable(false)
                    .hint("每份简历至少要有 " + MIN_PER_RESUME + " 次投递，才能比较已读率")
                    .resumes(stats)
                    .build();
        }

        ResumeEffectVO.ResumeStat previous = comparable.get(comparable.size() - 2);
        ResumeEffectVO.ResumeStat latest = comparable.get(comparable.size() - 1);
        return ResumeEffectVO.builder()
                .resumeCount(resumes.size())
                .comparable(true)
                .viewRateDelta(round1(latest.getViewRate() - previous.getViewRate()))
                .resumes(stats)
                .build();
    }

    private Set<Long> viewedIds(List<Application> applications) {
        if (applications.isEmpty()) {
            return Set.of();
        }
        List<Long> ids = applications.stream().map(Application::getId).toList();
        return statusLogMapper.selectList(new LambdaQueryWrapper<ApplicationStatusLog>()
                        .in(ApplicationStatusLog::getApplicationId, ids)
                        .eq(ApplicationStatusLog::getToStatus, "VIEWED"))
                .stream()
                .map(ApplicationStatusLog::getApplicationId)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private ResumeEffectVO empty(int resumeCount, String hint) {
        return ResumeEffectVO.builder()
                .resumeCount(resumeCount)
                .comparable(false)
                .hint(hint)
                .resumes(List.of())
                .build();
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
