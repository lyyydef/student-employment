/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.AuditStatus;
import com.employment.config.CacheConfig;
import com.employment.entity.Application;
import com.employment.entity.ApplicationStatusLog;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.ApplicationStatusLogMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.mapper.CompanyMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 数据统计服务（P2：ECharts 进阶版数据看板）
 * 为管理员提供各类统计指标
 *
 * ⚠️ 缓存 key 必须显式带方法名（原实现有严重 bug，已修）：
 *   下面 4 个方法都**无参**且共用 `statistics` 这个 cache name。
 *   Spring Cache 在无参方法上生成的 key 是 `SimpleKey.EMPTY`——
 *   也就是说 4 个方法**互相覆盖彼此的缓存**：
 *   谁先被调用，谁的结果就被另外三个方法读到。
 *   实测症状：先打开看板会先请求 employment-rate-by-major，
 *   它把 `ArrayList` 写进 statistics/SimpleKey.EMPTY；
 *   随后 summaryCards() 命中该缓存，把 ArrayList 强转成 Map →
 *   `ClassCastException: ArrayList cannot be cast to Map` → 接口 500，
 *   于是整个看板的数字卡全是 0。
 *   修法：`key = "#root.methodName"` 让每个方法用独立 key。
 *   （`top10HotJobs` 用另一个 cache name `hotJobs`，本来就没被污染，但也统一加上，
 *     防止将来往该 cache 里再加方法时重蹈覆辙。）
 */
@Service
@RequiredArgsConstructor
public class StatisticsService {

    private final StudentMapper studentMapper;
    private final CompanyMapper companyMapper;
    private final JobMapper jobMapper;
    private final ApplicationMapper applicationMapper;
    private final ApplicationStatusLogMapper statusLogMapper;

    /**
     * 仪表盘数字卡片：汇总指标
     * {
     *   totalStudents, totalCompanies, totalJobs, totalApplications,
     *   totalHired, totalInterviewing, approvalRate
     * }
     */
    @Cacheable(value = CacheConfig.CACHE_STATISTICS, key = "#root.methodName",
            unless = "#result == null")
    public Map<String, Object> summaryCards() {
        Map<String, Object> cards = new LinkedHashMap<>();

        cards.put("totalStudents", studentMapper.selectCount(null));
        cards.put("totalCompanies", companyMapper.selectCount(
                new LambdaQueryWrapper<com.employment.entity.Company>()
                        .eq(com.employment.entity.Company::getAuditStatus, AuditStatus.APPROVED.name())));
        cards.put("totalJobs", jobMapper.selectCount(JobService.openJobs()));
        cards.put("totalApplications", applicationMapper.selectCount(null));

        cards.put("totalHired", applicationMapper.selectList(
                new LambdaQueryWrapper<com.employment.entity.Application>()
                        .eq(com.employment.entity.Application::getStatus, ApplicationStatus.HIRED.name())
                        .select(com.employment.entity.Application::getStudentId))
                .stream()
                .map(com.employment.entity.Application::getStudentId)
                .distinct()
                .count());
        cards.put("totalInterviewing", applicationMapper.selectCount(
                new LambdaQueryWrapper<com.employment.entity.Application>()
                        .eq(com.employment.entity.Application::getStatus, ApplicationStatus.INTERVIEWING.name())));

        long totalStudentsApplied = applicationMapper.selectList(
                new LambdaQueryWrapper<com.employment.entity.Application>()
                        .ne(com.employment.entity.Application::getStatus, ApplicationStatus.WITHDRAWN.name())
                        .select(com.employment.entity.Application::getStudentId))
                .stream()
                .map(com.employment.entity.Application::getStudentId)
                .distinct()
                .count();
        long hired = (Long) cards.get("totalHired");
        cards.put("employmentRate", totalStudentsApplied > 0
                ? String.format("%.1f%%", hired * 100.0 / totalStudentsApplied) : "0.0%");

        return cards;
    }

    /**
     * 各专业就业率（已录用 / 已投递）
     * [{ major: "计算机科学与技术", applied: 50, hired: 12, rate: "24.0%" }, ...]
     *
     * ⚠️ 修复记录：原实现按学生逐条查询（N+1），学生数量为 N 时总查询 2N+1 次。
     *   现改为一次性查出所有学生和投递记录，在内存中按 studentId 分组聚合，
     *   查询次数固定为 2，首次调用或缓存失效时性能大幅提升。
     */
    @Cacheable(value = CacheConfig.CACHE_STATISTICS, key = "#root.methodName",
            unless = "#result == null")
    public List<Map<String, Object>> employmentRateByMajor() {
        List<com.employment.entity.Student> students = studentMapper.selectList(null);
        Map<Long, String> studentIdToMajor = new HashMap<>();
        for (com.employment.entity.Student student : students) {
            if (student.getMajor() != null && !student.getMajor().isBlank()) {
                studentIdToMajor.put(student.getId(), student.getMajor());
            }
        }

        List<com.employment.entity.Application> allApps = applicationMapper.selectList(null);
        Map<Long, List<com.employment.entity.Application>> appsByStudent = allApps.stream()
                .filter(app -> studentIdToMajor.containsKey(app.getStudentId()))
                .collect(Collectors.groupingBy(com.employment.entity.Application::getStudentId));

        Map<String, long[]> majorStats = new LinkedHashMap<>();
        for (Map.Entry<Long, List<com.employment.entity.Application>> entry : appsByStudent.entrySet()) {
            String major = studentIdToMajor.get(entry.getKey());
            long[] stats = majorStats.computeIfAbsent(major, k -> new long[2]);
            boolean applied = false;
            boolean hired = false;
            for (com.employment.entity.Application app : entry.getValue()) {
                if (!ApplicationStatus.WITHDRAWN.name().equals(app.getStatus())) {
                    applied = true;
                }
                if (ApplicationStatus.HIRED.name().equals(app.getStatus())) {
                    hired = true;
                }
            }
            if (applied) {
                stats[0]++;
            }
            if (hired) {
                stats[1]++;
            }
        }
        for (Map.Entry<Long, String> entry : studentIdToMajor.entrySet()) {
            if (!appsByStudent.containsKey(entry.getKey())) {
                majorStats.computeIfAbsent(entry.getValue(), k -> new long[2]);
            }
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : majorStats.entrySet()) {
            long applied = entry.getValue()[0];
            long hired = entry.getValue()[1];
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("major", entry.getKey());
            item.put("applied", applied);
            item.put("hired", hired);
            item.put("rate", applied > 0 ? String.format("%.1f%%", hired * 100.0 / applied) : "0.0%");
            result.add(item);
        }
        return result;
    }

    /**
     * 热门职位 Top10（按投递量降序）
     * [{ jobId, title, companyName, applicationCount }, ...]
     *
     * ⚠️ 修复记录：原实现按职位逐条查询投递数（N+1），且每个职位单独查企业名（N+1）。
     *   现改为一次性查出所有投递记录和企业，在内存中按 jobId 分组聚合，
     *   查询次数固定为 3，性能大幅提升。
     */
    @Cacheable(value = CacheConfig.CACHE_HOT_JOBS, key = "#root.methodName",
            unless = "#result == null")
    public List<Map<String, Object>> top10HotJobs() {
        List<com.employment.entity.Job> approvedJobs = jobMapper.selectList(JobService.openJobs());

        Map<Long, com.employment.entity.Job> jobMap = approvedJobs.stream()
                .collect(Collectors.toMap(com.employment.entity.Job::getId, j -> j));

        Map<Long, Long> appCountByJob = applicationMapper.selectList(
                new LambdaQueryWrapper<com.employment.entity.Application>()
                        .ne(com.employment.entity.Application::getStatus, ApplicationStatus.WITHDRAWN.name()))
                .stream()
                .filter(app -> jobMap.containsKey(app.getJobId()))
                .collect(Collectors.groupingBy(com.employment.entity.Application::getJobId, Collectors.counting()));

        Map<Long, com.employment.entity.Company> companyMap = companyMapper.selectList(null).stream()
                .collect(Collectors.toMap(com.employment.entity.Company::getId, c -> c));

        List<Map<String, Object>> list = new ArrayList<>();
        for (com.employment.entity.Job job : approvedJobs) {
            long count = appCountByJob.getOrDefault(job.getId(), 0L);
            com.employment.entity.Company company = companyMap.get(job.getCompanyId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("jobId", job.getId());
            item.put("title", job.getTitle());
            item.put("companyName", company == null ? "" : company.getCompanyName());
            item.put("applicationCount", count);
            list.add(item);
        }

        list.sort((a, b) -> Long.compare(
                (Long) b.get("applicationCount"), (Long) a.get("applicationCount")));
        if (list.size() > 10) {
            return list.subList(0, 10);
        }
        return list;
    }

    /**
     * 近 7 天投递趋势
     * [{ date: "2026-09-17", count: 23 }, ...]
     */
    @Cacheable(value = CacheConfig.CACHE_STATISTICS, key = "#root.methodName",
            unless = "#result == null")
    public List<Map<String, Object>> last7DaysTrend() {
        List<Map<String, Object>> result = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (int i = 6; i >= 0; i--) {
            LocalDate day = now.toLocalDate().minusDays(i);
            LocalDateTime dayStart = day.atStartOfDay();
            LocalDateTime dayEnd = day.plusDays(1).atStartOfDay();

            long count = applicationMapper.selectCount(
                    new LambdaQueryWrapper<com.employment.entity.Application>()
                            .ge(com.employment.entity.Application::getCreateTime, dayStart)
                            .lt(com.employment.entity.Application::getCreateTime, dayEnd)
                            .ne(com.employment.entity.Application::getStatus, ApplicationStatus.WITHDRAWN.name()));

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", day.toString());
            item.put("count", count);
            result.add(item);
        }
        return result;
    }

    /**
     * 招聘转化漏斗
     *
     * 🎤 答辩可讲（口径修正，一个真实的"定义错误"）：
     *   原实现是"**当前**处于该状态的投递数"（`status = 该阶段`）。
     *   这在业务上**不可能单调递减**，因为投递会跨状态直接跳跃：
     *   一个走到 OFFER_PENDING 又接受了 Offer 的投递，当前状态是 HIRED，
     *   于是它不再被算进"待确认 Offer"，漏斗就会出现
     *   `面试中 47 → 待确认Offer 10 → 已录用 39` 这种"漏斗上开口"的荒谬结果
     *   （实测值，答辩时一眼就会被看出问题）。
     *
     *   正确口径是"**到达过**该阶段（含之后）的投递数"，即经典漏斗语义：
     *   到达第 i 阶段的 = 到达第 i+1 阶段 + 当前正好停在第 i 阶段的。
     *   这样既严格单调递减，也与文档里"320 → … → 45 递减"的描述一致。
     *
     *   实现方式：用**状态日志**（application_status_log）判定"到达过"，
     *   并辅以终态反推（HIRED 必然到达过前面所有阶段）——
     *   因为日志只记录了"变更后的状态"，而中间态可能被跳过没留痕。
     *
     * [{ stage: "已投递", count: 100 }, { stage: "已查看", count: 60 }, ...]
     */
    @Cacheable(value = CacheConfig.CACHE_STATISTICS, key = "#root.methodName",
            unless = "#result == null")
    public List<Map<String, Object>> recruitmentFunnel() {
        /* 每个应用状态在漏斗上的序号（越大越靠后；未列入的如 REJECTED/WITHDRAWN/EXPIRED 不参与） */
        Map<String, Integer> stageOrdinal = Map.of(
                ApplicationStatus.SUBMITTED.name(), 0,
                ApplicationStatus.VIEWED.name(), 1,
                ApplicationStatus.INTERVIEWING.name(), 2,
                ApplicationStatus.OFFER_PENDING.name(), 3,
                ApplicationStatus.HIRED.name(), 4);

        String[] stages = {
                ApplicationStatus.SUBMITTED.name(),
                ApplicationStatus.VIEWED.name(),
                ApplicationStatus.INTERVIEWING.name(),
                ApplicationStatus.OFFER_PENDING.name(),
                ApplicationStatus.HIRED.name()
        };
        String[] stageNames = {"已投递", "已查看", "面试中", "待确认Offer", "已录用"};

        /* ① 从状态日志算出每条投递"到达过的最大阶段序号" */
        Map<Long, Integer> reached = new HashMap<>();
        List<ApplicationStatusLog> logs = statusLogMapper.selectList(null);
        for (ApplicationStatusLog log : logs) {
            Integer ord = stageOrdinal.get(log.getToStatus());
            if (ord == null) {
                continue;
            }
            reached.merge(log.getApplicationId(), ord, Math::max);
        }

        /* ② 再用"当前状态"兜底：
              终态 HIRED 必然已到达过前面所有阶段，但日志可能因为
              "从 INTERVIEWING 直接置 HIRED"而没有留下 OFFER_PENDING 的记录。
              这里按状态本身补足，保证不漏计。 */
        List<Application> all = applicationMapper.selectList(null);
        for (Application app : all) {
            Integer ord = stageOrdinal.get(app.getStatus());
            if (ord != null) {
                reached.merge(app.getId(), ord, Math::max);
            }
        }

        /* ③ 反推每阶段"到达过"的数量：到达序号 i 的 = 最大序号 >= i 的条数 */
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 0; i < stages.length; i++) {
            final int stage = i;
            long count = reached.values().stream().filter(max -> max >= stage).count();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("stage", stageNames[i]);
            item.put("count", count);
            result.add(item);
        }
        return result;
    }
}
