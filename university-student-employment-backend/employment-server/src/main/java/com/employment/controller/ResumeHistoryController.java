/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.*;
import com.employment.security.LoginUser;
import com.employment.service.*;
import com.employment.vo.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ResumeHistoryController {
    private final ResumeHistoryService history;
    private final ApplicationSnapshotService snapshots;
    private final FileService files;

    @Operation(summary = "投递时的简历快照", description = "学生本人、接收企业、管理员；旧投递返回 snapshotAvailable=false")
    @GetMapping("/applications/{id}/resume-snapshot")
    public Result<ApplicationSnapshotVO> snapshot(@PathVariable Long id, @AuthenticationPrincipal LoginUser user) {
        return Result.ok(snapshots.read(id, user));
    }

    @Operation(summary = "下载该投递包含的历史附件")
    @GetMapping("/applications/{id}/resume-snapshot/attachments/{attachmentId}/download")
    public ResponseEntity<Resource> snapshotFile(@PathVariable Long id, @PathVariable Long attachmentId,
                                                 @AuthenticationPrincipal LoginUser user) {
        var file = snapshots.file(id, attachmentId, user);
        return files.readStored(file.getFilePath(), file.getFileName());
    }

    @Operation(summary = "简历版本列表", description = "仅本人及管理员，支持已删除简历，分页不含正文")
    @GetMapping("/resumes/{id}/versions")
    public Result<PageResult<ResumeVersionSummaryVO>> versions(@PathVariable Long id, @Valid PageQuery query,
                                                               @AuthenticationPrincipal LoginUser user) {
        return Result.ok(history.list(id, query, user));
    }

    @Operation(summary = "读取指定简历版本", description = "企业只能通过投递快照读取收到的版本")
    @GetMapping("/resumes/{id}/versions/{number}")
    public Result<ResumeVersionVO> version(@PathVariable Long id, @PathVariable @Min(1) int number,
                                           @AuthenticationPrincipal LoginUser user) {
        return Result.ok(history.toVO(history.requireOwnedVersion(id, number, user),
                "/api/v1/resumes/" + id + "/versions/" + number + "/attachments/"));
    }

    @Operation(summary = "下载指定简历版本的附件", description = "仅本人及管理员")
    @GetMapping("/resumes/{id}/versions/{number}/attachments/{attachmentId}/download")
    public ResponseEntity<Resource> versionFile(@PathVariable Long id, @PathVariable @Min(1) int number,
                                                @PathVariable Long attachmentId, @AuthenticationPrincipal LoginUser user) {
        var file = history.requireFile(history.requireOwnedVersion(id, number, user), attachmentId);
        return files.readStored(file.getFilePath(), file.getFileName());
    }
}
