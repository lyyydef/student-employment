/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.AuditStatus;
import com.employment.common.enums.InterviewStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
import com.employment.common.exception.OptimisticLockConflictException;
import com.employment.common.constant.ResultCode;
import com.employment.common.constant.TimeoutPolicy;
import com.employment.dto.InterviewFeedbackRequest;
import com.employment.dto.InterviewInviteRequest;
import com.employment.entity.Application;
import com.employment.entity.Company;
import com.employment.entity.InterviewRecord;
import com.employment.entity.Job;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.InterviewRecordMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.vo.InterviewVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 面试服务（固定多轮：初试(1) -> 复试(2) -> 终面(3)）
 * - 企业按顺序发起邀约；通过后自动推进下一轮并发送邀约；淘汰则流程终止
 * - 一轮一条记录：发起新轮次 INSERT 新行，旧行状态置为 PASSED/FAILED
 * - P1 将补充：学生 3 天未确认邀约超时自动拒绝等定时流转
 */
@Service
@RequiredArgsConstructor
public class InterviewService {

    public static final int MAX_ROUND = 3;

    private final InterviewRecordMapper interviewRecordMapper;
    private final ApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final StudentMapper studentMapper;
    private final NotificationOutboxService notificationOutbox;
    private final ApplicationStatusLogService statusLogService;

    /**
     * 企业发起面试邀约（用例 UC-03）：VIEWED 或上一轮已通过时允许
     */
    @Transactional(rollbackFor = Exception.class)
    public InterviewRecord invite(Long userId, Long applicationId, InterviewInviteRequest request) {
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getUserId, userId));
        if (company == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "企业资料不存在");
        }
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "投递记录不存在");
        }
        Job job = jobMapper.selectById(application.getJobId());
        if (job == null || !job.getCompanyId().equals(company.getId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该投递记录");
        }

        String appStatus = application.getStatus();
        if (!ApplicationStatus.VIEWED.name().equals(appStatus)
                && !ApplicationStatus.INTERVIEWING.name().equals(appStatus)) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "当前状态不能发起面试邀约");
        }

        InterviewRecord last = latestRecord(applicationId);
        int nextRound = last == null ? 1 : last.getRound() + 1;
        if (nextRound > MAX_ROUND) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "面试轮次最多三轮（初试/复试/终面）");
        }
        if (last != null && (InterviewStatus.PENDING_CONFIRM.name().equals(last.getStatus())
                || InterviewStatus.CONFIRMED.name().equals(last.getStatus()))) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "当前轮次尚未结束，不能发起下一轮邀约");
        }
        requireApprovedForInvitation(company.getId());

        InterviewRecord record = new InterviewRecord();
        record.setApplicationId(applicationId);
        record.setRound(nextRound);
        record.setStatus(InterviewStatus.PENDING_CONFIRM.name());
        InterviewSlots.assign(record, request.getInterviewTime(), request.getAlternativeTimes());
        record.setLocation(request.getLocation());
        record.setInviteTime(LocalDateTime.now());
        interviewRecordMapper.insert(record);

        application.setStatus(ApplicationStatus.INTERVIEWING.name());
        updateApplicationWithLock(application);
        if (ApplicationStatus.VIEWED.name().equals(appStatus)) {
            statusLogService.log(applicationId, ApplicationStatus.VIEWED.name(),
                    ApplicationStatus.INTERVIEWING.name(), userId, "COMPANY", null);
        }

        Student student = studentMapper.selectById(application.getStudentId());
        if (student != null) {
            notificationOutbox.enqueue(student.getUserId(),
                    "企业邀请您参加《" + job.getTitle() + "》" + InterviewStatus.roundName(nextRound)
                            + "面试，请及时确认");
        }
        return record;
    }

    /**
     * 学生确认面试邀约（RESTful：PUT /api/v1/interviews/{id}/confirm）
     */
    @Transactional(rollbackFor = Exception.class)
    public InterviewRecord confirm(Long userId, Long recordId) {
        return confirm(userId, recordId, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public InterviewRecord confirm(Long userId, Long recordId, String selectedTime) {
        InterviewRecord record = requireById(recordId);
        Application application = applicationMapper.selectById(record.getApplicationId());
        if (application == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "投递记录不存在");
        }
        Student student = studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getUserId, userId));
        if (student == null || !student.getId().equals(application.getStudentId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该面试记录");
        }

        requireActiveInterview(application);
        if (InterviewStatus.CONFIRMED.name().equals(record.getStatus())) {
            if (selectedTime != null && !record.getInterviewTime().equals(InterviewSlots.parse(selectedTime))) {
                throw new BusinessException(ResultCode.CONFLICT, "已确认其他时间，如需调整请申请改期");
            }
            return record; // 幂等：重复确认直接返回成功
        }
        if (!InterviewStatus.PENDING_CONFIRM.name().equals(record.getStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "当前面试记录状态不能确认");
        }
        /**
         * ⚠️ 邀约确认超时校验（补齐 1003 契约）
         *
         * API文档 §9.x 明确规定：超过确认时限未确认应返回业务码 **1003
         * 「面试邀约已超时」**。但原实现只校验了状态、**完全没有校验时间**，
         * 后果有两个：
         *   ① 超时之后学生仍能"确认成功"，企业侧继续往下走流程；
         *   ② 若定时任务（每天 02:00）已经把这行扫成 EXPIRED，
         *      学生再点就得到 1004「当前状态不能确认」，语义完全不对。
         * 这里按与 TimeoutScanTask 同一个常量判定，保证"接口返回 1003"
         * 与"定时任务置为超时"两条路径**口径一致**（同一个 INTERVIEW_CONFIRM_TIMEOUT_DAYS）。
         */
        if (record.getInviteTime() != null
                && record.getInviteTime().isBefore(
                        LocalDateTime.now().minusDays(TimeoutPolicy.INTERVIEW_CONFIRM_TIMEOUT_DAYS))) {
            throw new BusinessException(ResultCode.INTERVIEW_TIMEOUT,
                    "面试邀约已超时（超过 " + TimeoutPolicy.INTERVIEW_CONFIRM_TIMEOUT_DAYS
                            + " 天未确认），请等待企业重新邀约");
        }
        InterviewSlots.choose(record, selectedTime);
        record.setStatus(InterviewStatus.CONFIRMED.name());
        record.setConfirmTime(LocalDateTime.now());
        updateRecordWithLock(record);
        updateApplicationWithLock(application);

        Job job = jobMapper.selectById(application.getJobId());
        Company company = job == null ? null : companyMapper.selectById(job.getCompanyId());
        if (company != null) {
            notificationOutbox.enqueue(company.getUserId(),
                    "学生已确认参加《" + (job == null ? "" : job.getTitle()) + "》"
                            + InterviewStatus.roundName(record.getRound()) + "面试，时间为 "
                            + String.valueOf(record.getInterviewTime()).replace('T', ' '));
        }
        return record;
    }

    /**
     * 企业反馈面试结果：
     * - FAIL：流程终止，投递 -> REJECTED（企业淘汰）
     * - PASS：本轮结束；终面通过 -> OFFER_PENDING 并通知学生；非终面 -> 自动推进下一轮并发送邀约
     */
    @Transactional(rollbackFor = Exception.class)
    public InterviewRecord feedback(Long userId, Long recordId, InterviewFeedbackRequest request) {
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getUserId, userId));
        if (company == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "企业资料不存在");
        }
        InterviewRecord record = requireById(recordId);
        Application application = applicationMapper.selectById(record.getApplicationId());
        if (application == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "投递记录不存在");
        }
        Job job = jobMapper.selectById(application.getJobId());
        if (job == null || !job.getCompanyId().equals(company.getId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该面试记录");
        }
        requireActiveInterview(application);
        if (!InterviewStatus.CONFIRMED.name().equals(record.getStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "学生尚未确认邀约，不能反馈面试结果");
        }

        Student student = studentMapper.selectById(application.getStudentId());
        boolean pass = "PASS".equals(request.getResult());
        String rejectionNote = request.getRejectionNote() == null ? "" : request.getRejectionNote().strip();
        if (!pass && (rejectionNote.isBlank() || rejectionNote.length() > 200)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "淘汰时请填写学生可见的原因（最多 200 字）");
        }
        if (request.getEvaluation() != null && !request.getEvaluation().isBlank()) {
            record.setEvaluation(request.getEvaluation().strip());
        }
        if (pass && record.getRound() < MAX_ROUND) {
            requireApprovedForInvitation(company.getId());
            if (request.getNextInterviewTime() == null) {
                throw new BusinessException(ResultCode.BAD_REQUEST,
                        "面试通过且非终面时，必须指定下一轮面试时间");
            }
        }
        if (pass) {
            if (record.getRound() >= MAX_ROUND) {
                // A current read also covers a quota set while the interview was being evaluated.
                Integer limit = jobMapper.lockHeadcount(job.getId());
                if (limit != null && jobMapper.lockedReservations(job.getId()).size() >= limit) {
                    throw new BusinessException(ResultCode.CONFLICT, "该岗位名额已满，请先核对待确认的 Offer 或调整招聘人数");
                }
            }
            record.setStatus(InterviewStatus.PASSED.name());
            record.setFeedbackTime(LocalDateTime.now());
            updateRecordWithLock(record);

            if (record.getRound() >= MAX_ROUND) {
                // 终面通过 -> 发出录用 Offer
                application.setStatus(ApplicationStatus.OFFER_PENDING.name());
                updateApplicationWithLock(application);
                if (request.getOffer() != null && applicationMapper.issueLetter(application.getId(), request.getOffer()) != 1) {
                    throw new BusinessException(ResultCode.CONFLICT, "录用通知书生成失败，请刷新后重试");
                }
                statusLogService.log(application.getId(), ApplicationStatus.INTERVIEWING.name(),
                        ApplicationStatus.OFFER_PENDING.name(), userId, "COMPANY", "终面通过，发出Offer");
                if (student != null) {
                    notificationOutbox.enqueue(student.getUserId(),
                            "恭喜您通过《" + job.getTitle() + "》终面，收到录用 Offer，请在 3 天内确认");
                }
            } else {
                // 自动推进下一轮并发送邀约（一轮一条记录：INSERT 新行）
                int nextRound = record.getRound() + 1;
                InterviewRecord next = new InterviewRecord();
                next.setApplicationId(application.getId());
                next.setRound(nextRound);
                next.setStatus(InterviewStatus.PENDING_CONFIRM.name());
                InterviewSlots.assign(next, request.getNextInterviewTime(), request.getAlternativeTimes());
                next.setLocation(request.getNextLocation());
                next.setInviteTime(LocalDateTime.now());
                interviewRecordMapper.insert(next);
                updateApplicationWithLock(application);
                if (student != null) {
                    notificationOutbox.enqueue(student.getUserId(),
                            "恭喜您通过《" + job.getTitle() + "》" + InterviewStatus.roundName(record.getRound())
                                    + "，请确认" + InterviewStatus.roundName(nextRound) + "面试邀约");
                }
            }
        } else {
            record.setStatus(InterviewStatus.FAILED.name());
            record.setRejectionNote(rejectionNote);
            record.setFeedbackTime(LocalDateTime.now());
            updateRecordWithLock(record);

            application.setStatus(ApplicationStatus.REJECTED.name());
            application.setRejectReason(RejectReason.COMPANY_ELIMINATED.name());
            updateApplicationWithLock(application);
            statusLogService.log(application.getId(), ApplicationStatus.INTERVIEWING.name(),
                    ApplicationStatus.REJECTED.name(), userId, "COMPANY", rejectionNote);
            if (student != null) {
                notificationOutbox.enqueue(student.getUserId(),
                        "很遗憾，您在《" + job.getTitle() + "》" + InterviewStatus.roundName(record.getRound())
                                + "面试中未通过");
            }
        }
        return record;
    }

    /**
     * 查看某投递的全部面试轮次（学生本人 / 职位所属企业 / 管理员）
     */
    public List<InterviewVO> listByApplication(Long applicationId) {
        return listByApplication(applicationId, false);
    }

    private List<InterviewVO> listByApplication(Long applicationId, boolean showEvaluation) {
        List<InterviewRecord> records = interviewRecordMapper.selectList(
                new LambdaQueryWrapper<InterviewRecord>()
                        .eq(InterviewRecord::getApplicationId, applicationId)
                        .orderByAsc(InterviewRecord::getRound));
        return records.stream().map(record -> toVO(record, showEvaluation)).toList();
    }

    /**
     * 带权限校验的轮次列表
     */
    public List<InterviewVO> listByApplicationChecked(Long applicationId, com.employment.security.LoginUser loginUser) {
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "投递记录不存在");
        }
        if (loginUser.isAdmin()) {
            return listByApplication(applicationId, true);
        }
        if (loginUser.isStudent()) {
            Student student = studentMapper.selectOne(
                    new LambdaQueryWrapper<Student>().eq(Student::getUserId, loginUser.getUserId()));
            if (student == null || !student.getId().equals(application.getStudentId())) {
                throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该面试记录");
            }
            return listByApplication(applicationId);
        }
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getUserId, loginUser.getUserId()));
        Job job = jobMapper.selectById(application.getJobId());
        if (company == null || job == null || !job.getCompanyId().equals(company.getId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该面试记录");
        }
        return listByApplication(applicationId, true);
    }

    public InterviewRecord requireById(Long id) {
        InterviewRecord record = interviewRecordMapper.selectById(id);
        if (record == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "面试记录不存在");
        }
        return record;
    }

    private InterviewRecord latestRecord(Long applicationId) {
        return interviewRecordMapper.selectOne(new LambdaQueryWrapper<InterviewRecord>()
                .eq(InterviewRecord::getApplicationId, applicationId)
                .orderByDesc(InterviewRecord::getRound)
                .last("LIMIT 1"));
    }

    private static void requireActiveInterview(Application application) {
        if (!ApplicationStatus.INTERVIEWING.name().equals(application.getStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "投递已结束或不在面试阶段");
        }
    }

    private void requireApprovedForInvitation(Long companyId) {
        if (!AuditStatus.APPROVED.name().equals(companyMapper.selectAuditStatusForUpdate(companyId))) {
            throw new BusinessException(ResultCode.FORBIDDEN, "企业资质审核通过后才能发起面试邀约");
        }
    }

    private void updateRecordWithLock(InterviewRecord record) {
        if (interviewRecordMapper.updateById(record) == 0) {
            throw new OptimisticLockConflictException("面试记录已被其他操作修改，请刷新后重试");
        }
    }

    private void updateApplicationWithLock(Application application) {
        if (applicationMapper.updateById(application) == 0) {
            throw new OptimisticLockConflictException("投递状态已被其他操作修改，请刷新后重试");
        }
    }

    public static InterviewVO toVO(InterviewRecord record) {
        return toVO(record, false);
    }

    private static InterviewVO toVO(InterviewRecord record, boolean showEvaluation) {
        return InterviewVO.builder()
                .id(record.getId())
                .applicationId(record.getApplicationId())
                .round(record.getRound())
                .roundName(InterviewStatus.roundName(record.getRound()))
                .status(record.getStatus())
                .statusDesc(statusDesc(record.getStatus()))
                .interviewTime(record.getInterviewTime())
                .availableTimes(InterviewSlots.choices(record))
                .location(record.getLocation())
                .inviteTime(record.getInviteTime())
                .confirmTime(record.getConfirmTime())
                .feedbackTime(record.getFeedbackTime())
                .rejectionNote(record.getRejectionNote())
                .evaluation(showEvaluation ? record.getEvaluation() : null)
                .build();
    }

    private static String statusDesc(String status) {
        try {
            return status == null ? null : InterviewStatus.valueOf(status).getDesc();
        } catch (IllegalArgumentException e) {
            return status;
        }
    }
}
