/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.assistant;

import com.employment.ai.assistant.AssistantKnowledge.Data;
import com.employment.ai.assistant.AssistantKnowledge.Topic;
import com.employment.ai.gateway.AiGatewayService;
import com.employment.ai.port.ResumeContentPort;
import com.employment.common.result.PageQuery;
import com.employment.help.HelpCatalog;
import com.employment.service.ApplicationInsightService;
import com.employment.service.ApplicationService;
import com.employment.service.CompanyQualityService;
import com.employment.service.CompanyService;
import com.employment.service.JobService;
import com.employment.service.StatisticsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantContextService {
    private final ResumeContentPort resumes;
    private final ApplicationService applications;
    private final ApplicationInsightService insights;
    private final CompanyService companies;
    private final JobService jobs;
    private final CompanyQualityService quality;
    private final StatisticsService statistics;
    private final AiGatewayService gateway;
    private final ObjectMapper json;
    private final HelpCatalog help;

    public Context forQuestion(long userId, String roleKey, String question, String previousQuestion, String page) {
        String role = switch (roleKey) {
            case "STUDENT" -> "学生";
            case "COMPANY" -> "企业";
            case "ADMIN" -> "管理员";
            default -> "平台用户";
        };
        List<Topic> topics = AssistantKnowledge.find(roleKey, question, previousQuestion, page);
        String rules = topics.stream().map(t -> t.title() + "：" + t.guide()).collect(Collectors.joining("\n"));
        var articles = help.find(roleKey, question, previousQuestion);
        String overview = help.overview(roleKey, question);
        String instructions = articles.stream().map(HelpCatalog.Article::instructions).collect(Collectors.joining("\n\n"));
        String guide = Stream.of(rules, overview, instructions).filter(text -> !text.isBlank())
                .collect(Collectors.joining("\n\n"));
        var facts = new LinkedHashMap<String, Object>();
        for (Data data : topics.stream().map(Topic::data).distinct().toList()) {
            try {
                addFacts(facts, data, userId);
            } catch (RuntimeException e) {
                log.warn("助手未能读取 {} 的业务数据：{}", data, e.getClass().getSimpleName());
                facts.put("数据读取状态", "部分业务数据暂时不可用，请以相应页面为准");
            }
        }
        String fallback;
        if (!overview.isBlank()) {
            fallback = overview;
        } else if (!articles.isEmpty()) {
            fallback = articles.getFirst().instructions() + "\n\n可从助手面板顶部打开帮助中心查看其他指南。";
        } else {
            fallback = topics.isEmpty()
                    ? "可以问我当前账号能使用的页面、业务流程或常见报错。请告诉我你在哪个页面、想做什么。"
                    : topics.stream().limit(2).map(t -> t.title() + "\n" + t.guide()).collect(Collectors.joining("\n\n"));
        }
        return new Context(role, guide, json.valueToTree(facts).toString(), "当前使用平台规则问答。\n\n" + fallback);
    }

    private void addFacts(Map<String, Object> facts, Data data, long userId) {
        switch (data) {
            case NONE -> { }
            case STUDENT_RESUME -> {
                String text = resumes.loadAssistantText(userId);
                if (text != null && !text.isBlank()) {
                    facts.put("本人默认简历摘要", shorten(text, 1800));
                } else {
                    facts.put("本人默认简历状态", "未读取到已保存的简历内容");
                }
            }
            case STUDENT_APPLICATIONS -> addStudentApplications(facts, userId);
            case COMPANY_PROFILE, COMPANY_JOBS -> {
                var company = companies.getByUserId(userId);
                if (company != null) {
                    facts.put("本企业资质状态", auditStatus(company.getAuditStatus()));
                    if (("PENDING".equals(company.getAuditStatus()) || "REJECTED".equals(company.getAuditStatus()))
                            && (company.getLicenseUrl() == null || company.getLicenseUrl().isBlank())) {
                        facts.put("本企业资质材料", "未提交营业执照附件");
                    }
                    if (data == Data.COMPANY_JOBS) {
                        var query = new PageQuery();
                        query.setPageSize(4);
                        var page = jobs.pageCompanyJobs(company.getId(), query, null);
                        facts.put("本企业职位总数", page.getTotal());
                        facts.put("本企业最近职位及审核状态", page.getList().stream()
                                .limit(4).map(row -> shorten(row.getTitle(), 72)
                                        + "（" + auditStatus(row.getAuditStatus()) + "）").toList());
                    }
                }
            }
            case COMPANY_QUALITY -> {
                var dataQuality = quality.quality(userId);
                if (dataQuality != null) {
                    facts.put("本企业收到的投递", dataQuality.getReceived());
                    if (Boolean.TRUE.equals(dataQuality.getDataSufficient())) {
                        facts.put("本企业未查看投递", dataQuality.getNotViewed());
                        facts.put("本企业专业不符投递", dataQuality.getMajorMismatch());
                    } else {
                        facts.put("本企业投递样本", "样本不足，未生成质量明细");
                    }
                }
            }
            case ADMIN_COUNTS -> {
                Map<String, Object> cards = statistics.summaryCards();
                facts.put("审核通过的企业数", cards.get("totalCompanies"));
                facts.put("在招职位数", cards.get("totalJobs"));
                facts.put("投递记录数", cards.get("totalApplications"));
                facts.put("去重后的录用学生数", cards.get("totalHired"));
                facts.put("就业率", cards.get("employmentRate"));
            }
            case AI_STATUS -> {
                facts.put("当前 AI 模式", gateway.mode().name());
                facts.put("厂商是否已配置", gateway.availability());
            }
        }
    }

    private void addStudentApplications(Map<String, Object> facts, long userId) {
        var insight = insights.insight(userId);
        if (insight != null) {
            facts.put("本人投递样本数", insight.getSampleSize());
            facts.put("本人样本足以分析", insight.getDataSufficient());
            var funnel = insight.getFunnel();
            if (funnel != null) {
                facts.put("本人已被查看投递", funnel.getViewed());
                facts.put("本人进入面试投递", funnel.getInterviewed());
                facts.put("本人录用投递", funnel.getHired());
            }
            var quota = insight.getQuotaToday();
            if (quota != null) {
                facts.put("本人今日剩余投递", quota.getRemaining());
                facts.put("每日投递上限", quota.getLimit());
            }
            var timing = insight.getTimingInsight();
            if (timing != null && Boolean.TRUE.equals(timing.getPlatformWide()) && timing.getConclusion() != null) {
                facts.put("平台对照数据", shorten(timing.getConclusion(), 250));
            }
        }
        var query = new PageQuery();
        query.setPageSize(3);
        var page = applications.pageStudentApplications(userId, query, null);
        if (page != null && page.getList() != null && !page.getList().isEmpty()) {
            facts.put("本人最近投递的职位及状态", page.getList().stream()
                    .limit(3).map(row -> shorten(row.getJobTitle(), 72) + "（"
                            + (row.getStatusDesc() == null ? "状态未知" : row.getStatusDesc()) + "）").toList());
        }
    }

    private static String auditStatus(String status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case "PENDING" -> "待审核";
            case "APPROVED" -> "已通过";
            case "REJECTED" -> "已驳回";
            case "CLOSED" -> "已停止招聘";
            default -> "未知";
        };
    }

    private static String shorten(String text, int limit) {
        return text == null ? "" : text.substring(0, Math.min(text.length(), limit));
    }

    public record Context(String role, String guide, String facts, String fallback) {}
}
