/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 管理员封禁/解封用户请求（1 正常 / 0 封禁）
 */
@Data
@Schema(description = "用户状态请求")
public class UserStatusRequest {

    @NotNull(message = "status 不能为空")
    @Min(value = 0, message = "status 只能是 0 或 1")
    @Max(value = 1, message = "status 只能是 0 或 1")
    @Schema(description = "状态：1 正常 / 0 封禁", example = "1")
    private Integer status;
}