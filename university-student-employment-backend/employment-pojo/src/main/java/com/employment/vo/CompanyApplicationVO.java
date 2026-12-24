/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 企业视角收到的投递/简历 VO（结构化预览 + 附件）
 */
@Data
@Builder
@Schema(description = "投递记录（企业视角，含简历）")
public class CompanyApplicationVO {

    @Schema(description = "投递记录ID")
    private Long id;

    private boolean snapshotAvailable;
    private Integer resumeVersion;

    @Schema(description = "职位ID")
    private Long jobId;

    @Schema(description = "职位名称")
    private String jobTitle;

    @Schema(description = "投递状态")
    private String status;

    @Schema(description = "投递状态描述")
    private String statusDesc;

    @Schema(description = "学生ID")
    private Long studentId;

    @Schema(description = "学生姓名")
    private String studentName;

    @Schema(description = "专业")
    private String major;

    @Schema(description = "毕业年份")
    private Integer graduationYear;

    @Schema(description = "学历")
    private String education;

    @Schema(description = "教育经历（JSON）")
    private String educationJson;

    @Schema(description = "项目经历（JSON）")
    private String projectJson;

    @Schema(description = "技能描述（JSON）")
    private String skillJson;

    @Schema(description = "个人简介")
    private String summary;

    @Schema(description = "求职意向")
    private String intention;

    private String phone;
    private String email;
    private String city;
    private String github;

    @Schema(description = "实习经历（JSON）")
    private String internshipJson;

    @Schema(description = "校园经历与证书（JSON）")
    private String campusJson;

    @Schema(description = "投递快照的全部附件")
    private List<AttachmentVO> attachments;

    @Schema(description = "首个附件，兼容旧前端")
    private AttachmentVO attachment;

    @Schema(description = "投递时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}