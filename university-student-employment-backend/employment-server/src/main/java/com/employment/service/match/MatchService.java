/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.match;

import com.employment.entity.Job;
import com.employment.entity.Resume;
import com.employment.entity.Student;
import com.employment.service.JobDiscovery;
import com.employment.service.JobService;
import com.employment.service.ResumeService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 智能匹配服务（P1 策略模式聚合器）
 * 遍历所有 JobMatchStrategy 实现，累加得分，生成 MatchResult
 */
@Service
@RequiredArgsConstructor
public class MatchService {

    private final List<JobMatchStrategy> strategies;
    private final ResumeService resumes;
    private final JobService jobs;
    private final ObjectMapper json;

    @Transactional(readOnly = true)
    public List<JobMatch> matchApproved(Long userId) {
        Student student = resumes.requireStudent(userId);
        var candidates = jobs.approvedMatchCandidates();
        if (candidates.isEmpty()) return List.of();
        MatchProfile profile = prepare(student);
        return candidates.stream().map(candidate -> {
            Job job = candidate.job();
            MatchResult result = match(profile, job);
            return new JobMatch(job.getId(), job.getTitle(), candidate.companyName(), job.getSalary(),
                    result.getTotalScore(), result.getRating(), result.getMajorDetail(), result.getSkillDetail());
        }).sorted(Comparator.comparingInt(JobMatch::matchScore).reversed()).toList();
    }

    public record JobMatch(Long jobId, String jobTitle, String companyName, String salary,
                           int matchScore, String rating, String majorDetail, String skillDetail) { }

    /**
     * 计算学生与单个职位的匹配度
     */
    public MatchResult match(Student student, Job job) {
        return match(prepare(student), job);
    }

    public record Ranked(com.employment.vo.JobVO job, MatchResult fit, List<String> strengths, List<String> gaps) {}

    public List<Ranked> rank(Long userId, List<com.employment.vo.JobVO> candidates) {
        Student student = resumes.requireStudent(userId);
        var resume = resumes.getDefault(student);
        var names = skillNames(resume == null ? null : resume.getSkillJson());
        var keys = names.stream().filter(s -> !s.isBlank()).map(s -> JobDiscovery.skillTerm(s).key())
                .collect(java.util.stream.Collectors.toSet());
        var profile = prepare(student, names);
        return candidates.stream().map(vo -> {
            Job job = new Job();
            job.setMajor(vo.getMajor());
            job.setRequirement(vo.getRequirement());
            job.setTitle(vo.getTitle());
            var strengths = new ArrayList<String>();
            var gaps = new ArrayList<String>();
            for (var tag : vo.getTags()) {
                if ("SKILL".equals(tag.type())) (keys.contains(tag.value()) ? strengths : gaps).add(tag.label());
            }
            return new Ranked(vo, match(profile, job), strengths, gaps);
        }).sorted(Comparator.comparingInt((Ranked row) -> row.fit().getTotalScore()).reversed()).toList();
    }

    private MatchProfile prepare(Student student) {
        Resume resume = resumes.getDefault(student);
        return prepare(student, skillNames(resume == null ? null : resume.getSkillJson()));
    }

    private MatchProfile prepare(Student student, List<String> names) {
        var unique = new LinkedHashMap<String, Pattern>();
        for (String name : names) {
            if (!name.isBlank()) {
                var skill = JobDiscovery.skillTerm(name);
                unique.putIfAbsent(skill.key(), skill.pattern());
            }
        }
        return new MatchProfile(student.getMajor(), List.copyOf(unique.values()));
    }

    private List<String> skillNames(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            var node = json.readTree(raw);
            if (node.isArray()) {
                var skills = new ArrayList<String>();
                node.forEach(item -> {
                    if (item.isTextual()) skills.add(item.textValue());
                });
                return skills;
            }
            return node.isTextual() ? Arrays.asList(node.textValue().split("[,，\\r\\n]+")) : List.of();
        } catch (JsonProcessingException malformedOrLegacy) {
            return Arrays.asList(raw.replaceAll("[\\[\\]\"]", "").split("[,，\\r\\n]+"));
        }
    }

    private MatchResult match(MatchProfile profile, Job job) {
        int total = 0;
        int max = 0;
        StringBuilder majorDetail = new StringBuilder();
        StringBuilder skillDetail = new StringBuilder();

        for (JobMatchStrategy strategy : strategies) {
            int score = strategy.match(profile, job);
            int weight = strategy.getWeight();
            total += score;
            max += weight;

            String detail = score + "/" + weight;
            if ("专业匹配".equals(strategy.getName())) {
                majorDetail.append(detail);
            } else if ("技能匹配".equals(strategy.getName())) {
                skillDetail.append(detail);
            }
        }

        return MatchResult.builder()
                .totalScore(total)
                .maxScore(max)
                .majorDetail(majorDetail.toString())
                .skillDetail(skillDetail.toString())
                .build();
    }
}
