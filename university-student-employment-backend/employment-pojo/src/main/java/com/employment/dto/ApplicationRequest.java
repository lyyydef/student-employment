/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 学生投递请求
 */
@Data
@Schema(description = "学生投递请求")
public class ApplicationRequest {

    @NotNull(message = "jobId 不能为空")
    @Schema(description = "职位ID", example = "1")
    private Long jobId;

    @Schema(description = "使用的简历ID；为空时使用默认简历")
    private Long resumeId;
}