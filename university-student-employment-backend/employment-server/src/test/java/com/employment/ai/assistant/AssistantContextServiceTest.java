/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.assistant;

import com.employment.ai.dto.AiDtos.AiJob;
import com.employment.ai.dto.AiDtos.AiScenario;
import com.employment.ai.gateway.AiGatewayService;
import com.employment.ai.gateway.MockProvider;
import com.employment.ai.port.ResumeContentPort;
import com.employment.ai.prompt.PromptTemplates;
import com.employment.common.result.PageResult;
import com.employment.entity.Company;
import com.employment.help.HelpCatalog;
import com.employment.service.ApplicationInsightService;
import com.employment.service.ApplicationService;
import com.employment.service.CompanyQualityService;
import com.employment.service.CompanyService;
import com.employment.service.JobService;
import com.employment.service.StatisticsService;
import com.employment.vo.CompanyQualityVO;
import com.employment.vo.JobVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AssistantContextServiceTest {
    private final ResumeContentPort resumes = mock(ResumeContentPort.class);
    private final ApplicationService applications = mock(ApplicationService.class);
    private final ApplicationInsightService insights = mock(ApplicationInsightService.class);
    private final CompanyService companies = mock(CompanyService.class);
    private final JobService jobs = mock(JobService.class);
    private final CompanyQualityService quality = mock(CompanyQualityService.class);
    private final StatisticsService statistics = mock(StatisticsService.class);
    private final AiGatewayService gateway = mock(AiGatewayService.class);
    private AssistantContextService assistant;

    @BeforeEach
    void setUp() {
        assistant = new AssistantContextService(resumes, applications, insights, companies, jobs, quality,
                statistics, gateway, new ObjectMapper(), new HelpCatalog(new ObjectMapper()));
    }

    @Test
    void readsOnlyTheAuthenticatedStudentsResumeAndCarriesItIntoThePrompt() {
        when(resumes.loadAssistantText(23L)).thenReturn("【技能】Java");
        var context = assistant.forQuestion(23L, "STUDENT", "能怎么优化我的简历？", "", "/student/resume");
        verify(resumes).loadAssistantText(23L);
        assertThat(context.facts()).contains("本人默认简历摘要", "Java");
        assertThat(PromptTemplates.assistantSystem(context).content())
                .contains("当前用户角色是学生", "简历管理", "Java");
        verifyNoInteractions(companies, jobs, quality, statistics, gateway);
    }

    @Test
    void arbitraryPageCannotMakeAStudentLoadAdminOrCompanyFacts() {
        var context = assistant.forQuestion(23L, "STUDENT", "这个页面的数据按钮怎么用？", "", "/admin/dashboard");
        assertThat(context.facts()).isEqualTo("{}");
        assertThat(context.guide()).doesNotContain("数据看板", "企业资质");
        verifyNoInteractions(resumes, applications, insights, companies, jobs, quality, statistics, gateway);
    }

    @Test
    void listsOnlyCompanyJobsScopedByTheAuthenticatedCompany() {
        var company = new Company();
        company.setId(31L);
        company.setAuditStatus("APPROVED");
        when(companies.getByUserId(12L)).thenReturn(company);
        var row = JobVO.builder().title("后端实习").auditStatus("PENDING").build();
        when(jobs.pageCompanyJobs(eq(31L), any(), isNull()))
                .thenReturn(PageResult.of(List.of(row), 1, 1, 4));
        var context = assistant.forQuestion(12L, "COMPANY", "发布职位后为什么看不到？", "", "/enterprise/jobs");
        assertThat(context.facts()).contains("本企业资质状态", "后端实习", "待审核");
        verify(jobs).pageCompanyJobs(eq(31L), any(), isNull());
        verifyNoInteractions(resumes, applications, insights, statistics, gateway);
    }

    @Test
    void companyQualityRespectsTheSampleThresholdAndDegradesOnErrors() {
        when(quality.quality(12L))
                .thenReturn(CompanyQualityVO.builder().received(2).dataSufficient(false).build())
                .thenThrow(new IllegalStateException("internal error"));
        var context = assistant.forQuestion(12L, "COMPANY", "简历质量怎么解读？", "", null);
        assertThat(context.facts()).contains("样本不足").doesNotContain("本企业未查看投递");
        var unavailable = assistant.forQuestion(12L, "COMPANY", "简历质量怎么解读？", "", null);
        assertThat(unavailable.guide()).contains("企业工作台");
        assertThat(unavailable.facts()).contains("部分业务数据暂时不可用").doesNotContain("internal error");
    }

    @Test
    void adminContextIncludesOnlySummaryFields() {
        when(statistics.summaryCards()).thenReturn(Map.of(
                "totalCompanies", 3, "totalJobs", 9, "totalApplications", 20, "totalHired", 2,
                "employmentRate", "10.0%", "additionalValue", "ignored-example"));
        var context = assistant.forQuestion(1L, "ADMIN", "数据看板里的就业率和总投递是什么？", "", null);
        assertThat(context.facts()).contains("20", "10.0%").doesNotContain("ignored-example");
        verifyNoInteractions(resumes, applications, insights, companies, jobs, quality);
    }

    @Test
    void mockUsesRoleGuidanceWithoutClaimingToReadAccountData() {
        var context = assistant.forQuestion(12L, "COMPANY", "我怎么查看签到名单？", "", null);
        var job = new AiJob(AiScenario.ASSISTANT, List.of(), context.fallback());
        String reply = new MockProvider().stream(job).collectList().map(items -> String.join("", items))
                .block(Duration.ofSeconds(12));
        assertThat(reply).contains("当前使用平台规则问答", "报名名单", "签到");
        verifyNoInteractions(resumes, applications, insights, quality, statistics, gateway);
    }

    @Test
    void supportsFollowUpQuestionsAndMobilePageContext() {
        var followUp = assistant.forQuestion(23L, "STUDENT", "那下一步呢？", "活动怎么签到", null);
        assertThat(followUp.guide()).contains("签到须先报名");
        var mobilePage = assistant.forQuestion(23L, "STUDENT", "这里用不了是为什么？", "", "/m/resume");
        assertThat(mobilePage.guide()).contains("简历管理");
    }

    @Test
    void adminMayAskForStudentPublicInstructionsButLoadsNoStudentData() {
        var context = assistant.forQuestion(1L, "ADMIN", "学生控制台有哪些功能", "", "/admin/settings");
        assertThat(context.guide()).contains("求职助手", "投递与沟通", "日历与活动");
        assertThat(context.fallback()).contains("招聘沟通", "我的活动");
        assertThat(context.facts()).isEqualTo("{}");
        verifyNoInteractions(resumes, applications, insights, companies, jobs, quality, statistics, gateway);
    }
}
