/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.dto.ResumeRequest;
import com.employment.security.LoginUser;
import com.employment.service.ResumeService;
import com.employment.vo.ResumeVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 简历接口：/api/v1/resumes（一人多份简历，is_default 标记默认对外使用）
 */
@Tag(name = "简历", description = "学生结构化简历（教育/项目/技能 JSON）+ PDF 附件")
@RestController
@RequestMapping("/api/v1/resumes")
@RequiredArgsConstructor
public class ResumeController {

    private final ResumeService resumeService;

    @Operation(summary = "查看默认简历", description = "兼容旧入口：默认对外使用的那份；缺行自动建空默认简历")
    @GetMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeVO> myResume(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeService.getMyResume(loginUser.getUserId()));
    }

    @Operation(summary = "保存/更新默认简历", description = "兼容旧入口：操作默认对外使用的简历")
    @PutMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeVO> saveResume(@Parameter(description = "简历请求体", required = true)
                                       @Valid @RequestBody ResumeRequest request,
                                       @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeService.saveMyResume(loginUser.getUserId(), request));
    }

    @Operation(summary = "我的全部简历", description = "多简历列表（默认排最前，其余按创建时间倒序）")
    @GetMapping
    @PreAuthorize("hasRole('STUDENT')")
    public Result<List<ResumeVO>> myResumes(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeService.listByStudent(loginUser.getUserId()));
    }

    @Operation(summary = "新建简历", description = "第一份自动设为默认；educationJson 传 \"[]\" 表示空简历")
    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeVO> createResume(@Parameter(description = "简历请求体", required = true)
                                         @Valid @RequestBody ResumeRequest request,
                                         @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeService.create(loginUser.getUserId(), request));
    }

    @Operation(summary = "查看某一份简历")
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeVO> getResume(@PathVariable("id") Long id,
                                      @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeService.getById(loginUser.getUserId(), id));
    }

    @Operation(summary = "更新某一份简历")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeVO> updateResume(@PathVariable("id") Long id,
                                         @Parameter(description = "简历请求体", required = true)
                                         @Valid @RequestBody ResumeRequest request,
                                         @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeService.update(loginUser.getUserId(), id, request));
    }

    @Operation(summary = "设为默认对外使用")
    @PutMapping("/{id}/default")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeVO> setDefault(@PathVariable("id") Long id,
                                       @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(resumeService.setDefault(loginUser.getUserId(), id));
    }

    @Operation(summary = "删除简历", description = "删除默认简历后自动把最新一份提升为默认")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Void> deleteResume(@PathVariable("id") Long id,
                                     @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        resumeService.delete(loginUser.getUserId(), id);
        return Result.ok();
    }
}