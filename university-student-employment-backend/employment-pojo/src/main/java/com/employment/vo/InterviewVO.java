/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 面试记录 VO
 */
@Data
@Builder
@Schema(description = "面试记录")
public class InterviewVO {

    @Schema(description = "面试记录ID")
    private Long id;

    @Schema(description = "投递记录ID")
    private Long applicationId;

    @Schema(description = "轮次序号（1初试/2复试/3终面）")
    private Integer round;

    @Schema(description = "轮次名称")
    private String roundName;

    @Schema(description = "状态")
    private String status;

    @Schema(description = "状态描述")
    private String statusDesc;

    @Schema(description = "面试时间")
    private LocalDateTime interviewTime;

    private java.util.List<LocalDateTime> availableTimes;

    @Schema(description = "面试地点")
    private String location;

    @Schema(description = "邀约时间")
    private LocalDateTime inviteTime;

    @Schema(description = "确认时间")
    private LocalDateTime confirmTime;

    @Schema(description = "反馈时间")
    private LocalDateTime feedbackTime;
    private String rejectionNote;
    private String evaluation;
}
