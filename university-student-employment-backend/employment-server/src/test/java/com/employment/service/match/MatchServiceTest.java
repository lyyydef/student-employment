/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.match;

import com.employment.entity.Job;
import com.employment.entity.Resume;
import com.employment.entity.Student;
import com.employment.service.JobService;
import com.employment.service.ResumeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 智能匹配策略测试（P2）
 * 覆盖：专业完全匹配/不匹配、技能命中0/1/2/3/4个、null安全、组合策略
 */
@DisplayName("智能匹配测试")
@ExtendWith(MockitoExtension.class)
class MatchServiceTest {

    private MatchService matchService;

    @Mock
    private ResumeService resumeService;
    @Mock private JobService jobService;

    @BeforeEach
    void setUp() {
        SkillMatchStrategy skillStrategy = new SkillMatchStrategy();
        MajorMatchStrategy majorStrategy = new MajorMatchStrategy();
        matchService = new MatchService(List.of(majorStrategy, skillStrategy), resumeService, jobService, new ObjectMapper());

        Resume resume = new Resume();
        resume.setSkillJson("Java,Spring Boot,MySQL,Redis");
        lenient().when(resumeService.getDefault(any())).thenReturn(resume);
    }

    @Test
    void aliasesDeduplicateAndDoNotMatchDistinctSkills() {
        Resume resume = new Resume();
        resume.setSkillJson("[\"Java\",\"JAVA\",\"JS\",\"JavaScript\",\"SpringBoot\",\"C++\",\"C#\"]");
        Student student = student("软件工程");
        when(resumeService.getDefault(student)).thenReturn(resume);

        assertThat(matchService.match(student, job("软件工程", "JavaScript、Spring Boot")).getSkillDetail())
                .isEqualTo("30/60");
        assertThat(matchService.match(student, job("软件工程", "Java、C++、C#")).getSkillDetail())
                .isEqualTo("45/60");
    }

    @Test
    void literalLegacySkillAndEmptyMajorAreHandled() {
        Resume resume = new Resume();
        resume.setSkillJson("SQL，数据分析");
        Student student = student(" ");
        when(resumeService.getDefault(student)).thenReturn(resume);
        var result = matchService.match(student, job("软件工程", "熟悉 MySQL 和数据分析"));

        assertThat(result.getMajorDetail()).isEqualTo("0/40");
        assertThat(result.getSkillDetail()).isEqualTo("15/60");
    }

    @Test
    void onePreparedResumeIsReusedForAllCandidates() {
        Student student = student("软件工程");
        when(resumeService.requireStudent(1L)).thenReturn(student);
        when(jobService.approvedMatchCandidates()).thenReturn(List.of(
                new JobService.MatchCandidate(job("软件工程", "Python"), "示例企业"),
                new JobService.MatchCandidate(job("软件工程", "Java"), "示例企业")));

        assertThat(matchService.matchApproved(1L)).extracting(MatchService.JobMatch::matchScore)
                .containsExactly(55, 40);
        verify(resumeService).getDefault(student);
    }

    @Nested
    @DisplayName("专业匹配")
    class MajorMatching {

        @Test
        @DisplayName("专业完全匹配 → 40分")
        void exactMajorMatch() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机科学与技术", "");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(40);
            assertThat(result.getMaxScore()).isEqualTo(100);
            assertThat(result.getMajorDetail()).isEqualTo("40/40");
        }

        @Test
        @DisplayName("专业包含匹配 → 40分")
        void majorContainsMatch() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机", "");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(40);
        }

        @Test
        @DisplayName("专业不匹配 → 0分")
        void majorMismatch() {
            Student student = student("工商管理");
            Job job = job("计算机科学与技术", "");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(0);
            assertThat(result.getMajorDetail()).isEqualTo("0/40");
        }

        @Test
        @DisplayName("职位专业为null → 0分")
        void nullJobMajor() {
            Student student = student("计算机科学与技术");
            Job job = job(null, "");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(0);
        }

        @Test
        @DisplayName("学生专业为null → 0分")
        void nullStudentMajor() {
            Student student = student(null);
            Job job = job("计算机科学与技术", "");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(0);
        }
    }

    @Nested
    @DisplayName("技能匹配")
    class SkillMatching {

        @Test
        @DisplayName("4个技能全部命中 → 60分（上限）")
        void allSkillsMatch() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机科学与技术", "需要熟练掌握Java、Spring Boot、MySQL、Redis");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(100); // 40 + 60
        }

        @Test
        @DisplayName("3个技能命中 → 45分")
        void threeSkillsMatch() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机科学与技术", "需要熟练掌握Java、Spring Boot、MySQL");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(85); // 40 + 45
        }

        @Test
        @DisplayName("技能0命中 → 仅专业分40")
        void noSkillsMatch() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机科学与技术", "需要熟练掌握Python、Django、MongoDB");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(40); // 40 + 0
        }

        @Test
        @DisplayName("职位无技能要求 → 仅专业分")
        void noSkillRequirement() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机科学与技术", null);

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(40);
        }
    }

    @Nested
    @DisplayName("边界与组合")
    class EdgeCases {

        @Test
        @DisplayName("完全不匹配 → 0分")
        void completeMismatch() {
            Student student = student("工商管理");
            Job job = job("计算机科学与技术", "需要熟练掌握Python、Django");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(0);
        }

        @Test
        @DisplayName("maxScore始终为100")
        void maxScoreIs100() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机科学与技术", "Java,Spring Boot,MySQL,Redis,Docker");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getMaxScore()).isEqualTo(100);
            assertThat(result.getTotalScore()).isLessThanOrEqualTo(100);
        }

        @Test
        @DisplayName("技能空字符串 → 0分技能")
        void emptySkillRequirement() {
            Student student = student("计算机科学与技术");
            Job job = job("计算机科学与技术", "");

            MatchResult result = matchService.match(student, job);

            assertThat(result.getTotalScore()).isEqualTo(40);
        }
    }

    private Student student(String major) {
        Student s = new Student();
        s.setId(1L);
        s.setMajor(major);
        return s;
    }

    private Job job(String major, String requirement) {
        Job j = new Job();
        j.setId(1L);
        j.setMajor(major);
        j.setRequirement(requirement);
        return j;
    }
}
