/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.dto.InterviewFeedbackRequest;
import com.employment.dto.InterviewInviteRequest;
import com.employment.entity.InterviewRecord;
import com.employment.security.LoginUser;
import com.employment.service.InterviewService;
import com.employment.vo.InterviewVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 面试接口：/api/v1/interviews（固定多轮：初试 -> 复试 -> 终面）
 */
@Tag(name = "面试", description = "企业邀约/反馈，学生确认（RESTful）")
@RestController
@RequestMapping("/api/v1/interviews")
@RequiredArgsConstructor
public class InterviewController {

    private final InterviewService interviewService;

    @Operation(summary = "企业发起面试邀约（UC-03）",
            description = "固定轮次：初试->复试->终面；通过后自动推进下一轮")
    @PostMapping("/{applicationId}/invite")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<InterviewVO> invite(@Parameter(description = "投递记录ID", required = true) @PathVariable Long applicationId,
                                      @Parameter(description = "面试邀约内容", required = true) @Valid @RequestBody InterviewInviteRequest request,
                                      @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        InterviewRecord record = interviewService.invite(loginUser.getUserId(), applicationId, request);
        return Result.ok(InterviewService.toVO(record));
    }

    public record Selection(String selectedTime) { }

    @Operation(summary = "学生确认面试邀约", description = "RESTful API：PUT /api/v1/interviews/{id}/confirm")
    @PutMapping("/{id}/confirm")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<InterviewVO> confirm(@Parameter(description = "面试记录ID", required = true) @PathVariable Long id,
                                       @RequestBody(required = false) Selection selection,
                                       @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(InterviewService.toVO(interviewService.confirm(loginUser.getUserId(), id,
                selection == null ? null : selection.selectedTime())));
    }

    @Operation(summary = "企业反馈面试结果",
            description = "PASS 通过（终面通过自动发 Offer；非终面自动推进下一轮）/ FAIL 淘汰（流程终止）")
    @PutMapping("/{id}/feedback")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<InterviewVO> feedback(@Parameter(description = "面试记录ID", required = true) @PathVariable Long id,
                                        @Parameter(description = "面试反馈内容", required = true) @Valid @RequestBody InterviewFeedbackRequest request,
                                        @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(InterviewService.toVO(interviewService.feedback(loginUser.getUserId(), id, request)));
    }

    @Operation(summary = "查看投递的全部面试轮次", description = "学生本人/职位所属企业/管理员")
    @GetMapping("/records/{applicationId}")
    public Result<List<InterviewVO>> records(@Parameter(description = "投递记录ID", required = true) @PathVariable Long applicationId,
                                             @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(interviewService.listByApplicationChecked(applicationId, loginUser));
    }
}
