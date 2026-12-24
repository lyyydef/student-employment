/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.constant.ResultCode;
import com.employment.common.constant.TimeoutPolicy;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.InterviewStatus;
import com.employment.common.exception.BusinessException;
import com.employment.common.exception.OptimisticLockConflictException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.dto.RescheduleDecisionRequest;
import com.employment.dto.RescheduleRequest;
import com.employment.entity.Application;
import com.employment.entity.Company;
import com.employment.entity.InterviewRecord;
import com.employment.entity.InterviewReschedule;
import com.employment.entity.InterviewReschedule.Status;
import com.employment.entity.Job;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.InterviewRecordMapper;
import com.employment.mapper.InterviewRescheduleMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class InterviewRescheduleService {
    private final InterviewRescheduleMapper requests;
    private final InterviewRecordMapper interviews;
    private final ApplicationMapper applications;
    private final JobMapper jobs;
    private final StudentMapper students;
    private final CompanyMapper companies;
    private final ApplicationService applicationService;
    private final NotificationOutboxService outbox;

    @Transactional
    public InterviewReschedule request(Long interviewId, Long userId, RescheduleRequest input) {
        Context context = context(interviewId, true);
        requireStudent(context, userId);
        LocalDateTime now = LocalDateTime.now();
        requireOpen(context, now);
        LocalDateTime proposed = input.proposedTime() == null ? null : input.proposedTime().withNano(0);
        if (proposed == null || !proposed.isAfter(now)
                || proposed.equals(context.interview().getInterviewTime().withNano(0))) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请选择和原时间不同的未来时间");
        }
        String reason = clean(input.reason(), true);
        InterviewReschedule pending = requests.selectOne(new LambdaQueryWrapper<InterviewReschedule>()
                .eq(InterviewReschedule::getInterviewId, interviewId)
                .eq(InterviewReschedule::getStatus, Status.PENDING));
        if (pending != null) {
            if (!expired(pending, context, now)) {
                throw new BusinessException(ResultCode.CONFLICT, "本轮已有待审批的改期申请");
            }
            pending.setStatus(Status.EXPIRED);
            requests.updateById(pending);
        }

        var request = new InterviewReschedule();
        request.setInterviewId(interviewId);
        request.setStudentUserId(userId);
        request.setOriginalTime(context.interview().getInterviewTime());
        request.setProposedTime(proposed);
        request.setReason(reason);
        request.setStatus(Status.PENDING);
        request.setCreatedAt(now);
        requests.insert(request);
        outbox.enqueue(context.company().getUserId(), "《" + context.job().getTitle() + "》收到面试改期申请");
        return request;
    }

    @Transactional
    public InterviewReschedule decide(Long id, Long userId, RescheduleDecisionRequest input) {
        InterviewReschedule existing = requests.selectById(id);
        if (existing == null) throw new BusinessException(ResultCode.NOT_FOUND, "改期申请不存在");
        // 面试行 -> 投递行 -> 申请行。面试反馈更新面试与投递时使用同样的顺序。
        Context context = context(existing.getInterviewId(), true);
        requireCompany(context, userId);
        InterviewReschedule request = requests.selectOne(new LambdaQueryWrapper<InterviewReschedule>()
                .eq(InterviewReschedule::getId, id).last("FOR UPDATE"));
        LocalDateTime now = LocalDateTime.now();
        if (request.getStatus() != Status.PENDING || expired(request, context, now)) {
            throw new BusinessException(ResultCode.CONFLICT, "此改期申请已处理或已过期");
        }
        if (input.approved() == null) throw new BusinessException(ResultCode.BAD_REQUEST, "请选择审批结果");
        String note = clean(input.note(), false);
        boolean approved = input.approved();
        if (approved) {
            InterviewRecord interview = context.interview();
            interview.setInterviewTime(request.getProposedTime());
            interview.setAlternativeTimes("");
            interview.setStatus(InterviewStatus.CONFIRMED.name());
            if (interview.getConfirmTime() == null) interview.setConfirmTime(now);
            if (interviews.updateById(interview) != 1) {
                throw new OptimisticLockConflictException("面试状态已更新，请重新查看");
            }
            // 推进投递版本，已读取旧日程的超时扫描无法提交过期状态。
            applicationService.optimisticUpdate(context.application());
        }
        request.setStatus(approved ? Status.APPROVED : Status.REJECTED);
        request.setDecidedAt(now);
        request.setDecidedBy(userId);
        request.setDecisionNote(note);
        requests.updateById(request);
        outbox.enqueue(request.getStudentUserId(), "《" + context.job().getTitle() + "》面试改期"
                + (approved ? "已通过，请查看新时间" : "未通过，原时间仍有效")
                + (note == null ? "" : "。企业回复：" + note));
        return request;
    }

    public PageResult<InterviewReschedule> history(Long interviewId, LoginUser user, PageQuery query) {
        Context context = context(interviewId, false);
        if (user.isStudent()) {
            requireStudent(context, user.getUserId());
        } else if (user.isCompany()) {
            requireCompany(context, user.getUserId());
        } else if (!user.isAdmin()) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该面试的改期记录");
        }
        Page<InterviewReschedule> page = requests.selectPage(new Page<>(query.getPageNum(), query.getPageSize()),
                new LambdaQueryWrapper<InterviewReschedule>().eq(InterviewReschedule::getInterviewId, interviewId)
                        .orderByDesc(InterviewReschedule::getId));
        LocalDateTime now = LocalDateTime.now();
        for (InterviewReschedule request : page.getRecords()) {
            if (request.getStatus() == Status.PENDING && expired(request, context, now)) {
                request.setStatus(Status.EXPIRED);
            }
        }
        return PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    private Context context(Long interviewId, boolean lock) {
        InterviewRecord interview = lock
                ? interviews.selectOne(new LambdaQueryWrapper<InterviewRecord>()
                    .eq(InterviewRecord::getId, interviewId).last("FOR UPDATE"))
                : interviews.selectById(interviewId);
        if (interview == null) throw new BusinessException(ResultCode.NOT_FOUND, "面试不存在");
        Application application = lock
                ? applications.selectOne(new LambdaQueryWrapper<Application>()
                    .eq(Application::getId, interview.getApplicationId()).last("FOR UPDATE"))
                : applications.selectById(interview.getApplicationId());
        if (application == null) throw new BusinessException(ResultCode.NOT_FOUND, "投递不存在");
        Job job = jobs.selectById(application.getJobId());
        Company company = job == null ? null : companies.selectById(job.getCompanyId());
        if (company == null) throw new BusinessException(ResultCode.NOT_FOUND, "招聘企业不存在");
        Student student = students.selectById(application.getStudentId());
        if (student == null) throw new BusinessException(ResultCode.NOT_FOUND, "学生资料不存在");
        return new Context(interview, application, job, company, student);
    }

    private static void requireStudent(Context context, Long userId) {
        if (!context.student().getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能操作自己的面试");
        }
    }

    private static void requireCompany(Context context, Long userId) {
        if (!context.company().getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能审批本企业的面试");
        }
    }

    private static boolean open(Context context, LocalDateTime now) {
        InterviewRecord interview = context.interview();
        if (!ApplicationStatus.INTERVIEWING.name().equals(context.application().getStatus())
                || interview.getInterviewTime() == null || !interview.getInterviewTime().isAfter(now)) {
            return false;
        }
        if (InterviewStatus.CONFIRMED.name().equals(interview.getStatus())) return true;
        return InterviewStatus.PENDING_CONFIRM.name().equals(interview.getStatus())
                && (interview.getInviteTime() == null
                    || interview.getInviteTime().plusDays(TimeoutPolicy.INTERVIEW_CONFIRM_TIMEOUT_DAYS).isAfter(now));
    }

    private static void requireOpen(Context context, LocalDateTime now) {
        if (!open(context, now)) {
            throw new BusinessException(ResultCode.CONFLICT, "当前面试已经开始、结束或超时，无法申请改期");
        }
    }

    private static boolean expired(InterviewReschedule request, Context context, LocalDateTime now) {
        return !open(context, now) || !request.getOriginalTime().equals(context.interview().getInterviewTime())
                || !request.getProposedTime().isAfter(now);
    }

    private static String clean(String text, boolean required) {
        String value = text == null ? "" : text.strip();
        if ((required && value.isEmpty()) || value.length() > 200) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请填写不超过 200 字的说明");
        }
        return value.isEmpty() ? null : value;
    }

    private record Context(InterviewRecord interview, Application application, Job job, Company company, Student student) {}
}
