/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.dto.RescheduleDecisionRequest;
import com.employment.dto.RescheduleRequest;
import com.employment.entity.InterviewReschedule;
import com.employment.security.LoginUser;
import com.employment.service.InterviewRescheduleService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class InterviewRescheduleController {
    private final InterviewRescheduleService reschedules;

    @Operation(summary = "学生申请面试改期")
    @PostMapping("/interviews/{id}/reschedule-requests")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<InterviewReschedule> request(@PathVariable Long id,
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody RescheduleRequest input) {
        return Result.ok(reschedules.request(id, user.getUserId(), input));
    }

    @Operation(summary = "分页查询本轮改期历史")
    @GetMapping("/interviews/{id}/reschedule-requests")
    public Result<PageResult<InterviewReschedule>> history(@PathVariable Long id,
            @AuthenticationPrincipal LoginUser user, @Valid PageQuery query) {
        return Result.ok(reschedules.history(id, user, query));
    }

    @Operation(summary = "企业审批面试改期申请")
    @PutMapping("/interview-reschedule-requests/{id}/decision")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<InterviewReschedule> decide(@PathVariable Long id,
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody RescheduleDecisionRequest input) {
        return Result.ok(reschedules.decide(id, user.getUserId(), input));
    }
}
