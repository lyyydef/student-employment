/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 学生简历 VO（结构化 + PDF 附件列表）
 */
@Data
@Builder
@Schema(description = "简历信息")
public class ResumeVO {

    @Schema(description = "简历ID")
    private Long id;

    @Schema(description = "学生ID")
    private Long studentId;

    @Schema(description = "简历标题")
    private String title;

    @Schema(description = "是否默认对外使用")
    private Integer isDefault;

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

    @Schema(description = "附件列表")
    private List<AttachmentVO> attachments;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}