/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class JobFilters {
    @Size(max = 40)
    private String tag;
    @Size(max = 150)
    private String major;
    @Size(max = 40)
    private String city;
    @Pattern(regexp = "实习|全职|兼职|")
    private String jobType;
    @Size(max = 50)
    private String industry;
    @Min(0) @Max(1000000)
    private Integer minSalary;
    @Positive
    private Long companyId;
}
