/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 简历附件 VO
 */
@Data
@Builder
@Schema(description = "简历附件")
public class AttachmentVO {

    @Schema(description = "附件ID")
    private Long id;

    @Schema(description = "所属简历ID")
    private Long resumeId;

    @Schema(description = "文件名")
    private String fileName;

    @Schema(description = "下载地址：/api/v1/files/{id}/download")
    private String downloadUrl;

    @Schema(description = "文件大小（字节）")
    private Long fileSize;

    @Schema(description = "上传时间")
    private LocalDateTime uploadTime;
}