/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 同专业就业情报。
 * 只聚合专业字段完全相同的其他学生，不含本人；样本不足时不返回排行。
 */
@Data
@Builder
@Schema(description = "同专业就业情报")
public class MajorInsightVO {

    @Schema(description = "本人专业；未填写时为空")
    private String major;

    @Schema(description = "参与统计的同专业同学人数（不含本人）")
    private Integer peerCount;

    @Schema(description = "参与统计的投递条数")
    private Integer sampleSize;

    @Schema(description = "样本是否足够给出排行")
    private Boolean dataSufficient;

    @Schema(description = "样本不足或未填专业时的说明")
    private String hint;

    @Schema(description = "同专业投递最多的企业")
    private List<RankItem> topCompanies;

    @Schema(description = "同专业拿到 Offer 或录用最多的职位")
    private List<RankItem> topOfferJobs;

    @Data
    @Builder
    @Schema(description = "排行项")
    public static class RankItem {
        private String name;
        private Integer count;
    }
}
