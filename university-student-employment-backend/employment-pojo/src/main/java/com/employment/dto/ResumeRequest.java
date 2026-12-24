/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 简历结构化信息请求（教育经历/项目经历/技能，JSON 数组文本）
 */
@Data
@Schema(description = "简历请求")
public class ResumeRequest {

    @Schema(description = "简历标题(可选)", example = "2026秋招-后端")
    @Size(max = 100, message = "简历标题过长")
    private String title;

    @NotBlank(message = "教育经历不能为空")
    @Size(max = 4000, message = "教育经历过长")
    @Schema(description = "教育经历（JSON 数组）", example = "[{\"school\":\"XX大学\",\"major\":\"计算机\",\"degree\":\"本科\"}]")
    private String educationJson;

    @Size(max = 8000, message = "项目经历过长")
    @Schema(description = "项目经历（JSON 数组）", example = "[{\"name\":\"电商平台\",\"desc\":\"负责后端开发\"}]")
    private String projectJson;

    @Size(max = 2000, message = "技能描述过长")
    @Schema(description = "技能描述（JSON 数组）", example = "[\"Java\",\"Spring Boot\",\"MySQL\"]")
    private String skillJson;

    @Size(max = 500, message = "个人简介过长")
    @Schema(description = "个人简介")
    private String summary;

    @Size(max = 100, message = "求职意向过长")
    @Schema(description = "求职意向")
    private String intention;

    @Size(max = 20, message = "联系电话过长")
    private String phone;

    @Size(max = 100, message = "邮箱过长")
    private String email;

    @Size(max = 50, message = "城市过长")
    private String city;

    @Size(max = 200, message = "个人主页过长")
    private String github;

    @Size(max = 8000, message = "实习经历过长")
    @Schema(description = "实习经历（JSON 数组）")
    private String internshipJson;

    @Size(max = 4000, message = "校园经历过长")
    @Schema(description = "校园经历与证书（JSON 数组）")
    private String campusJson;
}