/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 管理员审核请求（通过/驳回附理由）
 */
@Data
@Schema(description = "审核请求")
public class AuditRequest {

    @NotNull(message = "approved 不能为空")
    @Schema(description = "是否通过：true 通过 / false 驳回", example = "true")
    private Boolean approved;

    @Schema(description = "驳回理由（驳回时必填）", example = "资质不符合要求")
    private String reason;
}