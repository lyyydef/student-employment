/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.enums.ApplicationStatus;
import com.employment.entity.Application;
import com.employment.entity.Company;
import com.employment.entity.Job;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.vo.MajorInsightVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 同专业就业情报。
 * 专业按字符串精确匹配，不把「计算机」和「计算机科学」混成同一专业。
 * 排行不含本人，避免学生把自己的投递看成同专业趋势。
 */
@Service
@RequiredArgsConstructor
public class MajorInsightService {

    private static final int MIN_PEERS = 3;
    private static final int MIN_APPLICATIONS = 5;
    private static final int TOP_N = 5;

    private final StudentMapper studentMapper;
    private final ApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;

    public MajorInsightVO insight(Long userId) {
        Student me = studentMapper.selectOne(new LambdaQueryWrapper<Student>()
                .eq(Student::getUserId, userId)
                .last("LIMIT 1"));
        if (me == null || me.getMajor() == null || me.getMajor().isBlank()) {
            return empty(null, "还没有填写专业，完善资料后才能看同专业同学的去向");
        }

        List<Student> peers = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                .eq(Student::getMajor, me.getMajor())
                .ne(Student::getId, me.getId()));
        if (peers.size() < MIN_PEERS) {
            return empty(me.getMajor(), "同专业同学还太少，暂时给不出可靠去向");
        }

        List<Long> peerIds = peers.stream().map(Student::getId).toList();
        List<Application> apps = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .in(Application::getStudentId, peerIds)
                .ne(Application::getStatus, ApplicationStatus.WITHDRAWN.name()));
        if (apps.size() < MIN_APPLICATIONS) {
            return empty(me.getMajor(), "同专业投递样本还太少，暂时给不出排行");
        }

        Set<Long> jobIds = apps.stream().map(Application::getJobId).collect(Collectors.toSet());
        Map<Long, Job> jobs = jobMapper.selectBatchIds(jobIds).stream()
                .collect(Collectors.toMap(Job::getId, job -> job));
        Set<Long> companyIds = jobs.values().stream().map(Job::getCompanyId).collect(Collectors.toSet());
        Map<Long, String> companyNames = companyIds.isEmpty() ? Map.of()
                : companyMapper.selectBatchIds(companyIds).stream()
                .collect(Collectors.toMap(Company::getId, Company::getCompanyName));

        return MajorInsightVO.builder()
                .major(me.getMajor())
                .peerCount(peers.size())
                .sampleSize(apps.size())
                .dataSufficient(true)
                .hint(null)
                .topCompanies(top(countBy(apps, app -> companyName(jobs.get(app.getJobId()), companyNames))))
                .topOfferJobs(top(countBy(apps.stream()
                        .filter(app -> isOffer(app.getStatus()))
                        .toList(), app -> jobTitle(jobs.get(app.getJobId())))))
                .build();
    }

    private MajorInsightVO empty(String major, String hint) {
        return MajorInsightVO.builder()
                .major(major)
                .peerCount(0)
                .sampleSize(0)
                .dataSufficient(false)
                .hint(hint)
                .topCompanies(List.of())
                .topOfferJobs(List.of())
                .build();
    }

    private Map<String, Integer> countBy(List<Application> apps, java.util.function.Function<Application, String> keyOf) {
        Map<String, Integer> counts = new HashMap<>();
        for (Application app : apps) {
            String key = keyOf.apply(app);
            if (key == null || key.isBlank()) continue;
            counts.merge(key, 1, Integer::sum);
        }
        return counts;
    }

    private List<MajorInsightVO.RankItem> top(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(TOP_N)
                .map(entry -> MajorInsightVO.RankItem.builder().name(entry.getKey()).count(entry.getValue()).build())
                .toList();
    }

    private boolean isOffer(String status) {
        return ApplicationStatus.OFFER_PENDING.name().equals(status)
                || ApplicationStatus.HIRED.name().equals(status);
    }

    private String companyName(Job job, Map<Long, String> companyNames) {
        if (job == null) return null;
        return companyNames.get(job.getCompanyId());
    }

    private String jobTitle(Job job) {
        return job == null ? null : job.getTitle();
    }
}
