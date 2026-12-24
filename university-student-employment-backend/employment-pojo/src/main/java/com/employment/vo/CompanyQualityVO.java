/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 企业收到的简历质量。
 * 只统计本企业职位上能直接数出来的事实，不比较薪资文本。
 */
@Data
@Builder
@Schema(description = "企业简历质量反馈")
public class CompanyQualityVO {

    @Schema(description = "收到的投递数")
    private Integer received;

    @Schema(description = "尚未查看的投递数")
    private Integer notViewed;

    @Schema(description = "专业与职位要求不一致的投递数；职位未限专业时不计入")
    private Integer majorMismatch;

    @Schema(description = "样本是否足够给出职位明细")
    private Boolean dataSufficient;

    @Schema(description = "样本不足时的说明")
    private String hint;

    @Schema(description = "收到投递的职位明细")
    private List<JobQuality> jobs;

    @Data
    @Builder
    @Schema(description = "单个职位的简历质量")
    public static class JobQuality {
        private Long jobId;
        private String title;
        private String requiredMajor;
        private Integer received;
        private Integer notViewed;
        private Integer majorMismatch;
    }
}
