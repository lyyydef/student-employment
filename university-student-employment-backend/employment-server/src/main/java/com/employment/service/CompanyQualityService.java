/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.entity.Application;
import com.employment.entity.ApplicationStatusLog;
import com.employment.entity.Company;
import com.employment.entity.Job;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.ApplicationStatusLogMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.vo.CompanyQualityVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 企业简历质量。
 * 专业不符只在职位写了具体专业、且学生专业与它不完全一致时计数。
 * 「不限」和空要求不计入，避免把未限制的职位说成筛选浪费。
 */
@Service
@RequiredArgsConstructor
public class CompanyQualityService {

    static final int MIN_RECEIVED = 3;

    private final CompanyService companyService;
    private final JobMapper jobMapper;
    private final ApplicationMapper applicationMapper;
    private final ApplicationStatusLogMapper statusLogMapper;
    private final StudentMapper studentMapper;

    public CompanyQualityVO quality(Long userId) {
        Company company = companyService.getByUserId(userId);
        List<Job> jobs = jobMapper.selectList(new LambdaQueryWrapper<Job>()
                .eq(Job::getCompanyId, company.getId()));
        if (jobs.isEmpty()) {
            return empty("还没有职位，发布并通过审核后才能看到简历质量");
        }

        List<Long> jobIds = jobs.stream().map(Job::getId).toList();
        List<Application> applications = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .in(Application::getJobId, jobIds));
        if (applications.size() < MIN_RECEIVED) {
            CompanyQualityVO empty = empty("收到的投递还少于 " + MIN_RECEIVED + " 条，暂时不给质量结论");
            empty.setReceived(applications.size());
            return empty;
        }

        Set<Long> viewedIds = viewedIds(applications);
        Map<Long, String> majors = studentMajors(applications);
        Map<Long, List<Application>> byJob = applications.stream()
                .collect(Collectors.groupingBy(Application::getJobId));

        List<CompanyQualityVO.JobQuality> rows = new ArrayList<>();
        int notViewed = 0;
        int mismatch = 0;
        for (Job job : jobs) {
            List<Application> mine = byJob.getOrDefault(job.getId(), List.of());
            if (mine.isEmpty()) {
                continue;
            }
            int jobNotViewed = (int) mine.stream().filter(app -> !viewedIds.contains(app.getId())).count();
            int jobMismatch = (int) mine.stream()
                    .filter(app -> majorMismatch(job.getMajor(), majors.get(app.getStudentId())))
                    .count();
            notViewed += jobNotViewed;
            mismatch += jobMismatch;
            rows.add(CompanyQualityVO.JobQuality.builder()
                    .jobId(job.getId())
                    .title(job.getTitle())
                    .requiredMajor(blankToNull(job.getMajor()))
                    .received(mine.size())
                    .notViewed(jobNotViewed)
                    .majorMismatch(jobMismatch)
                    .build());
        }
        rows.sort((a, b) -> Integer.compare(b.getReceived(), a.getReceived()));

        return CompanyQualityVO.builder()
                .received(applications.size())
                .notViewed(notViewed)
                .majorMismatch(mismatch)
                .dataSufficient(true)
                .jobs(rows)
                .build();
    }

    private boolean majorMismatch(String required, String actual) {
        if (required == null || required.isBlank() || "不限".equals(required.trim())) {
            return false;
        }
        return actual == null || !required.trim().equals(actual.trim());
    }

    private Map<Long, String> studentMajors(List<Application> applications) {
        List<Long> studentIds = applications.stream().map(Application::getStudentId).distinct().toList();
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> majors = new HashMap<>();
        for (Student student : studentMapper.selectBatchIds(studentIds)) {
            majors.put(student.getId(), student.getMajor());
        }
        return majors;
    }

    private Set<Long> viewedIds(List<Application> applications) {
        List<Long> ids = applications.stream().map(Application::getId).toList();
        return statusLogMapper.selectList(new LambdaQueryWrapper<ApplicationStatusLog>()
                        .in(ApplicationStatusLog::getApplicationId, ids)
                        .eq(ApplicationStatusLog::getToStatus, "VIEWED"))
                .stream()
                .map(ApplicationStatusLog::getApplicationId)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private CompanyQualityVO empty(String hint) {
        return CompanyQualityVO.builder()
                .received(0)
                .notViewed(0)
                .majorMismatch(0)
                .dataSufficient(false)
                .hint(hint)
                .jobs(List.of())
                .build();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
