/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.enums.AuditStatus;
import com.employment.common.exception.BusinessException;
import com.employment.common.exception.OptimisticLockConflictException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.constant.ResultCode;
import com.employment.common.util.PageUtils;
import com.employment.dto.JobRequest;
import com.employment.dto.JobConditions;
import com.employment.dto.JobFilters;
import java.time.LocalDate;
import com.employment.entity.Company;
import com.employment.entity.Job;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.JobMapper;
import com.employment.vo.JobSuggestionVO;
import com.employment.vo.JobTagVO;
import com.employment.vo.JobVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.employment.config.StatisticsCacheEvictor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 职位服务：学生浏览（仅已审核）、企业发布/管理、管理员审核
 */
@Service
@RequiredArgsConstructor
public class JobService {

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final NotificationOutboxService notificationOutbox;
    /** 写操作后主动失效看板缓存（否则统计数字最长要等 TTL 才更新） */
    private final StatisticsCacheEvictor cacheEvictor;

    private static final Map<String, String> SORT_WHITELIST = Map.of(
            "createTime", "create_time",
            "updateTime", "update_time",
            "id", "id");

    public Job requireById(Long id) {
        Job job = jobMapper.selectById(id);
        if (job == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "职位不存在");
        }
        return job;
    }

    /**
     * 学生浏览/搜索职位：仅展示已审核通过的职位
     */
    public PageResult<JobVO> pageApproved(PageQuery query) {
        return pageApproved(query, null, null);
    }

    public PageResult<JobVO> pageApproved(PageQuery query, String tag, String major) {
        JobFilters filters = new JobFilters();
        filters.setTag(tag);
        filters.setMajor(major);
        return pageApproved(query, filters);
    }

    public PageResult<JobVO> pageApproved(PageQuery query, JobFilters filters) {
        var wrapper = approvedSearch(query.getKeyword(), filters.getTag(), filters.getMajor());
        if (filters.getCompanyId() != null) {
            wrapper.eq(Job::getCompanyId, filters.getCompanyId())
                    .apply("company_id IN (SELECT id FROM company WHERE audit_status='APPROVED')");
        }
        if (filters.getJobType() != null && !filters.getJobType().isBlank()) {
            wrapper.eq(Job::getJobType, filters.getJobType());
        }
        if (filters.getCity() != null && !filters.getCity().isBlank()) {
            wrapper.apply("city LIKE {0} ESCAPE '!'", "%" + JobDiscovery.escapeLike(filters.getCity().strip()) + "%");
        }
        if (filters.getIndustry() != null && !filters.getIndustry().isBlank()) {
            wrapper.apply("company_id IN (SELECT id FROM company WHERE audit_status='APPROVED' AND industry LIKE {0} ESCAPE '!')",
                    "%" + JobDiscovery.escapeLike(filters.getIndustry().strip()) + "%");
        }
        if (filters.getMinSalary() != null && filters.getMinSalary() > 0) {
            wrapper.apply("(" + JobSalaryOrder.LOWER_BOUND + ") >= {0}", filters.getMinSalary());
        }
        Page<Job> page = PageUtils.toPage(query);
        if ("salary".equals(query.getSortField())) {
            wrapper.last(JobSalaryOrder.orderBy("asc".equalsIgnoreCase(query.getSortOrder())));
        } else {
            PageUtils.applySort(page, query, SORT_WHITELIST);
        }
        Page<Job> result = jobMapper.selectPage(page, wrapper);
        if (result.getRecords().isEmpty()) {
            return PageResult.of(List.of(), result.getTotal(), result.getCurrent(), result.getSize());
        }
        return PageResult.of(toVOList(result.getRecords()), result.getTotal(), result.getCurrent(), result.getSize());
    }

    public List<MatchCandidate> approvedMatchCandidates() {
        List<Job> jobs = jobMapper.selectPage(new Page<>(1, 100, false),
                approvedSearch(null, null, null)
                        .select(Job::getId, Job::getCompanyId, Job::getTitle, Job::getSalary,
                                Job::getMajor, Job::getRequirement)
                        .orderByAsc(Job::getId)).getRecords();
        Map<Long, Company> companies = companiesFor(jobs);
        return jobs.stream().map(job -> {
            Company company = companies.get(job.getCompanyId());
            return new MatchCandidate(job, company == null ? null : company.getCompanyName());
        }).toList();
    }

    public record MatchCandidate(Job job, String companyName) { }

    public List<JobSuggestionVO> suggestions(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        String needle = JobDiscovery.normalize(keyword);
        List<Job> candidates = jobMapper.selectPage(new Page<>(1, 24, false),
                approvedSearch(keyword, null, null).orderByDesc(Job::getId)).getRecords();
        List<JobSuggestionVO> suggestions = new ArrayList<>(8);
        candidates.stream()
                .flatMap(job -> JobDiscovery.tags(job).stream())
                .filter(tag -> matchesSuggestion(tag, needle))
                .distinct()
                .sorted(Comparator.comparing((JobTagVO tag) -> !JobDiscovery.normalize(tag.label()).startsWith(needle))
                        .thenComparing(JobTagVO::label))
                .limit(4)
                .map(JobSuggestionVO::fromTag)
                .forEach(suggestions::add);
        candidates.stream()
                .sorted(Comparator.comparing(job -> !JobDiscovery.normalize(job.getTitle()).startsWith(needle)))
                .limit(4)
                .map(job -> new JobSuggestionVO("JOB", job.getTitle(), null, job.getId()))
                .forEach(suggestions::add);
        return suggestions;
    }

    private static boolean matchesSuggestion(JobTagVO tag, String needle) {
        if ("MAJOR".equals(tag.type())) {
            return JobDiscovery.normalize(tag.label()).contains(needle);
        }
        return JobDiscovery.byKey(tag.value()).suggests(needle);
    }

    static LambdaQueryWrapper<Job> openJobs() {
        return new LambdaQueryWrapper<Job>().eq(Job::getAuditStatus, AuditStatus.APPROVED.name())
                .and(d -> d.isNull(Job::getDeadline).or().ge(Job::getDeadline, LocalDate.now()))
                .apply("(headcount IS NULL OR headcount > (SELECT COUNT(*) FROM application a " +
                        "WHERE a.job_id=job.id AND a.status IN ('HIRED','OFFER_PENDING')))");
    }

    private static LambdaQueryWrapper<Job> approvedSearch(String keyword, String tag, String major) {
        var query = openJobs();
        if (tag != null && !tag.isBlank()) {
            JobDiscovery.Tag selected = JobDiscovery.byKey(tag);
            if (selected == null) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "未知的职位标签");
            }
            String sql = selected.titleOnly()
                    ? "REGEXP_LIKE(title, {0}, 'i')"
                    : "REGEXP_LIKE(CONCAT_WS(' ', title, description, requirement), {0}, 'i')";
            query.apply(sql, selected.pattern().pattern());
        }
        if (major != null && !major.isBlank()) {
            query.eq(Job::getMajor, major);
        }
        for (String term : JobDiscovery.terms(keyword)) {
            JobDiscovery.Tag known = JobDiscovery.exact(term);
            if (known != null) {
                query.apply("REGEXP_LIKE(CONCAT_WS(' ', title, description, requirement, major), {0}, 'i')",
                        known.pattern().pattern());
            } else {
                String pattern = "%" + JobDiscovery.escapeLike(term) + "%";
                query.and(words -> words.apply("title LIKE {0} ESCAPE '!'", pattern)
                        .or().apply("description LIKE {0} ESCAPE '!'", pattern)
                        .or().apply("requirement LIKE {0} ESCAPE '!'", pattern)
                        .or().apply("major LIKE {0} ESCAPE '!'", pattern));
            }
        }
        return query;
    }

    /**
     * 职位详情：已审核职位公开；企业本人可查看自己的任意状态职位；管理员可查看全部
     */
    public JobVO detail(Long id, Long currentUserId, String roleKey, Long companyId) {
        Job job = requireById(id);
        boolean approved = AuditStatus.APPROVED.name().equals(job.getAuditStatus());
        boolean isOwner = companyId != null && job.getCompanyId().equals(companyId);
        boolean isAdmin = "ADMIN".equals(roleKey);
        if (!approved && !isOwner && !isAdmin) {
            throw new BusinessException(ResultCode.NOT_FOUND, "职位不存在或未通过审核");
        }
        JobVO result = toVO(job);
        if (!isOwner && !isAdmin && !result.isRecruiting()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "职位已截止或名额已满");
        }
        return result;
    }

    /**
     * 企业发布职位（需企业已通过资质审核；新职位进入待审核）
     */
    public Job publish(Company company, JobRequest request) {
        if (!AuditStatus.APPROVED.name().equals(company.getAuditStatus())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "企业资质未通过审核，暂不能发布职位");
        }
        Job job = new Job();
        job.setCompanyId(company.getId());
        if (request.getConditions() != null) request.getConditions().applyTo(job);
        job.setTitle(request.getTitle());
        job.setDescription(request.getDescription());
        job.setRequirement(request.getRequirement());
        job.setSalary(request.getSalary());
        job.setMajor(request.getMajor());
        job.setAuditStatus(AuditStatus.PENDING.name());
        jobMapper.insert(job);
        // 管理端看板 / 职位审核列表受影响（新增一条待审职位）
        cacheEvictor.evictAll();
        return job;
    }

    /**
     * 企业修改职位：修改后重新进入待审核（审核通过后不可随意改，需重新审核）
     */
    @Transactional
    public Job update(Company company, Long jobId, JobRequest request) {
        Job job = requireOwned(company, jobId);
        if (request.getConditions() != null) request.getConditions().applyTo(job);
        if (job.getHeadcount() != null) {
            jobMapper.lockHeadcount(jobId);
            if (jobMapper.lockedReservations(jobId).size() > job.getHeadcount()) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "招聘人数不能少于待确认和已接受的 Offer 总数");
            }
        }
        job.setTitle(request.getTitle());
        job.setDescription(request.getDescription());
        job.setRequirement(request.getRequirement());
        job.setSalary(request.getSalary());
        job.setMajor(request.getMajor());
        job.setAuditStatus(AuditStatus.PENDING.name());
        job.setRejectReason(null);
        optimisticUpdate(job);
        // 职位从"已通过"退回"待审核"会改变在招职位数与热门职位榜
        cacheEvictor.evictAll();
        return job;
    }

    /** 企业停止招聘：已通过的职位立即从公开列表消失，进行中的投递不受影响。 */
    public Job close(Company company, Long jobId) {
        Job job = requireOwned(company, jobId);
        if (!AuditStatus.APPROVED.name().equals(job.getAuditStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "只有招聘中的职位可以停止");
        }
        job.setAuditStatus(AuditStatus.CLOSED.name());
        job.setRejectReason(null);
        optimisticUpdate(job);
        cacheEvictor.evictAll();
        return job;
    }

    /** 重新开放需再审，避免停招后改内容直接上架。 */
    public Job reopen(Company company, Long jobId) {
        Job job = requireOwned(company, jobId);
        if (!AuditStatus.CLOSED.name().equals(job.getAuditStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "只有已停止的职位可以重新开放");
        }
        job.setAuditStatus(AuditStatus.PENDING.name());
        job.setRejectReason(null);
        optimisticUpdate(job);
        cacheEvictor.evictAll();
        return job;
    }

    /** 管理员下线已通过的职位。 */
    @Transactional
    public void offline(Long jobId, String reason) {
        Job job = requireById(jobId);
        if (!AuditStatus.APPROVED.name().equals(job.getAuditStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "只能下线招聘中的职位");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("下线职位必须填写理由");
        }
        job.setAuditStatus(AuditStatus.CLOSED.name());
        job.setRejectReason(reason);
        optimisticUpdate(job);
        Company company = companyMapper.selectById(job.getCompanyId());
        if (company != null) {
            notificationOutbox.enqueue(company.getUserId(),
                    "您发布的职位《" + job.getTitle() + "》已被管理员下线，理由：" + reason);
        }
        cacheEvictor.evictAll();
    }

    /**
     * 企业查看自己的职位（全部审核状态）
     */
    public PageResult<JobVO> pageCompanyJobs(Long companyId, PageQuery query, String auditStatus) {
        LambdaQueryWrapper<Job> wrapper = new LambdaQueryWrapper<Job>()
                .eq(Job::getCompanyId, companyId)
                .eq(auditStatus != null && !auditStatus.isBlank(), Job::getAuditStatus, auditStatus)
                .and(query.getKeyword() != null && !query.getKeyword().isBlank(),
                        w -> w.like(Job::getTitle, query.getKeyword()));
        Page<Job> page = PageUtils.toPage(query);
        PageUtils.applySort(page, query, SORT_WHITELIST);
        Page<Job> result = jobMapper.selectPage(page, wrapper);
        return PageResult.of(toVOList(result.getRecords()), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 管理员侧职位列表
     */
    public PageResult<JobVO> pageAdmin(PageQuery query, String auditStatus) {
        LambdaQueryWrapper<Job> wrapper = new LambdaQueryWrapper<Job>()
                .eq(auditStatus != null && !auditStatus.isBlank(), Job::getAuditStatus, auditStatus)
                .and(query.getKeyword() != null && !query.getKeyword().isBlank(),
                        w -> w.like(Job::getTitle, query.getKeyword()));
        Page<Job> page = PageUtils.toPage(query);
        PageUtils.applySort(page, query, SORT_WHITELIST);
        Page<Job> result = jobMapper.selectPage(page, wrapper);
        return PageResult.of(toVOList(result.getRecords()), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 企业校验职位归属
     */
    public Job requireOwned(Company company, Long jobId) {
        Job job = requireById(jobId);
        if (!job.getCompanyId().equals(company.getId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该职位");
        }
        return job;
    }

    /**
     * 乐观锁更新（并发冲突 -> 409）
     */
    public void optimisticUpdate(Job job) {
        if (jobMapper.updateById(job) == 0) {
            throw new OptimisticLockConflictException("职位信息已被其他操作修改，请刷新后重试");
        }
    }

    /**
     * 管理员审核职位（驳回附理由；结果通知企业）
     */
    @Transactional
    public void audit(Long jobId, boolean approved, String reason, Long operatorId) {
        Job job = requireById(jobId);
        if (!AuditStatus.PENDING.name().equals(job.getAuditStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "该职位不在待审核状态");
        }
        if (!approved && (reason == null || reason.isBlank())) {
            throw new BusinessException("驳回职位必须填写理由");
        }
        job.setAuditStatus(approved ? AuditStatus.APPROVED.name() : AuditStatus.REJECTED.name());
        job.setRejectReason(approved ? null : reason);
        optimisticUpdate(job);

        Company company = companyMapper.selectById(job.getCompanyId());
        if (company != null) {
            notificationOutbox.enqueue(company.getUserId(),
                    approved ? "您发布的职位《" + job.getTitle() + "》已通过审核"
                            : "您发布的职位《" + job.getTitle() + "》被驳回，理由：" + reason);
        }
        // 🎤 审核会直接改变"在招职位数"与"热门职位榜"，必须立刻失效看板缓存，
        //    否则管理员审完职位去看板还是旧数字（这正是补这个 evictor 的原因）
        cacheEvictor.evictAll();
    }

    public List<JobVO> toVOList(List<Job> jobs) {
        if (jobs == null || jobs.isEmpty()) {
            return List.of();
        }
        Map<Long, Company> companyMap = companiesFor(jobs);
        List<Long> limited = jobs.stream().filter(job -> job.getHeadcount() != null).map(Job::getId).toList();
        Map<Long, Long> taken = limited.isEmpty() ? Map.of() : jobMapper.occupancy(limited).stream()
                .collect(Collectors.toMap(JobMapper.Occupancy::jobId, JobMapper.Occupancy::taken));
        return jobs.stream().map(job -> toVO(job, companyMap.get(job.getCompanyId()),
                taken.getOrDefault(job.getId(), 0L))).toList();
    }

    private Map<Long, Company> companiesFor(List<Job> jobs) {
        List<Long> companyIds = jobs.stream().map(Job::getCompanyId).distinct().toList();
        return companyIds.isEmpty() ? Map.of()
                : companyMapper.selectBatchIds(companyIds).stream()
                        .collect(Collectors.toMap(Company::getId, Function.identity()));
    }

    public JobVO toVO(Job job) {
        long taken = job.getHeadcount() == null ? 0 : jobMapper.occupancy(List.of(job.getId())).stream()
                .mapToLong(JobMapper.Occupancy::taken).sum();
        return toVO(job, companyMapper.selectById(job.getCompanyId()), taken);
    }

    private JobVO toVO(Job job, Company company, long taken) {
        return JobVO.builder()
                .recruiting(AuditStatus.APPROVED.name().equals(job.getAuditStatus())
                        && (job.getDeadline() == null || !job.getDeadline().isBefore(LocalDate.now()))
                        && (job.getHeadcount() == null || taken < job.getHeadcount()))
                .companyPublished(company != null && AuditStatus.APPROVED.name().equals(company.getAuditStatus()))
                .conditions(JobConditions.from(job))
                .remainingSlots(job.getHeadcount() == null ? null : (int) Math.max(0, job.getHeadcount() - taken))
                .id(job.getId())
                .companyId(job.getCompanyId())
                .companyName(company == null ? null : company.getCompanyName())
                .title(job.getTitle())
                .description(job.getDescription())
                .requirement(job.getRequirement())
                .salary(job.getSalary())
                .major(job.getMajor())
                .tags(JobDiscovery.tags(job))
                .auditStatus(job.getAuditStatus())
                .rejectReason(job.getRejectReason())
                .createTime(job.getCreateTime())
                .updateTime(job.getUpdateTime())
                .build();
    }
}
