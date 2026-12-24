/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.dto.AnnouncementRequest;
import com.employment.dto.AuditRequest;
import com.employment.dto.BulkUserStatusRequest;
import com.employment.dto.UserStatusRequest;
import com.employment.security.LoginUser;
import com.employment.service.AdminService;
import com.employment.service.AnnouncementService;
import com.employment.service.JobService;
import com.employment.service.StatisticsService;
import com.employment.vo.AnnouncementVO;
import com.employment.vo.CompanyVO;
import com.employment.vo.JobVO;
import com.employment.vo.UserVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
import java.util.Map;

/**
 * 管理员接口：/api/v1/admin（审核、用户管理、公告发布）
 */
@Tag(name = "管理员", description = "企业资质/职位审核、用户封禁、公告发布")
@Validated
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final JobService jobService;
    private final AnnouncementService announcementService;
    private final StatisticsService statisticsService;

    // ---------- 企业审核 ----------

    @Operation(summary = "企业列表", description = "可按 auditStatus 过滤")
    @GetMapping("/companies")
    public Result<PageResult<CompanyVO>> companies(@Parameter(description = "分页参数") @Valid PageQuery query,
                                                   @Parameter(description = "审核状态过滤：PENDING/APPROVED/REJECTED")
                                                   @RequestParam(required = false) String auditStatus,
                                                   @RequestParam(required = false) String keyword) {
        return Result.ok(adminService.pageCompanies(query, auditStatus, keyword));
    }

    @Operation(summary = "审核企业资质", description = "通过/驳回（驳回附理由），结果通知企业")
    @PutMapping("/companies/{id}/audit")
    public Result<Void> auditCompany(@Parameter(description = "企业ID", required = true) @PathVariable Long id,
                                     @Parameter(description = "审核请求体（approved/reason）", required = true)
                                     @Valid @RequestBody AuditRequest request,
                                     @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        adminService.auditCompany(id, request.getApproved(), request.getReason(), loginUser.getUserId());
        return Result.ok();
    }

    // ---------- 职位审核 ----------

    @Operation(summary = "职位列表", description = "可按 auditStatus 过滤")
    @GetMapping("/jobs")
    public Result<PageResult<JobVO>> jobs(@Parameter(description = "分页参数") @Valid PageQuery query,
                                          @Parameter(description = "审核状态过滤：PENDING/APPROVED/REJECTED/CLOSED")
                                          @RequestParam(required = false) String auditStatus) {
        return Result.ok(jobService.pageAdmin(query, auditStatus));
    }

    @Operation(summary = "审核职位（UC-05）", description = "通过/驳回（驳回附理由），结果通知企业")
    @PutMapping("/jobs/{id}/audit")
    public Result<Void> auditJob(@Parameter(description = "职位ID", required = true) @PathVariable Long id,
                                 @Parameter(description = "审核请求体（approved/reason）", required = true)
                                 @Valid @RequestBody AuditRequest request,
                                 @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        adminService.auditJob(id, request.getApproved(), request.getReason(), loginUser.getUserId());
        return Result.ok();
    }

    @Operation(summary = "下线招聘中的职位", description = "已通过的职位立即停止公开，需填写理由")
    @PutMapping("/jobs/{id}/offline")
    public Result<Void> offlineJob(@Parameter(description = "职位ID", required = true) @PathVariable Long id,
                                   @Parameter(description = "下线理由", required = true) @Valid @RequestBody AuditRequest request,
                                   @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        jobService.offline(id, request.getReason());
        return Result.ok();
    }

    // ---------- 用户管理 ----------

    @Operation(summary = "用户列表", description = "可按 roleKey/keyword 过滤")
    @GetMapping("/users")
    public Result<PageResult<UserVO>> users(@Parameter(description = "分页参数") @Valid PageQuery query,
                                            @Parameter(description = "角色过滤：STUDENT/COMPANY/ADMIN")
                                            @RequestParam(required = false) String roleKey,
                                            @Parameter(description = "用户名/姓名关键词搜索")
                                            @RequestParam(required = false) String keyword) {
        return Result.ok(adminService.pageUsers(query, roleKey, keyword));
    }

    @Operation(summary = "封禁/解封用户", description = "status: 1 正常 / 0 封禁")
    @PutMapping("/users/{id}/status")
    public Result<Void> updateUserStatus(@Parameter(description = "用户ID", required = true) @PathVariable Long id,
                                         @Parameter(description = "用户状态请求体（status: 1正常/0封禁）", required = true)
                                         @Valid @RequestBody UserStatusRequest request,
                                         @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        adminService.updateUserStatus(id, request.getStatus(), loginUser.getUserId());
        return Result.ok();
    }

    @Operation(summary = "批量封禁或解封用户", description = "一个批次最多 100 个账号，返回实际变更数量")
    @PutMapping("/users/batch-status")
    public Result<Integer> updateUsersStatus(@Valid @RequestBody BulkUserStatusRequest request,
                                             @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(adminService.updateUsersStatus(request.userIds(), request.status(), loginUser.getUserId()));
    }

    // ---------- 公告 ----------

    @Operation(summary = "发布公告")
    @PostMapping("/announcements")
    public Result<AnnouncementVO> publishAnnouncement(@Parameter(description = "公告内容", required = true)
                                                      @Valid @RequestBody AnnouncementRequest request,
                                                      @Parameter(hidden = true)
                                                      @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(announcementService.publish(request, loginUser.getUserId()));
    }

    // ---------- P2 数据看板 ----------

    @Operation(summary = "仪表盘数字卡片", description = "学生数/企业数/职位数/投递数/录用数/面试中数/就业率")
    @GetMapping("/statistics/summary")
    public Result<Map<String, Object>> summaryCards() {
        return Result.ok(statisticsService.summaryCards());
    }

    @Operation(summary = "各专业就业率", description = "按专业统计投递数和录用数及就业率")
    @GetMapping("/statistics/employment-rate-by-major")
    public Result<List<Map<String, Object>>> employmentRateByMajor() {
        return Result.ok(statisticsService.employmentRateByMajor());
    }

    @Operation(summary = "热门职位Top10", description = "按投递量降序的热门职位前十")
    @GetMapping("/statistics/top10-hot-jobs")
    public Result<List<Map<String, Object>>> top10HotJobs() {
        return Result.ok(statisticsService.top10HotJobs());
    }

    @Operation(summary = "近7天投递趋势", description = "最近7天每天的投递数量")
    @GetMapping("/statistics/last7days-trend")
    public Result<List<Map<String, Object>>> last7DaysTrend() {
        return Result.ok(statisticsService.last7DaysTrend());
    }

    @Operation(summary = "招聘转化漏斗", description = "已投递→已查看→面试中→待确认Offer→已录用 各阶段数量")
    @GetMapping("/statistics/recruitment-funnel")
    public Result<List<Map<String, Object>>> recruitmentFunnel() {
        return Result.ok(statisticsService.recruitmentFunnel());
    }
}
