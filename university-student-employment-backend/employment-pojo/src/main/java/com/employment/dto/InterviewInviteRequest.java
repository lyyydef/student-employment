/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 企业面试邀约请求
 */
@Data
@Schema(description = "面试邀约请求")
public class InterviewInviteRequest {

    @NotNull(message = "面试时间不能为空")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @Schema(description = "面试时间（格式：yyyy-MM-dd HH:mm:ss）", example = "2026-09-25 14:00:00")
    private LocalDateTime interviewTime;

    @jakarta.validation.constraints.Size(max = 4, message = "最多添加 4 个备选时间")
    private java.util.List<String> alternativeTimes;

    @Schema(description = "面试地点", example = "腾讯会议：123-456-789")
    private String location;
}
