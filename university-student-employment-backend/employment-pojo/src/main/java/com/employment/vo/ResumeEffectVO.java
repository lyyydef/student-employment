/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 简历效果对比。
 * 只比较本人已有投递记录的简历，不另造版本号；样本不足时不给提升结论。
 */
@Data
@Builder
@Schema(description = "简历效果对比")
public class ResumeEffectVO {

    @Schema(description = "参与统计的简历份数")
    private Integer resumeCount;

    @Schema(description = "是否足够比较前后两份")
    private Boolean comparable;

    @Schema(description = "样本不足或只有一份简历时的说明")
    private String hint;

    @Schema(description = "较新一份相对上一份的已读率变化（百分点）；不可比时为空")
    private Double viewRateDelta;

    @Schema(description = "按创建时间从旧到新排列的简历效果")
    private List<ResumeStat> resumes;

    @Data
    @Builder
    @Schema(description = "单份简历的投递效果")
    public static class ResumeStat {
        private Long resumeId;
        private String title;
        private Integer applied;
        private Integer viewed;
        private Double viewRate;
        @Schema(description = "该份是否达到比较所需的最低投递数")
        private Boolean enough;
    }
}
