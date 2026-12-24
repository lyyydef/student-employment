/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 职位发布/修改请求
 */
@Data
@Schema(description = "职位请求")
public class JobRequest {

    @NotBlank(message = "职位名称不能为空")
    @Size(max = 100, message = "职位名称最长 100 字")
    @Schema(description = "职位名称", example = "Java开发工程师")
    private String title;

    @NotBlank(message = "职位描述不能为空")
    @Schema(description = "职位描述", example = "负责后端服务开发和维护")
    private String description;

    @NotBlank(message = "任职要求不能为空")
    @Schema(description = "任职要求", example = "熟练掌握 Java、Spring Boot")
    private String requirement;

    @Size(max = 50, message = "薪资描述最长 50 字")
    @Schema(description = "薪资范围", example = "15k-25k")
    private String salary;

    @Size(max = 50, message = "专业要求最长 50 字")
    @Schema(description = "专业要求", example = "计算机相关专业")
    private String major;

    @jakarta.validation.Valid
    private JobConditions conditions;
}
