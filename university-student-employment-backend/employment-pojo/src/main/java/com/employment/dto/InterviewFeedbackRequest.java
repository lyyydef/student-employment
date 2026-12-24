/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 企业面试反馈请求（PASS 通过 / FAIL 淘汰）
 * PASS 且非终面时自动推进下一轮，可选携带下一轮面试时间
 */
@Data
@Schema(description = "面试反馈请求")
public class InterviewFeedbackRequest {

    @NotBlank(message = "result 不能为空")
    @Pattern(regexp = "PASS|FAIL", message = "result 只能是 PASS 或 FAIL")
    @Schema(description = "面试结果：PASS 通过 / FAIL 淘汰", example = "PASS")
    private String result;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @Schema(description = "下一轮面试时间（PASS 且非终面时可选）", example = "2026-09-28 10:00:00")
    private LocalDateTime nextInterviewTime;

    @Size(max = 4, message = "最多添加 4 个备选时间")
    private java.util.List<String> alternativeTimes;

    @Schema(description = "下一轮面试地点", example = "公司会议室A")
    private String nextLocation;

    @Size(max = 200, message = "淘汰原因最多 200 字")
    private String rejectionNote;

    @Size(max = 500, message = "面试评价最多 500 字")
    private String evaluation;

    @jakarta.validation.Valid
    private Terms offer;

    public record Terms(@NotBlank @Size(max=100) String pay,
                        @NotBlank @Size(max=200) String workplace,
                        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.FutureOrPresent java.time.LocalDate startsOn,
                        @NotBlank @Size(max=80) String probation,
                        @Size(max=500) String instructions) {}
}
