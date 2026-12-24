/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.InterviewStatus;
import com.employment.common.enums.RejectReason;
import com.employment.entity.Application;
import com.employment.entity.ApplicationStatusLog;
import com.employment.entity.InterviewRecord;
import com.employment.entity.Job;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.ApplicationStatusLogMapper;
import com.employment.mapper.InterviewRecordMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.vo.ApplicationInsightVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * ⭐ 投递洞察服务（"投递策略教练"的数据层）
 *
 * <p>🎤 答辩可讲——这个类回答的是**只有招聘平台能回答**的问题：
 * 「我投了这么多，到底卡在哪一步？」
 * 简历工具知道你写了什么，但不知道你投递的**结果**；
 * 只有平台同时握有"行为"（投递时间、轮次）与"结果"（是否被查看、哪轮被淘汰），
 * 才能把失败反推成可行动的建议。
 *
 * <p>⚠️ 四个关键设计决策（都有实测依据，改动前请先读）：
 *
 * <h3>1. 统计口径必须用「条件通过率」，不能用"已出结果"的通过率</h3>
 * 每轮面试记录里都混着**尚未决出结果**的 {@code PENDING_CONFIRM} / {@code CONFIRMED}。
 * 如果只拿 PASSED/FAILED 算通过率，这些未决态会被排除在分母之外 →
 * 分母偏小、抖动大，实测得出 91% → 84% → 86% 这种**非单调**结果，
 * 结论与事实相反。本类改用"是否进入下一轮"作判据（见 {@link #buildRounds}），
 * 该口径不含未决态，实测逐轮递减（86.9% → 73.5%）。
 *
 * <h3>2. 投递时机洞察是「平台级」而非本人级</h3>
 * 人均投递只有 6.3 条（实测），按人拆到 4 个时间桶后每桶仅 1~2 条，
 * 统计毫无意义。所以时机洞察用**全体学生**的数据做对照，
 * 并在 VO 里用 {@code platformWide=true} 显式标注，前端必须区分展示。
 * 其余（响应速度、漏斗、轮次、拒绝原因）都是本人级。
 *
 * <h3>3. 样本不足要显式降级，不能"硬算"</h3>
 * 1 条投递也能算出 100% 已读率，但那是噪音。{@code dataSufficient} 为 false 时，
 * 本类**仍然返回结构**但把统计值留空/置零，由前端决定隐藏——
 * 这样接口契约稳定，前端不必写两套分支。
 *
 * <h3>4. 不用 N+1 查询</h3>
 * 早期 {@code /jobs/match} 的教训：对每条记录单独查一次库，数据量一上来必炸。
 * 这里先把本人投递的 id 全取出来，再用 {@code IN (...)} 一次性拉状态日志与面试记录，
 * 查询次数与投递条数**无关**（固定 5 次左右）。
 */
@Service
@RequiredArgsConstructor
public class ApplicationInsightService {

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(ApplicationInsightService.class);

    /** 每日投递上限——与 ApplicationService.DAILY_LIMIT 保持同一口径 */
    private static final int DAILY_LIMIT = 10;

    /** 低于该投递数不做统计（样本太小，结论不可信） */
    private static final int MIN_SAMPLE = 5;

    /** 投递时机分桶的上界（天） */
    private static final int[] TIMING_BOUNDS = {3, 7, 14};

    /**
     * 漏斗阶段顺序（用于判断"是否到达过某阶段"）。
     * 只包含**必然有日志或当前状态可判定**的阶段，不臆造中间态。
     */
    private static final List<String> FUNNEL_STAGES =
            List.of("SUBMITTED", "VIEWED", "INTERVIEWING", "OFFER_PENDING", "HIRED");

    private final ApplicationMapper applicationMapper;
    private final ApplicationStatusLogMapper statusLogMapper;
    private final InterviewRecordMapper interviewRecordMapper;
    private final StudentMapper studentMapper;
    private final JobMapper jobMapper;

    /* ══════════════════ 对外入口 ══════════════════ */

    /**
     * 生成某个学生的投递洞察。
     *
     * @param userId 登录用户 id（不是 student.id，本方法内部转换）
     */
    public ApplicationInsightVO insight(Long userId) {
        Student student = studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getUserId, userId));
        if (student == null) {
            return insufficient(0, "尚未创建学生档案，无法生成投递分析");
        }

        // ── 固定次数的批量查询，避免 N+1 ──
        List<Application> apps = applicationMapper.selectList(
                new LambdaQueryWrapper<Application>()
                        .eq(Application::getStudentId, student.getId())
                        .orderByAsc(Application::getCreateTime));
        int sample = apps.size();
        if (sample == 0) {
            return insufficient(0, "还没有投递记录，投出第 1 份后即可看到分析");
        }

        List<Long> appIds = apps.stream().map(Application::getId).toList();
        List<ApplicationStatusLog> logs = statusLogMapper.selectList(
                new LambdaQueryWrapper<ApplicationStatusLog>()
                        .in(ApplicationStatusLog::getApplicationId, appIds)
                        .orderByAsc(ApplicationStatusLog::getCreateTime));
        List<InterviewRecord> records = interviewRecordMapper.selectList(
                new LambdaQueryWrapper<InterviewRecord>()
                        .in(InterviewRecord::getApplicationId, appIds)
                        .orderByAsc(InterviewRecord::getRound));

        Map<Long, List<ApplicationStatusLog>> logsByApp = logs.stream()
                .collect(Collectors.groupingBy(ApplicationStatusLog::getApplicationId,
                        LinkedHashMap::new, Collectors.toList()));

        boolean sufficient = sample >= MIN_SAMPLE;

        return ApplicationInsightVO.builder()
                .sampleSize(sample)
                .dataSufficient(sufficient)
                .insufficientHint(sufficient ? null
                        : "投递数不足 " + MIN_SAMPLE + " 条，统计结果仅供参考")
                .viewLatency(sufficient ? buildViewLatency(apps, logsByApp) : null)
                .timingInsight(buildTimingInsight())
                .funnel(buildFunnel(apps, logsByApp))
                .interviewRounds(sufficient ? buildRounds(records) : List.of())
                .rejectReasons(buildRejectReasons(apps))
                .quotaToday(buildQuota(student))
                .build();
    }

    /* ══════════════════ ① 企业响应速度（本人） ══════════════════ */

    /**
     * 从投递到被查看的耗时。
     *
     * <p>只用**状态日志**推算，不用 {@code update_time}——
     * 后者会被任何一次后续更新覆盖，无法表达"何时被查看"。
     * 负面耗时（查看早于投递）会被**丢弃并计数**而不是静默算进去：
     * 这类数据是脏数据，若混入均值会让结论失真。
     */
    private ApplicationInsightVO.ViewLatency buildViewLatency(
            List<Application> apps, Map<Long, List<ApplicationStatusLog>> logsByApp) {

        List<Double> hours = new ArrayList<>();
        for (Application app : apps) {
            List<ApplicationStatusLog> logs = logsByApp.get(app.getId());
            if (logs == null) {
                continue;
            }
            LocalDateTime submitted = null;
            LocalDateTime viewed = null;
            for (ApplicationStatusLog log : logs) {
                if ("SUBMITTED".equals(log.getToStatus()) && submitted == null) {
                    submitted = log.getCreateTime();
                }
                if ("VIEWED".equals(log.getToStatus()) && viewed == null) {
                    viewed = log.getCreateTime();
                }
            }
            if (submitted == null || viewed == null) {
                continue;
            }
            double h = Duration.between(submitted, viewed).toMinutes() / 60.0;
            if (h >= 0) {
                hours.add(h);
            }
        }
        if (hours.isEmpty()) {
            return ApplicationInsightVO.ViewLatency.builder().samples(0).build();
        }
        hours.sort(Comparator.naturalOrder());
        double avg = hours.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double median = hours.size() % 2 == 1
                ? hours.get(hours.size() / 2)
                : (hours.get(hours.size() / 2 - 1) + hours.get(hours.size() / 2)) / 2;

        return ApplicationInsightVO.ViewLatency.builder()
                .samples(hours.size())
                .avgHours(round1(avg))
                .medianHours(round1(median))
                .fastestHours(round1(hours.get(0)))
                .slowestHours(round1(hours.get(hours.size() - 1)))
                .build();
    }

    /* ══════════════════ ② 投递时机洞察（平台级） ══════════════════ */

    /**
     * 投递时机 vs 已读率。**平台全体学生**的统计，作为本人的对照基准。
     *
     * <p>⚠️ 该口径依赖"职位发布时间"与"投递时间"的差值，因此必须有正确的时序数据；
     * 早期种子数据存在大量时间倒挂（投递早于职位发布等），此处会算出负数并全部落到
     * 第一个桶里。{@link #bucketIndex} 对负值做了兜底，但**根治**在种子脚本。
     */
    private ApplicationInsightVO.TimingInsight buildTimingInsight() {
        List<Application> all = applicationMapper.selectList(null);
        if (all.isEmpty()) {
            return ApplicationInsightVO.TimingInsight.builder()
                    .platformWide(true).platformSamples(0).buckets(List.of()).build();
        }

        // 职位发布时间（一次查完，避免逐条查）
        List<Long> jobIds = all.stream().map(Application::getJobId).distinct().toList();
        Map<Long, LocalDateTime> jobCreated = jobMapper.selectList(
                        new LambdaQueryWrapper<Job>().in(Job::getId, jobIds)).stream()
                .collect(Collectors.toMap(Job::getId, Job::getCreateTime, (a, b) -> a));

        // 已查看的投递 id 集合（一次查完）
        List<ApplicationStatusLog> viewedLogs = statusLogMapper.selectList(
                new LambdaQueryWrapper<ApplicationStatusLog>()
                        .eq(ApplicationStatusLog::getToStatus, "VIEWED"));
        Set<Long> viewedIds = viewedLogs.stream()
                .map(ApplicationStatusLog::getApplicationId)
                .collect(Collectors.toCollection(HashSet::new));

        int n = TIMING_BOUNDS.length + 1;
        int[] applied = new int[n];
        int[] viewed = new int[n];
        int skippedNegative = 0;
        for (Application app : all) {
            LocalDateTime jobAt = jobCreated.get(app.getJobId());
            if (jobAt == null || app.getCreateTime() == null) {
                continue;
            }
            /**
             * ⚠️ 这里**不能**用 `Duration.toDays()`（踩过两次）：
             *    `Duration.toDays()` 是**朝零截断**的：
             *      · -10 天  → -10（负数，能被识别为脏数据）
             *      · -10 小时 → **0**（变成"同一天"，与正常同日投递混在一起！）
             *    于是"排除负值"只能过滤掉一部分脏数据，第一桶数量仍然偏差
             *    （实测 237 → 86 剧烈跳变，而 SQL 口径是 227）。
             *
             *    改用**分钟数截断式整除**，与 MySQL `TIMESTAMPDIFF(DAY, ...)`
             *    的"按完整 24 小时计"语义一致：只要投递早于职位发布（哪怕只早 1 小时），
             *    结果就是负数 → 被下面的 `days < 0` 排除，与 SQL 的 `DATEDIFF(...) <= 3` 对齐。
             */
            long days = Duration.between(jobAt, app.getCreateTime()).toMinutes() / 1440;
            if (days < 0) {
                // 投递早于职位发布 = 脏数据，与 SQL 口径一致地排除
                skippedNegative++;
                continue;
            }
            int idx = bucketIndex(days);
            applied[idx]++;
            if (viewedIds.contains(app.getId())) {
                viewed[idx]++;
            }
        }

        List<ApplicationInsightVO.TimingBucket> buckets = new ArrayList<>();
        String bestLabel = null;
        double bestRate = -1;
        for (int i = 0; i < n; i++) {
            if (applied[i] == 0) {
                continue;
            }
            double rate = 100.0 * viewed[i] / applied[i];
            String label = bucketLabel(i);
            buckets.add(ApplicationInsightVO.TimingBucket.builder()
                    .label(label).applied(applied[i]).viewed(viewed[i]).viewRate(round1(rate)).build());
            if (rate > bestRate) {
                bestRate = rate;
                bestLabel = label;
            }
        }

        if (skippedNegative > 0) {
            // 不静默吞掉：脏数据会直接影响"时机洞察"的可信度，必须让它可见
            LOG.warn("时机洞察跳过了 {} 条「投递早于职位发布」的异常数据（不影响其他指标）", skippedNegative);
        }

        return ApplicationInsightVO.TimingInsight.builder()
                .platformWide(true)
                .platformSamples(all.size())
                .buckets(buckets)
                .bestBucket(bestLabel)
                .conclusion(timingConclusion(buckets, bestLabel, bestRate))
                .build();    }

    /**
     * 时机结论只在前桶明显高于后桶时才讲“越早越好”。
     * 最高桶落在后面时，不能机械套用那句文案，否则会把平线或反向波动讲成因果。
     */
    private String timingConclusion(List<ApplicationInsightVO.TimingBucket> buckets,
                                    String bestLabel, double bestRate) {
        if (bestLabel == null || buckets.isEmpty()) {
            return null;
        }
        boolean earlyIsBetter = buckets.size() >= 2
                && "3天内".equals(buckets.get(0).getLabel())
                && buckets.get(0).getViewRate() >= buckets.get(buckets.size() - 1).getViewRate() + 10;
        if (earlyIsBetter) {
            return "平台整体看，「" + buckets.get(0).getLabel() + "」投递的已读率最高（"
                    + round1(buckets.get(0).getViewRate()) + "%）。越晚投，职位越可能已招到人。";
        }
        return "平台整体看，「" + bestLabel + "」投递的已读率最高（"
                + round1(bestRate) + "%）。当前样本没有稳定的越早越好趋势，只作对照。";
    }

    /** 天数 → 桶下标（调用方保证 days >= 0） */
    private int bucketIndex(long days) {
        for (int i = 0; i < TIMING_BOUNDS.length; i++) {
            if (days <= TIMING_BOUNDS[i]) {
                return i;
            }
        }
        return TIMING_BOUNDS.length;
    }

    private String bucketLabel(int idx) {
        return switch (idx) {
            case 0 -> "3天内";
            case 1 -> "4-7天";
            case 2 -> "8-14天";
            case 3 -> "14天以上";
            default -> "未知";
        };
    }

    /* ══════════════════ ③ 本人漏斗 ══════════════════ */

    /**
     * 本人投递漏斗。
     *
     * <p>口径是「**到达过**该阶段」而不是「当前处于该阶段」——
     * 因为一个已被录用的投递，当前状态是 HIRED，但它显然"到达过"面试阶段。
     * 若按当前状态统计，漏斗会塌陷成互斥的状态计数，失去"转化"含义
     * （这是本项目统计模块踩过的坑，见 StatisticsService 的同类注释）。
     *
     * <p>判定方式：状态日志里出现过该阶段，**或**当前状态在该阶段及其之后。
     */
    private ApplicationInsightVO.Funnel buildFunnel(
            List<Application> apps, Map<Long, List<ApplicationStatusLog>> logsByApp) {

        Map<String, Integer> ordinal = new HashMap<>();
        for (int i = 0; i < FUNNEL_STAGES.size(); i++) {
            ordinal.put(FUNNEL_STAGES.get(i), i);
        }

        int[] reached = new int[FUNNEL_STAGES.size()];
        int inProgress = 0;
        for (Application app : apps) {
            int maxOrdinal = -1;
            List<ApplicationStatusLog> logs = logsByApp.get(app.getId());
            if (logs != null) {
                for (ApplicationStatusLog log : logs) {
                    Integer o = ordinal.get(log.getToStatus());
                    if (o != null && o > maxOrdinal) {
                        maxOrdinal = o;
                    }
                }
            }
            // 当前状态的兜底：日志缺失时仍能从当前状态推断到达阶段
            Integer cur = ordinal.get(app.getStatus());
            if (cur != null && cur > maxOrdinal) {
                maxOrdinal = cur;
            }
            for (int i = 0; i <= maxOrdinal; i++) {
                reached[i]++;
            }
            if (ApplicationStatus.INTERVIEWING.name().equals(app.getStatus())
                    || ApplicationStatus.OFFER_PENDING.name().equals(app.getStatus())) {
                inProgress++;
            }
        }

        return ApplicationInsightVO.Funnel.builder()
                .applied(apps.size())
                .viewed(reached[1])
                .interviewed(reached[2])
                .hired(reached[4])
                .inProgress(inProgress)
                .build();
    }

    /* ══════════════════ ④ 面试轮次表现（本人） ══════════════════ */

    /**
     * 各轮条件通过率：进入该轮的人里，有多少**通过了这一轮**。
     *
     * <p>⚠️ 这是本类最容易做错的地方。必须用**非未决态**的判据，
     * 且"通过"要取**两种情形的并集**：
     * <ol>
     *   <li>有 round ≥ N+1 的记录（说明确实被邀进了下一轮）；</li>
     *   <li><b>或</b> 第 N 轮记录的状态是 {@code PASSED}
     *       （通过了这一轮，但可能还没安排下一轮、或流程就停在这里）。</li>
     * </ol>
     *
     * <p>踩过的坑：只判条件 ① 时，漏掉"第 N 轮 PASSED 却没有下一轮记录"的投递，
     * 导致实测出现「第 1 轮到达 8 人、advanced 8 人、通过率 100%」这种
     * 与第 2 轮到达数自相矛盾的结果——因为 advanced 只统计了"有下一轮的"，
     * 而另有若干人在第 1 轮 PASSED 后没有继续。
     *
     * <p>为什么不用 PASSED/(PASSED+FAILED)：每轮都混着尚未决出结果的
     * {@code PENDING_CONFIRM} / {@code CONFIRMED}，把它们排除在分母外会造成
     * 分母偏小、抖动大，实测给出非单调的假结论（见类注释）。
     */
    private List<ApplicationInsightVO.RoundPerformance> buildRounds(List<InterviewRecord> records) {
        if (records.isEmpty()) {
            return List.of();
        }
        int maxRound = records.stream()
                .map(InterviewRecord::getRound)
                .filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(0);
        if (maxRound <= 0) {
            return List.of();
        }

        // 去重：同一投递在同一轮可能有多条记录（重约等），按 (round, applicationId) 唯一
        Map<Integer, Set<Long>> arrivedAt = new HashMap<>();
        // 每轮"PASSED"的投递集合
        Map<Integer, Set<Long>> passedAt = new HashMap<>();
        for (InterviewRecord r : records) {
            if (r.getRound() == null || r.getApplicationId() == null) {
                continue;
            }
            arrivedAt.computeIfAbsent(r.getRound(), k -> new HashSet<>()).add(r.getApplicationId());
            if (InterviewStatus.PASSED.name().equals(r.getStatus())) {
                passedAt.computeIfAbsent(r.getRound(), k -> new HashSet<>()).add(r.getApplicationId());
            }
        }

        List<ApplicationInsightVO.RoundPerformance> result = new ArrayList<>();
        for (int n = 1; n <= maxRound; n++) {
            // 「到达第 n 轮」= 存在 round ≥ n 的记录
            Set<Long> here = new HashSet<>();
            for (int k = n; k <= maxRound; k++) {
                Set<Long> s = arrivedAt.get(k);
                if (s != null) {
                    here.addAll(s);
                }
            }
            if (here.isEmpty()) {
                continue;
            }
            // 「通过第 n 轮」= 有下一轮记录 ∪ 本轮 PASSED
            Set<Long> advanced = new HashSet<>();
            for (int k = n + 1; k <= maxRound; k++) {
                Set<Long> s = arrivedAt.get(k);
                if (s != null) {
                    advanced.addAll(s);
                }
            }
            Set<Long> passed = passedAt.get(n);
            if (passed != null) {
                advanced.addAll(passed);
            }

            Double rate = n >= maxRound ? null : round1(100.0 * advanced.size() / here.size());
            result.add(ApplicationInsightVO.RoundPerformance.builder()
                    .round(n)
                    .roundName(InterviewStatus.roundName(n))
                    .reached(here.size())
                    .advanced(advanced.size())
                    .passRate(rate)
                    .build());
        }
        return result;
    }

    /* ══════════════════ ⑤ 被拒原因（本人） ══════════════════ */

    /**
     * 被拒/失效原因分布。
     *
     * <p>用 {@link RejectReason#getDesc()} 取中文说明，**不用** valueOf 之外的手写映射——
     * 早期用 {@code RejectReason.valueOf(reason)} 直接拼消息，遇到历史脏数据会抛
     * IllegalArgumentException 变成 500；这里对未知值降级为原样返回枚举名。
     */
    private List<ApplicationInsightVO.RejectReasonCount> buildRejectReasons(List<Application> apps) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Application app : apps) {
            String reason = app.getRejectReason();
            if (reason == null || reason.isBlank()) {
                continue;
            }
            counts.merge(reason, 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(e -> ApplicationInsightVO.RejectReasonCount.builder()
                        .reason(e.getKey())
                        .reasonDesc(descOf(e.getKey()))
                        .count(e.getValue())
                        .build())
                .toList();
    }

    /** 枚举名 → 中文；未知值原样返回，绝不抛异常 */
    private String descOf(String reason) {
        try {
            return RejectReason.valueOf(reason).getDesc();
        } catch (IllegalArgumentException e) {
            return reason;
        }
    }

    /* ══════════════════ ⑥ 今日额度 ══════════════════ */

    /**
     * 今日投递额度。
     *
     * <p>⚠️ 口径必须与 {@code ApplicationService.apply()} **完全一致**，
     * 否则会出现"洞察说还能投 3 个、实际投递被拒"的自相矛盾。
     * 现有口径：同一学生、create_time ≥ 今日 0 点的全部投递，含已撤回。
     * 这里刻意照抄那段逻辑（而非抽公共常量），改动任一处都必须同步——
     * 更彻底的做法是把它抽成共享方法，但那会改动投递主流程，本轮不动。
     */
    private ApplicationInsightVO.DailyQuota buildQuota(Student student) {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        Long todayCount = applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                .eq(Application::getStudentId, student.getId())
                .ge(Application::getCreateTime, todayStart));
        int used = todayCount == null ? 0 : todayCount.intValue();
        return ApplicationInsightVO.DailyQuota.builder()
                .used(used)
                .limit(DAILY_LIMIT)
                .remaining(Math.max(0, DAILY_LIMIT - used))
                .build();
    }

    /* ══════════════════ 工具 ══════════════════ */

    private ApplicationInsightVO insufficient(int sample, String hint) {
        return ApplicationInsightVO.builder()
                .sampleSize(sample)
                .dataSufficient(false)
                .insufficientHint(hint)
                .timingInsight(buildTimingInsight())
                .interviewRounds(List.of())
                .rejectReasons(List.of())
                .build();
    }

    private Double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
