/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 当前用户信息 VO
 */
@Data
@Builder
@Schema(description = "用户信息")
public class UserVO {

    @Schema(description = "用户ID")
    private Long id;

    @Schema(description = "用户名")
    private String username;

    @Schema(description = "角色：STUDENT/COMPANY/ADMIN")
    private String roleKey;

    @Schema(description = "状态：1 正常 / 0 封禁")
    private Integer status;

    @Schema(description = "学生ID（仅学生角色有值）", nullable = true)
    private Long studentId;

    @Schema(description = "真实姓名（仅学生角色有值）", nullable = true)
    private String realName;

    @Schema(description = "专业（仅学生角色有值）", nullable = true)
    private String major;

    @Schema(description = "毕业年份（仅学生角色有值）", nullable = true)
    private Integer graduationYear;

    @Schema(description = "学历（仅学生角色有值）", nullable = true)
    private String education;

    @Schema(description = "企业ID（仅企业角色有值）", nullable = true)
    private Long companyId;

    @Schema(description = "企业名称（仅企业角色有值）", nullable = true)
    private String companyName;

    @Schema(description = "企业审核状态（仅企业角色有值）", nullable = true)
    private String companyAuditStatus;

    @Schema(description = "企业驳回理由（仅企业角色有值）", nullable = true)
    private String companyRejectReason;
}