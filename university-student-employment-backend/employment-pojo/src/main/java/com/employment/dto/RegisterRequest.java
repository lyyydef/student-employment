/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求（仅开放学生/企业注册；管理员由 data.sql 预置）
 */
@Data
@Schema(description = "注册请求")
public class RegisterRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 20, message = "用户名长度 3~20 位")
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "用户名只能包含字母、数字、下划线")
    @Schema(description = "用户名（3~20位字母、数字、下划线）", example = "zhangsan")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度 6~32 位")
    @Schema(description = "密码（6~32位）", example = "123456")
    private String password;

    @NotBlank(message = "角色不能为空")
    @Pattern(regexp = "STUDENT|COMPANY", message = "角色只能是 STUDENT 或 COMPANY")
    @Schema(description = "角色：STUDENT / COMPANY", example = "STUDENT")
    private String roleKey;

    @Schema(description = "真实姓名（学生注册）", example = "张三")
    private String realName;

    @Schema(description = "专业（学生注册）", example = "计算机科学与技术")
    private String major;

    @Schema(description = "毕业年份", example = "2026")
    private Integer graduationYear;

    @Schema(description = "学历", example = "本科")
    private String education;

    @Schema(description = "企业名称（企业注册）", example = "某某科技有限公司")
    private String companyName;
}