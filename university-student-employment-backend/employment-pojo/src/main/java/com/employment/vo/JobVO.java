/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import com.employment.dto.JobConditions;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 职位 VO
 */
@Data
@Builder
@Schema(description = "职位信息")
public class JobVO {

    @Schema(description = "职位ID")
    private Long id;

    @Schema(description = "企业ID")
    private Long companyId;

    @Schema(description = "企业名称")
    private String companyName;

    @Schema(description = "职位名称")
    private String title;

    @Schema(description = "职位描述")
    private String description;

    @Schema(description = "任职要求")
    private String requirement;

    @Schema(description = "薪资范围")
    private String salary;

    @Schema(description = "专业要求")
    private String major;

    private JobConditions conditions;
    private Integer remainingSlots;
    private boolean companyPublished;
    private boolean recruiting;

    @Schema(description = "从职位标题、描述和任职要求识别的分类、技能和专业标签")
    private List<JobTagVO> tags;

    @Schema(description = "审核状态：PENDING/APPROVED/REJECTED")
    private String auditStatus;

    @Schema(description = "驳回理由（审核被驳回时才有值）", nullable = true)
    private String rejectReason;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}
