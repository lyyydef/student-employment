/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public record BulkUserStatusRequest(
        @NotNull @Size(min = 1, max = 100) List<@NotNull @Positive Long> userIds,
        @NotNull @Min(0) @Max(1) Integer status) {
}
