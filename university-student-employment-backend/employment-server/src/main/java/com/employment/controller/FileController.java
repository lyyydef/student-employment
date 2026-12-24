/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.dto.ResumeRequest;
import com.employment.security.LoginUser;
import com.employment.service.FileService;
import com.employment.service.CompanyService;
import com.employment.vo.AttachmentVO;
import com.employment.vo.ResumeVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 文件接口：/api/v1/files（仅 PDF、<=5MB、UUID 重命名、本地存储）
 */
@Tag(name = "文件", description = "简历附件/营业执照上传与鉴权下载")
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;
    private final CompanyService companyService;

    @Operation(summary = "上传 PDF 并创建简历")
    @PostMapping(value = "/resume", consumes = "multipart/form-data")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<ResumeVO> createResumeFromPdf(@RequestPart("resume") @Valid ResumeRequest resume,
                                              @RequestPart("file") MultipartFile file,
                                              @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(fileService.createResumeFromPdf(loginUser.getUserId(), resume, file));
    }

    @Operation(summary = "上传简历 PDF 附件", description = "学生专属，绑定到指定简历（resumeId 为空时绑定默认简历）")
    @PostMapping("/upload")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<AttachmentVO> uploadResume(@Parameter(description = "PDF 附件，<=5MB", required = true)
                                             @RequestParam("file") MultipartFile file,
                                             @Parameter(description = "目标简历ID（可选）") @RequestParam(value = "resumeId", required = false) Long resumeId,
                                             @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(fileService.uploadResumeAttachment(loginUser.getUserId(), resumeId, file));
    }

    @Operation(summary = "删除当前简历的 PDF 附件", description = "仅限简历所有者，已保存的历史版本和投递快照保留附件")
    @DeleteMapping("/{fileId}")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Void> deleteResumeAttachment(@PathVariable Long fileId,
                                               @AuthenticationPrincipal LoginUser loginUser) {
        fileService.deleteResumeAttachment(loginUser.getUserId(), fileId);
        return Result.ok();
    }

    @Operation(summary = "上传营业执照", description = "企业专属，返回本企业的内部文件引用")
    @PostMapping("/upload-license")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<Map<String, String>> uploadLicense(@Parameter(description = "营业执照图片", required = true)
                                                     @RequestParam("file") MultipartFile file,
                                                     @AuthenticationPrincipal LoginUser loginUser) {
        Long companyId = companyService.getByUserId(loginUser.getUserId()).getId();
        return Result.ok(Map.of("url", fileService.uploadLicense(companyId, file)));
    }

    @Operation(summary = "下载当前简历附件",
            description = "学生本人和管理员可访问。企业应使用投递快照提供的下载地址。")
    @GetMapping("/{fileId}/download")
    public ResponseEntity<Resource> download(@Parameter(description = "文件ID", required = true) @PathVariable Long fileId,
                                             @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return fileService.download(fileId, loginUser);
    }
}
