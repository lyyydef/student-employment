/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.dto.JobRequest;
import com.employment.dto.JobFilters;
import com.employment.entity.Company;
import com.employment.entity.Job;
import com.employment.security.LoginUser;
import com.employment.service.CompanyService;
import com.employment.service.JobService;
import com.employment.service.match.MatchService;
import com.employment.vo.JobSuggestionVO;
import com.employment.vo.JobVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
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

import java.util.List;

/**
 * 职位接口：/api/v1/jobs
 */
@Tag(name = "职位", description = "职位浏览/发布/管理")
@Validated
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;
    private final CompanyService companyService;
    private final MatchService matchService;

    @Operation(summary = "浏览/搜索职位（公开）", description = "仅返回已审核通过的职位，支持关键词、标签、专业和排序")
    @GetMapping("/jobs")
    public Result<PageResult<JobVO>> page(@Parameter(description = "分页参数（支持 keyword/sortField/sortOrder）")
                                          @Valid PageQuery query,
                                          @Valid JobFilters filters) {
        return Result.ok(jobService.pageApproved(query, filters));
    }

    @Operation(summary = "职位和标签搜索联想（公开）")
    @GetMapping("/jobs/suggestions")
    public Result<List<JobSuggestionVO>> suggestions(@RequestParam @Size(max = 100) String keyword) {
        return Result.ok(jobService.suggestions(keyword));
    }

    @Operation(summary = "职位详情")
    @GetMapping("/jobs/{id}")
    public Result<JobVO> detail(@Parameter(description = "职位ID", required = true) @PathVariable Long id,
                                @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Long companyId = null;
        if (loginUser != null && loginUser.isCompany()) {
            companyId = companyService.getByUserId(loginUser.getUserId()).getId();
        }
        return Result.ok(jobService.detail(id,
                loginUser == null ? null : loginUser.getUserId(),
                loginUser == null ? null : loginUser.getRoleKey(),
                companyId));
    }

    @Operation(summary = "企业发布职位", description = "需企业资质已审核通过；新职位进入待审核")
    @PostMapping("/jobs")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<JobVO> publish(@Parameter(description = "职位请求体", required = true) @Valid @RequestBody JobRequest request,
                                 @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company company = companyService.getByUserId(loginUser.getUserId());
        Job job = jobService.publish(company, request);
        return Result.ok(jobService.toVO(job));
    }

    @Operation(summary = "企业修改职位", description = "修改后重新进入待审核")
    @PutMapping("/jobs/{id}")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<JobVO> update(@Parameter(description = "职位ID", required = true) @PathVariable Long id,
                                @Parameter(description = "职位请求体", required = true) @Valid @RequestBody JobRequest request,
                                @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company company = companyService.getByUserId(loginUser.getUserId());
        Job job = jobService.update(company, id, request);
        return Result.ok(jobService.toVO(job));
    }

    @Operation(summary = "停止招聘", description = "仅已通过的职位可停止，停止后学生端不可见、不可新投递")
    @PutMapping("/jobs/{id}/close")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<JobVO> close(@Parameter(description = "职位ID", required = true) @PathVariable Long id,
                               @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company company = companyService.getByUserId(loginUser.getUserId());
        return Result.ok(jobService.toVO(jobService.close(company, id)));
    }

    @Operation(summary = "重新开放职位", description = "已停止的职位回到待审核，通过后才重新公开")
    @PutMapping("/jobs/{id}/reopen")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<JobVO> reopen(@Parameter(description = "职位ID", required = true) @PathVariable Long id,
                                @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company company = companyService.getByUserId(loginUser.getUserId());
        return Result.ok(jobService.toVO(jobService.reopen(company, id)));
    }

    @Operation(summary = "企业查看自己的职位", description = "全部审核状态，可按 auditStatus 过滤")
    @GetMapping("/company/jobs")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<PageResult<JobVO>> myJobs(@Parameter(description = "分页参数") @Valid PageQuery query,
                                            @Parameter(description = "审核状态过滤：PENDING/APPROVED/REJECTED")
                                            @RequestParam(required = false) String auditStatus,
                                            @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company company = companyService.getByUserId(loginUser.getUserId());
        return Result.ok(jobService.pageCompanyJobs(company.getId(), query, auditStatus));
    }

    @Operation(summary = "智能推荐职位（学生端）", description = "根据学生专业和技能与已审核职位进行匹配，按匹配度降序排列")
    @GetMapping("/jobs/match")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<List<MatchService.JobMatch>> match(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(matchService.matchApproved(loginUser.getUserId()));
    }
}
