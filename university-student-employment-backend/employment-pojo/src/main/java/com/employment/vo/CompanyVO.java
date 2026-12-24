/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 企业资料 VO（管理员审核列表 / 企业自查）
 */
@Data
@Builder
@Schema(description = "企业信息")
public class CompanyVO {

    @Schema(description = "企业ID")
    private Long id;

    @Schema(description = "用户名")
    private String username;

    @Schema(description = "企业名称")
    private String companyName;

    private String industry;
    private String introduction;
    private String workplace;
    private String perks;

    @Schema(description = "营业执照文件路径")
    private String licenseUrl;

    @Schema(description = "审核状态：PENDING/APPROVED/REJECTED")
    private String auditStatus;

    @Schema(description = "驳回理由")
    private String rejectReason;
}
