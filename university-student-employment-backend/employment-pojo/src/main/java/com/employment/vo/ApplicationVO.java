/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学生视角投递记录 VO
 */
@Data
@Builder
@Schema(description = "投递记录（学生视角）")
public class ApplicationVO {

    @Schema(description = "投递记录ID")
    private Long id;

    @Schema(description = "职位ID")
    private Long jobId;

    @Schema(description = "职位名称")
    private String jobTitle;

    @Schema(description = "薪资范围")
    private String salary;

    @Schema(description = "企业名称")
    private String companyName;

    @Schema(description = "投递状态")
    private String status;

    @Schema(description = "投递状态描述")
    private String statusDesc;

    @Schema(description = "拒绝理由码")
    private String rejectReason;

    @Schema(description = "拒绝理由描述")
    private String rejectReasonDesc;

    @Schema(description = "简历ID")
    private Long resumeId;

    @Schema(description = "投递时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}