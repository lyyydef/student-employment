/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 刷新 Token 请求
 */
@Data
@Schema(description = "刷新Token请求")
public class RefreshRequest {

    @NotBlank(message = "refreshToken 不能为空")
    @Schema(description = "Refresh Token（7天有效）", example = "eyJhbGciOiJIUzI1NiJ9...")
    private String refreshToken;
}