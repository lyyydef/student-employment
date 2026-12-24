/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 学生确认/拒绝 Offer 请求
 */
@Data
@Schema(description = "Offer确认请求")
public class OfferRequest {

    @NotNull(message = "accept 不能为空")
    @Schema(description = "true 接受Offer / false 拒绝", example = "true")
    private Boolean accept;
}