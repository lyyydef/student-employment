/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.AuditStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
import com.employment.common.exception.OptimisticLockConflictException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.constant.ResultCode;
import com.employment.common.constant.TimeoutPolicy;
import com.employment.common.util.PageUtils;
import com.employment.entity.Application;
import com.employment.entity.Company;
import com.employment.entity.Job;
import com.employment.entity.Resume;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.service.state.StateFactory;
import com.employment.vo.ApplicationVO;
import com.employment.vo.AttachmentVO;
import com.employment.vo.CompanyApplicationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 投递服务（P1 状态模式重构：if/else -> ApplicationState 接口 + 6 个实现类）
 * 学生行锁串行化同一学生的投递，职位行锁协调职位变更；状态更新使用乐观锁。
 * 投递变更和待发送通知写在同一个事务中。
 */
@Service
@RequiredArgsConstructor
public class ApplicationService {

    private static final int DAILY_LIMIT = 10;
    private static final int COOLDOWN_DAYS = 7;

    private final ApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final StudentMapper studentMapper;
    private final ResumeService resumeService;
    private final CompanyMapper companyMapper;
    private final ApplicationStatusLogService statusLogService;
    private final NotificationOutboxService notificationOutbox;
    private final ApplicationSnapshotService snapshotService;

    @Transactional(rollbackFor = Exception.class)
    public Application apply(Long userId, Long jobId) {
        return apply(userId, jobId, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Application apply(Long userId, Long jobId, Long resumeId) {
        // 先锁学生，再检查日额度。锁职位不能阻止同一学生同时投递不同职位。
        // 此前不得进行快照读，确保等待锁后按最新已提交投递数校验。
        Student student = studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getUserId, userId).last("FOR UPDATE"));
        if (student == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "学生资料不存在，请先完善资料");
        }

        Job job = jobMapper.selectOne(new LambdaQueryWrapper<Job>()
                .eq(Job::getId, jobId).last("FOR UPDATE"));
        if (job == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "职位不存在");
        }
        if (AuditStatus.CLOSED.name().equals(job.getAuditStatus())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "该职位已停止招聘");
        }
        if (!AuditStatus.APPROVED.name().equals(job.getAuditStatus())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "职位未通过审核，无法投递");
        }
        if (job.getDeadline() != null && job.getDeadline().isBefore(java.time.LocalDate.now())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "该职位已超过招聘截止日期");
        }
        if (job.getHeadcount() != null && jobMapper.lockedReservations(jobId).size() >= job.getHeadcount()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "该职位名额已满");
        }

        Resume resume = resumeId == null
                ? resumeService.getDefault(student)
                : resumeService.requireOwned(student.getId(), resumeId);
        if (resume == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请先创建简历再投递");
        }

        LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        Long todayCount = applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                .eq(Application::getStudentId, student.getId())
                .ge(Application::getCreateTime, todayStart));
        if (todayCount != null && todayCount >= DAILY_LIMIT) {
            throw new BusinessException(ResultCode.DAILY_LIMIT_EXCEEDED, "每日投递限额已满（10 个）");
        }

        List<Application> withdrawn = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .eq(Application::getStudentId, student.getId())
                .eq(Application::getJobId, jobId)
                .eq(Application::getStatus, ApplicationStatus.WITHDRAWN.name())
                .orderByDesc(Application::getUpdateTime)
                .last("LIMIT 1"));
        if (!withdrawn.isEmpty()) {
            LocalDateTime lastWithdraw = withdrawn.get(0).getUpdateTime();
            if (lastWithdraw != null && lastWithdraw.isAfter(LocalDateTime.now().minusDays(COOLDOWN_DAYS))) {
                throw new BusinessException(ResultCode.COOLDOWN_NOT_EXPIRED, "撤回后 7 天冷却期内不可重复投递");
            }
        }

        Long activeCount = applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                .eq(Application::getStudentId, student.getId())
                .eq(Application::getJobId, jobId)
                .notIn(Application::getStatus,
                        ApplicationStatus.REJECTED.name(), ApplicationStatus.WITHDRAWN.name(),
                        ApplicationStatus.EXPIRED.name()));
        if (activeCount != null && activeCount > 0) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "该职位已有进行中或已录用的投递，不可重复投递");
        }

        Application application = new Application();
        application.setJobId(jobId);
        application.setStudentId(student.getId());
        application.setResumeId(resume.getId());
        application.setStatus(ApplicationStatus.SUBMITTED.name());
        applicationMapper.insert(application);
        snapshotService.capture(application, student, job);

        statusLogService.log(application.getId(), null, ApplicationStatus.SUBMITTED.name(),
                userId, "STUDENT", null);

        Company company = companyMapper.selectById(job.getCompanyId());
        if (company != null) {
            notificationOutbox.enqueue(company.getUserId(),
                    "学生 " + safeName(student.getRealName()) + " 投递了您的职位《" + job.getTitle() + "》");
        }
        return application;
    }

    @Transactional(rollbackFor = Exception.class)
    public Application withdraw(Long userId, Long applicationId) {
        Application application = requireOwnedByStudent(userId, applicationId);
        String fromStatus = application.getStatus();

        StateFactory.of(application).withdraw(application);
        optimisticUpdate(application);

        statusLogService.log(application.getId(), fromStatus, ApplicationStatus.WITHDRAWN.name(),
                userId, "STUDENT", RejectReason.STUDENT_WITHDRAWN.getDesc());

        Job job = jobMapper.selectById(application.getJobId());
        Company company = job == null ? null : companyMapper.selectById(job.getCompanyId());
        if (company != null) {
            notificationOutbox.enqueue(company.getUserId(),
                    "有学生撤回了对职位《" + job.getTitle() + "》的投递");
        }
        return application;
    }

    @Transactional(rollbackFor = Exception.class)
    public Application rejectScreening(Long userId, Long applicationId, String reason) {
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getUserId, userId));
        if (company == null) throw new BusinessException(ResultCode.FORBIDDEN, "企业资料不存在");
        Application application = requireById(applicationId);
        Job job = jobMapper.selectById(application.getJobId());
        if (job == null || !company.getId().equals(job.getCompanyId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权拒绝此投递");
        }

        String from = application.getStatus();
        if (!ApplicationStatus.SUBMITTED.name().equals(from) && !ApplicationStatus.VIEWED.name().equals(from)) {
            throw new BusinessException(ResultCode.CONFLICT, "只有已投递或已查看的简历可以筛选拒绝");
        }
        if (reason == null || reason.isBlank() || reason.length() > 200) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请填写不超过 200 字的拒绝原因");
        }
        String note = reason.strip();
        application.setStatus(ApplicationStatus.REJECTED.name());
        application.setRejectReason(RejectReason.COMPANY_SCREENING_REJECTED.name());
        optimisticUpdate(application);
        statusLogService.log(applicationId, from, application.getStatus(), userId, "COMPANY", note);
        Student student = studentMapper.selectById(application.getStudentId());
        if (student != null) {
            notificationOutbox.enqueue(student.getUserId(),
                    "您投递的《" + job.getTitle() + "》简历筛选未通过。原因：" + note);
        }
        return application;
    }

    @Transactional(rollbackFor = Exception.class)
    public Application view(Long userId, Long applicationId) {
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getUserId, userId));
        if (company == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "企业资料不存在");
        }
        Application application = requireById(applicationId);
        requireOwnedByCompany(company, application);

        String fromStatus = application.getStatus();
        // 幂等：仅 SUBMITTED -> VIEWED；InterviewingState.view() 不做变更
        if (ApplicationStatus.SUBMITTED.name().equals(application.getStatus())) {
            StateFactory.of(application).view(application);
            optimisticUpdate(application);
            statusLogService.log(application.getId(), fromStatus, ApplicationStatus.VIEWED.name(),
                    userId, "COMPANY", null);

            Student student = studentMapper.selectById(application.getStudentId());
            Job job = jobMapper.selectById(application.getJobId());
            if (student != null) {
                notificationOutbox.enqueue(student.getUserId(),
                        "企业已查看您对职位《" + (job == null ? "" : job.getTitle()) + "》的投递");
            }
        }
        return application;
    }

    @Transactional(rollbackFor = Exception.class)
    public Application confirmOffer(Long userId, Long applicationId, boolean accept) {
        Application application = requireOwnedByStudent(userId, applicationId);
        if (ApplicationStatus.OFFER_PENDING.name().equals(application.getStatus())
                && application.getUpdateTime() != null
                && application.getUpdateTime().isBefore(
                        LocalDateTime.now().minusDays(TimeoutPolicy.OFFER_CONFIRM_TIMEOUT_DAYS))) {
            throw new BusinessException(ResultCode.OFFER_TIMEOUT,
                    "Offer 已超时（超过 " + TimeoutPolicy.OFFER_CONFIRM_TIMEOUT_DAYS + " 天未确认）");
        }
        String fromStatus = application.getStatus();

        StateFactory.of(application).confirmOffer(application, accept);
        optimisticUpdate(application);

        statusLogService.log(application.getId(), fromStatus, application.getStatus(),
                userId, "STUDENT", accept ? null : RejectReason.STUDENT_REJECTED.getDesc());

        Job job = jobMapper.selectById(application.getJobId());
        Company company = job == null ? null : companyMapper.selectById(job.getCompanyId());
        Student student = studentMapper.selectById(application.getStudentId());
        if (company != null) {
            notificationOutbox.enqueue(company.getUserId(),
                    "学生 " + safeName(student == null ? null : student.getRealName())
                            + (accept ? " 已接受职位《" : " 已拒绝职位《")
                            + (job == null ? "" : job.getTitle()) + "》的 Offer");
        }
        return application;
    }

    /**
     * 超时失效过期投递（由 TimeoutScanTask 调用）
     * 根据当前状态执行对应的超时逻辑
     */
    @Transactional(rollbackFor = Exception.class)
    public void processTimeout(Application application, Long systemOperatorId) {
        String fromStatus = application.getStatus();
        StateFactory.of(application).expire(application);
        optimisticUpdate(application);

        String toStatus = application.getStatus();
        String reason = application.getRejectReason();

        statusLogService.log(application.getId(), fromStatus, toStatus,
                systemOperatorId, "SYSTEM", reason);

        Long notifyUserId = getNotificationTargetUserId(application);
        if (notifyUserId != null) {
            Job job = jobMapper.selectById(application.getJobId());
            String jobTitle = job == null ? "" : job.getTitle();
            /**
             * ⚠️ 这里**不能**直接 `RejectReason.valueOf(reason)`（审计发现）：
             *    reason 来自实体字段，而实体可能来自
             *    ① 状态类（Submitted/Viewed/OfferPending 会自己设好）；
             *    ② 定时任务（面试超时那两支由 TimeoutScanTask 先 set 再调用）；
             *    ③ **历史数据或人工改库**——值可能是旧枚举名、空串、null。
             *    一旦 valueOf 抛 IllegalArgumentException，会被全局异常处理器
             *    兜成 **HTTP 500「服务器内部错误」**，而不是可读的业务提示。
             *    改成"查表 + 兜底原文"，最坏情况也只是文案不优雅，不会 500。
             */
            String desc = reasonDesc(reason);
            notificationOutbox.enqueue(notifyUserId,
                    "您对职位《" + jobTitle + "》的投递已失效"
                            + (desc == null || desc.isBlank() ? "" : "，原因：" + desc));
        }
    }

    private Long getNotificationTargetUserId(Application application) {
        Student student = studentMapper.selectById(application.getStudentId());
        return student != null ? student.getUserId() : null;
    }

    public PageResult<ApplicationVO> pageStudentApplications(Long userId, PageQuery query, String status) {
        Student student = studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getUserId, userId));
        if (student == null) {
            return PageResult.of(List.of(), 0, query.getPageNum(), query.getPageSize());
        }
        LambdaQueryWrapper<Application> wrapper = new LambdaQueryWrapper<Application>()
                .eq(Application::getStudentId, student.getId())
                .eq(status != null && !status.isBlank(), Application::getStatus, status)
                .orderByDesc(Application::getCreateTime);
        Page<Application> page = applicationMapper.selectPage(PageUtils.toPage(query), wrapper);
        return PageResult.of(toStudentVOList(page.getRecords()), page.getTotal(), page.getCurrent(), page.getSize());
    }

    public PageResult<CompanyApplicationVO> pageCompanyApplications(
            Long userId, PageQuery query, Long jobId, String status, boolean completedInterviews) {
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getUserId, userId));
        if (company == null) {
            return PageResult.of(List.of(), 0, query.getPageNum(), query.getPageSize());
        }
        LambdaQueryWrapper<Job> jobWrapper = new LambdaQueryWrapper<Job>()
                .eq(Job::getCompanyId, company.getId())
                .eq(jobId != null, Job::getId, jobId);
        List<Long> jobIds = jobMapper.selectList(jobWrapper).stream().map(Job::getId).toList();
        if (jobIds.isEmpty()) {
            return PageResult.of(List.of(), 0, query.getPageNum(), query.getPageSize());
        }
        LambdaQueryWrapper<Application> wrapper = new LambdaQueryWrapper<Application>()
                .in(Application::getJobId, jobIds)
                .eq(status != null && !status.isBlank(), Application::getStatus, status)
                .ne(completedInterviews, Application::getStatus, ApplicationStatus.INTERVIEWING.name())
                .apply(completedInterviews,
                        "EXISTS (SELECT 1 FROM interview_record ir WHERE ir.application_id = application.id)")
                .orderByDesc(Application::getCreateTime);
        Page<Application> page = applicationMapper.selectPage(PageUtils.toPage(query), wrapper);
        return PageResult.of(toCompanyVOList(page.getRecords()), page.getTotal(), page.getCurrent(), page.getSize());
    }

    public Application requireById(Long id) {
        Application application = applicationMapper.selectById(id);
        if (application == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "投递记录不存在");
        }
        return application;
    }

    public Application requireOwnedByStudent(Long userId, Long applicationId) {
        Application application = requireById(applicationId);
        Student student = studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getUserId, userId));
        if (student == null || !student.getId().equals(application.getStudentId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该投递记录");
        }
        return application;
    }

    public void requireOwnedByCompany(Company company, Application application) {
        Job job = jobMapper.selectById(application.getJobId());
        if (job == null || !job.getCompanyId().equals(company.getId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该投递记录");
        }
    }

    public void optimisticUpdate(Application application) {
        if (applicationMapper.updateById(application) == 0) {
            throw new OptimisticLockConflictException("投递状态已被其他操作修改，请刷新后重试");
        }
    }

    public List<ApplicationVO> toStudentVOList(List<Application> applications) {
        if (applications == null || applications.isEmpty()) {
            return List.of();
        }
        List<Long> jobIds = applications.stream().map(Application::getJobId).distinct().toList();
        Map<Long, Job> jobMap = jobMapper.selectBatchIds(jobIds).stream()
                .collect(Collectors.toMap(Job::getId, Function.identity()));
        List<Long> companyIds = jobMap.values().stream().map(Job::getCompanyId).distinct().toList();
        Map<Long, Company> companyMap = companyIds.isEmpty() ? Map.of()
                : companyMapper.selectBatchIds(companyIds).stream()
                        .collect(Collectors.toMap(Company::getId, Function.identity()));
        return applications.stream().map(app -> {
            Job job = jobMap.get(app.getJobId());
            Company company = job == null ? null : companyMap.get(job.getCompanyId());
            return ApplicationVO.builder()
                    .id(app.getId())
                    .jobId(app.getJobId())
                    .jobTitle(job == null ? null : job.getTitle())
                    .salary(job == null ? null : job.getSalary())
                    .companyName(company == null ? null : company.getCompanyName())
                    .status(app.getStatus())
                    .statusDesc(statusDesc(app.getStatus()))
                    .rejectReason(app.getRejectReason())
                    .rejectReasonDesc(reasonDesc(app.getRejectReason()))
                    .resumeId(app.getResumeId())
                    .createTime(app.getCreateTime())
                    .updateTime(app.getUpdateTime())
                    .build();
        }).toList();
    }

    public List<CompanyApplicationVO> toCompanyVOList(List<Application> applications) {
        if (applications == null || applications.isEmpty()) {
            return List.of();
        }
        List<Long> jobIds = applications.stream().map(Application::getJobId).distinct().toList();
        Map<Long, Job> jobMap = jobMapper.selectBatchIds(jobIds).stream()
                .collect(Collectors.toMap(Job::getId, Function.identity()));
        List<Long> studentIds = applications.stream().map(Application::getStudentId).distinct().toList();
        Map<Long, Student> studentMap = studentMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(Student::getId, Function.identity()));
        var snapshotMap = snapshotService.forApplications(applications.stream().map(Application::getId).toList());
        return applications.stream().map(app -> {
            Job job = jobMap.get(app.getJobId());
            Student student = studentMap.get(app.getStudentId());
            var snapshot = snapshotMap.get(app.getId());
            Resume resume = snapshot == null ? null : snapshot.version().resume();
            var attachments = snapshot == null ? List.<AttachmentVO>of() : snapshot.version().attachments();
            if (snapshot != null) {
                job = snapshot.job();
                student = snapshot.student();
            }
            return CompanyApplicationVO.builder()
                    .id(app.getId())
                    .jobId(app.getJobId())
                    .jobTitle(job == null ? null : job.getTitle())
                    .status(app.getStatus())
                    .statusDesc(statusDesc(app.getStatus()))
                    .studentId(app.getStudentId())
                    .studentName(student == null ? null : student.getRealName())
                    .major(student == null ? null : student.getMajor())
                    .graduationYear(student == null ? null : student.getGraduationYear())
                    .education(student == null ? null : student.getEducation())
                    .educationJson(resume == null ? null : resume.getEducationJson())
                    .projectJson(resume == null ? null : resume.getProjectJson())
                    .skillJson(resume == null ? null : resume.getSkillJson())
                    .summary(resume == null ? null : resume.getSummary())
                    .intention(resume == null ? null : resume.getIntention())
                    .phone(resume == null ? null : resume.getPhone())
                    .email(resume == null ? null : resume.getEmail())
                    .city(resume == null ? null : resume.getCity())
                    .github(resume == null ? null : resume.getGithub())
                    .internshipJson(resume == null ? null : resume.getInternshipJson())
                    .campusJson(resume == null ? null : resume.getCampusJson())
                    .snapshotAvailable(snapshot != null)
                    .resumeVersion(snapshot == null ? null : snapshot.version().versionNo())
                    .attachments(attachments)
                    .attachment(attachments.isEmpty() ? null : attachments.getFirst())
                    .createTime(app.getCreateTime())
                    .updateTime(app.getUpdateTime())
                    .build();
        }).toList();
    }

    public static String statusDesc(String status) {
        try {
            return status == null ? null : ApplicationStatus.valueOf(status).getDesc();
        } catch (IllegalArgumentException e) {
            return status;
        }
    }

    public static String reasonDesc(String reason) {
        try {
            return reason == null ? null : RejectReason.valueOf(reason).getDesc();
        } catch (IllegalArgumentException e) {
            return reason;
        }
    }

    private String safeName(String name) {
        return name != null && !name.isBlank() ? name : "***";
    }
}
