/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 投递洞察（"投递策略教练"的返回体）
 *
 * <p>🎤 答辩可讲：这个 VO 存在的意义是回答一个别处答不了的问题——
 * 「我投了这么多，到底卡在哪一步？」。它不返回原始列表，
 * 而是把**同一个学生的历史投递**聚合成可行动的结论。
 *
 * <p>⚠️ 三条设计约束（都是踩过之后定下来的）：
 * <ol>
 *   <li><b>样本不足必须显式表达</b>：只有 1 条投递也能"算出"100% 或 0%，
 *       但那是噪音不是规律。所以带 {@code sampleSize} 与 {@code dataSufficient}，
 *       由前端决定是否隐藏统计区块。</li>
 *   <li><b>不臆造维度</b>：只返回数据真实支撑的口径（投递时机、查看速度、
 *       轮次通过率、拒绝原因）。学历/薪资/地域这些后端没有字段依据的维度一律不做。</li>
 *   <li><b>区分"本人"与"平台"</b>：投递时机洞察在个人维度上样本必然过小
 *       （人均仅 6.3 条投递），所以它是**平台级**对照；
 *       而漏斗、查看速度、轮次、拒绝原因是**本人级**。
 *       前端必须把两类口径标注清楚，不能让用户误以为平台数据是自己一个人的。</li>
 * </ol>
 */
@Data
@Builder
@Schema(description = "投递洞察（投递策略教练）")
public class ApplicationInsightVO {

    @Schema(description = "本人投递总数（判断样本是否足够）")
    private Integer sampleSize;

    @Schema(description = "样本是否足够做统计（<5 条时为 false，前端应隐藏统计区块）")
    private Boolean dataSufficient;

    @Schema(description = "样本不足时的说明文案")
    private String insufficientHint;

    @Schema(description = "① 企业响应速度（本人）：从投递到被查看的耗时")
    private ViewLatency viewLatency;

    @Schema(description = "② 投递时机洞察（平台级对照，非本人数据）")
    private TimingInsight timingInsight;

    @Schema(description = "③ 本人投递漏斗")
    private Funnel funnel;

    @Schema(description = "④ 本人面试轮次表现")
    private List<RoundPerformance> interviewRounds;

    @Schema(description = "⑤ 本人被拒原因分布")
    private List<RejectReasonCount> rejectReasons;

    @Schema(description = "⑥ 今日投递额度（与投递接口同一口径）")
    private DailyQuota quotaToday;

    /* ─────────────── 嵌套结构 ─────────────── */

    @Data
    @Builder
    @Schema(description = "企业响应速度")
    public static class ViewLatency {
        @Schema(description = "参与统计的样本数（有『投递→查看』配对的投递）")
        private Integer samples;
        @Schema(description = "平均耗时（小时，保留 1 位小数）")
        private Double avgHours;
        @Schema(description = "中位数耗时（小时，比均值更抗极端值）")
        private Double medianHours;
        @Schema(description = "最快（小时）")
        private Double fastestHours;
        @Schema(description = "最慢（小时）")
        private Double slowestHours;
    }

    @Data
    @Builder
    @Schema(description = "投递时机洞察（平台级对照）")
    public static class TimingInsight {
        @Schema(description = "这是平台全体学生的统计，不是本人数据")
        private Boolean platformWide;
        @Schema(description = "平台统计的总样本量")
        private Integer platformSamples;
        @Schema(description = "分桶统计")
        private List<TimingBucket> buckets;
        @Schema(description = "表现最好的桶标签（如『3天内』）")
        private String bestBucket;
        @Schema(description = "结论性文案（由后端生成，避免前端各写一套口径）")
        private String conclusion;
    }

    @Data
    @Builder
    @Schema(description = "投递时机分桶")
    public static class TimingBucket {
        @Schema(description = "桶标签，如『3天内』『4-7天』")
        private String label;
        @Schema(description = "该桶投递数")
        private Integer applied;
        @Schema(description = "其中被查看数")
        private Integer viewed;
        @Schema(description = "已读率（百分比，保留 1 位小数）")
        private Double viewRate;
    }

    @Data
    @Builder
    @Schema(description = "投递漏斗")
    public static class Funnel {
        @Schema(description = "已投递（全部）")
        private Integer applied;
        @Schema(description = "已查看")
        private Integer viewed;
        @Schema(description = "进入面试")
        private Integer interviewed;
        @Schema(description = "已录用")
        private Integer hired;
        @Schema(description = "当前在推进中（面试中 + 待确认 Offer）")
        private Integer inProgress;
    }

    @Data
    @Builder
    @Schema(description = "单轮面试表现")
    public static class RoundPerformance {
        @Schema(description = "轮次（1/2/3）")
        private Integer round;
        @Schema(description = "轮次中文名（初试/复试/终面）")
        private String roundName;
        @Schema(description = "到达该轮的人次")
        private Integer reached;
        @Schema(description = "通过该轮并进入下一轮的人次")
        private Integer advanced;
        @Schema(description = "条件通过率（百分比，保留 1 位小数）；到达为 0 时为 null")
        private Double passRate;
    }

    @Data
    @Builder
    @Schema(description = "被拒原因计数")
    public static class RejectReasonCount {
        @Schema(description = "原因枚举名")
        private String reason;
        @Schema(description = "原因中文说明")
        private String reasonDesc;
        @Schema(description = "次数")
        private Integer count;
    }

    @Data
    @Builder
    @Schema(description = "今日投递额度")
    public static class DailyQuota {
        @Schema(description = "今日已用")
        private Integer used;
        @Schema(description = "每日上限")
        private Integer limit;
        @Schema(description = "剩余")
        private Integer remaining;
    }
}
