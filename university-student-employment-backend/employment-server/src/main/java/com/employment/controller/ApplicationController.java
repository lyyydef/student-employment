/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.dto.ApplicationRequest;
import com.employment.dto.OfferRequest;
import com.employment.dto.ScreeningRejectRequest;
import com.employment.entity.Application;
import com.employment.entity.Company;
import com.employment.security.LoginUser;
import com.employment.service.ApplicationInsightService;
import com.employment.service.ApplicationService;
import com.employment.service.CompanyService;
import com.employment.service.MajorInsightService;
import com.employment.service.ResumeEffectService;
import com.employment.vo.ApplicationInsightVO;
import com.employment.vo.MajorInsightVO;
import com.employment.vo.ResumeEffectVO;
import com.employment.vo.ApplicationVO;
import com.employment.vo.CompanyApplicationVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 投递接口：/api/v1/applications（最小投递闭环）
 */
@Tag(name = "投递", description = "学生投递/撤回，企业查看，Offer 确认")
@Validated
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ApplicationController {

    private final ApplicationService applicationService;
    private final CompanyService companyService;
    private final ApplicationInsightService applicationInsightService;
    private final MajorInsightService majorInsightService;
    private final ResumeEffectService resumeEffectService;

    @Operation(summary = "学生投递简历（UC-01）",
            description = "每日限 10 个（1001）；撤回后 7 天冷却（1002）；同一职位不可重复投递（1004）")
    @PostMapping("/applications")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Application> apply(@Parameter(description = "投递请求体（jobId）", required = true)
                                     @Valid @RequestBody ApplicationRequest request,
                                     @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationService.apply(
                loginUser.getUserId(), request.getJobId(), request.getResumeId()));
    }

    @Operation(summary = "学生查看我的投递", description = "可按 status 过滤")
    @GetMapping("/applications")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<PageResult<ApplicationVO>> myApplications(@Parameter(description = "分页参数") @Valid PageQuery query,
                                                            @Parameter(description = "投递状态过滤")
                                                            @RequestParam(required = false) String status,
                                                            @Parameter(hidden = true)
                                                            @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationService.pageStudentApplications(loginUser.getUserId(), query, status));
    }

    @Operation(summary = "投递详情", description = "学生本人/职位所属企业/管理员可查")
    @GetMapping("/applications/{id}")
    public Result<ApplicationVO> detail(@Parameter(description = "投递记录ID", required = true) @PathVariable Long id,
                                        @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Application application = applicationService.requireById(id);
        if (loginUser.isStudent()) {
            applicationService.requireOwnedByStudent(loginUser.getUserId(), id);
        } else if (loginUser.isCompany()) {
            Company company = companyService.getByUserId(loginUser.getUserId());
            applicationService.requireOwnedByCompany(company, application);
        } else if (!loginUser.isAdmin()) {
            throw new com.employment.common.exception.BusinessException(403, "无权查看");
        }
        return Result.ok(applicationService.toStudentVOList(java.util.List.of(application)).get(0));
    }

    @Operation(summary = "学生撤回投递（UC-02）", description = "仅已投递/已查看状态可撤回")
    @PutMapping("/applications/{id}/withdraw")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Application> withdraw(@Parameter(description = "投递记录ID", required = true) @PathVariable Long id,
                                        @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationService.withdraw(loginUser.getUserId(), id));
    }

    @Operation(summary = "企业筛选拒绝简历")
    @PutMapping("/applications/{id}/reject")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<Application> reject(@PathVariable Long id, @Valid @RequestBody ScreeningRejectRequest request,
                                      @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationService.rejectScreening(loginUser.getUserId(), id, request.reason()));
    }

    @Operation(summary = "企业查看投递", description = "SUBMITTED -> VIEWED（幂等）")
    @PutMapping("/applications/{id}/view")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<Application> view(@Parameter(description = "投递记录ID", required = true) @PathVariable Long id,
                                    @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationService.view(loginUser.getUserId(), id));
    }

    @Operation(summary = "学生确认/拒绝 Offer（UC-04）", description = "accept=true 录用 / false 拒绝")
    @PutMapping("/applications/{id}/offer/confirm")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Application> confirmOffer(@Parameter(description = "投递记录ID", required = true) @PathVariable Long id,
                                            @Parameter(description = "Offer 确认请求体（accept: true/false）", required = true)
                                            @Valid @RequestBody OfferRequest request,
                                            @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationService.confirmOffer(loginUser.getUserId(), id, request.getAccept()));
    }

    @Operation(summary = "企业查看收到的投递/简历", description = "结构化预览 + PDF 附件下载（按 jobId/status 过滤）")
    @GetMapping("/company/applications")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<PageResult<CompanyApplicationVO>> receivedApplications(
            @Parameter(description = "分页参数") @Valid PageQuery query,
            @Parameter(description = "按职位ID过滤") @RequestParam(required = false) Long jobId,
            @Parameter(description = "按投递状态过滤") @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean completedInterviews,
            @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationService.pageCompanyApplications(loginUser.getUserId(), query, jobId, status, completedInterviews));
    }

    /**
     * 投递洞察（"投递策略教练"）。
     *
     * 🎤 答辩可讲：这是全项目**唯一一个"平台独占"的洞察**——
     * 简历工具知道你写了什么，但不知道你投递的**结果**；
     * 只有招聘平台同时握有"投递行为"与"最终结果"，
     * 才能把历史失败反推成可行动的建议（该早投、该补技能、卡在哪一轮）。
     *
     * 读接口、无副作用、无需事务。全部为聚合查询，查询次数与投递条数无关。
     */
    @Operation(summary = "学生投递洞察（投递策略教练）",
            description = "本人：响应速度/漏斗/轮次通过率/拒绝原因/今日额度；"
                    + "平台级：投递时机 vs 已读率对照。样本 <5 条时 dataSufficient=false")
    @GetMapping("/student/application-insight")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ApplicationInsightVO> applicationInsight(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(applicationInsightService.insight(loginUser.getUserId()));
    }

    @Operation(summary = "简历效果对比",
            description = "按本人已有简历比较已读率。每份少于 3 次投递时不给提升结论")
    @GetMapping("/student/resume-effect")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeEffectVO> resumeEffect(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeEffectService.effect(loginUser.getUserId()));
    }

    @Operation(summary = "同专业就业情报",
            description = "不含本人。专业精确匹配；同学少于 3 人或有效投递少于 5 条时不返回排行")
    @GetMapping("/student/major-insight")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<MajorInsightVO> majorInsight(
            @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(majorInsightService.insight(loginUser.getUserId()));
    }
}
