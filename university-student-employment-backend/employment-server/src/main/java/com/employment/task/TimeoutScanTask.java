/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.constant.TimeoutPolicy;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.InterviewStatus;
import com.employment.common.enums.RejectReason;
import com.employment.entity.Application;
import com.employment.entity.InterviewRecord;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.InterviewRecordMapper;
import com.employment.service.ApplicationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 超时自动流转定时任务（P1：每日凌晨 2 点扫描）
 *
 * 规则：
 * 1. SUBMITTED 15天未查看 → EXPIRED（未查看超时）
 * 2. VIEWED 30天未邀约 → EXPIRED（已查看未邀约超时）
 * 3. INTERVIEWING 各轮次：
 *    a) PENDING_CONFIRM 3天未确认 → REJECTED（超时未确认面试）
 *    b) 约定时间+7天  CONFIRMED 未反馈 → REJECTED（企业超时未反馈）
 * 4. OFFER_PENDING 3天未确认 → REJECTED（超时未确认Offer）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TimeoutScanTask {

    /**
     * ⚠️ 阈值统一引用 {@link TimeoutPolicy}（单一来源）：
     *    学生点「确认参加」的接口校验也读同一组常量，
     *    避免"定时任务已判超时、接口却还允许确认"这类两套口径漂移。
     */
    private static final int NOT_VIEWED_TIMEOUT_DAYS = TimeoutPolicy.NOT_VIEWED_TIMEOUT_DAYS;
    private static final int VIEWED_NO_INVITE_TIMEOUT_DAYS = TimeoutPolicy.VIEWED_NO_INVITE_TIMEOUT_DAYS;
    private static final int INTERVIEW_CONFIRM_TIMEOUT_DAYS = TimeoutPolicy.INTERVIEW_CONFIRM_TIMEOUT_DAYS;
    private static final int INTERVIEW_FEEDBACK_TIMEOUT_DAYS = TimeoutPolicy.INTERVIEW_FEEDBACK_TIMEOUT_DAYS;
    private static final int OFFER_CONFIRM_TIMEOUT_DAYS = TimeoutPolicy.OFFER_CONFIRM_TIMEOUT_DAYS;

    /** 系统操作员ID（用于审计日志） */
    private static final Long SYSTEM_OPERATOR = 0L;

    private final ApplicationMapper applicationMapper;
    private final InterviewRecordMapper interviewRecordMapper;
    private final ApplicationService applicationService;

    @Scheduled(cron = "0 0 2 * * ?")
    public void scanTimeoutApplications() {
        log.info("开始扫描超时投递记录...");
        LocalDateTime now = LocalDateTime.now();

        // 1. 扫描 SUBMITTED 状态超时（15天未查看）
        LocalDateTime notViewedDeadline = now.minusDays(NOT_VIEWED_TIMEOUT_DAYS);
        List<Application> notViewed = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .eq(Application::getStatus, ApplicationStatus.SUBMITTED.name())
                .le(Application::getCreateTime, notViewedDeadline));
        for (Application app : notViewed) {
            try {
                processSingleTimeout(app, "SUBMITTED 未查看超时");
            } catch (Exception e) {
                log.error("超时处理失败: applicationId={}, status=SUBMITTED, error={}",
                        app.getId(), e.getMessage());
            }
        }

        // 2. 从首次企业查看起计 30 天。缺少查看记录的历史数据保留原状态。
        LocalDateTime viewedDeadline = now.minusDays(VIEWED_NO_INVITE_TIMEOUT_DAYS);
        List<Application> viewed = applicationMapper.selectViewedBefore(viewedDeadline);
        for (Application app : viewed) {
            try {
                processSingleTimeout(app, "VIEWED 未邀约超时");
            } catch (Exception e) {
                log.error("超时处理失败: applicationId={}, status=VIEWED, error={}",
                        app.getId(), e.getMessage());
            }
        }

        // 3. 扫描 INTERVIEWING 状态（复合状态，需检查面试记录）
        scanInterviewingTimeout(now);

        // 4. 扫描 OFFER_PENDING 状态超时（3天未确认）
        LocalDateTime offerDeadline = now.minusDays(OFFER_CONFIRM_TIMEOUT_DAYS);
        List<Application> offerPending = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .eq(Application::getStatus, ApplicationStatus.OFFER_PENDING.name())
                .le(Application::getUpdateTime, offerDeadline));
        for (Application app : offerPending) {
            try {
                app.setRejectReason(RejectReason.OFFER_CONFIRM_TIMEOUT.name());
                applicationService.processTimeout(app, SYSTEM_OPERATOR);
                log.info("Offer超时: applicationId={}", app.getId());
            } catch (Exception e) {
                log.error("Offer超时处理失败: applicationId={}, error={}",
                        app.getId(), e.getMessage());
            }
        }

        log.info("超时投递扫描完成。SUBMITTED={}, VIEWED={}, OFFER_PENDING={}",
                notViewed.size(), viewed.size(), offerPending.size());
    }

    private void scanInterviewingTimeout(LocalDateTime now) {
        List<Application> interviewing = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .eq(Application::getStatus, ApplicationStatus.INTERVIEWING.name()));
        for (Application app : interviewing) {
            try {
                processInterviewingTimeout(app, now);
            } catch (Exception e) {
                log.error("面试超时处理失败: applicationId={}, error={}",
                        app.getId(), e.getMessage());
            }
        }
    }

    private void processInterviewingTimeout(Application app, LocalDateTime now) {
        InterviewRecord latestRecord = interviewRecordMapper.selectOne(
                new LambdaQueryWrapper<InterviewRecord>()
                        .eq(InterviewRecord::getApplicationId, app.getId())
                        .orderByDesc(InterviewRecord::getRound)
                        .last("LIMIT 1"));
        if (latestRecord == null) {
            return;
        }

        String recordStatus = latestRecord.getStatus();
        if (InterviewStatus.PENDING_CONFIRM.name().equals(recordStatus)) {
            LocalDateTime confirmDeadline = now.minusDays(INTERVIEW_CONFIRM_TIMEOUT_DAYS);
            if (latestRecord.getInviteTime() != null
                    && latestRecord.getInviteTime().isBefore(confirmDeadline)) {
                app.setRejectReason(RejectReason.INTERVIEW_CONFIRM_TIMEOUT.name());
                applicationService.processTimeout(app, SYSTEM_OPERATOR);
                log.info("面试确认超时: applicationId={}, round={}",
                        app.getId(), latestRecord.getRound());
            }
        } else if (InterviewStatus.CONFIRMED.name().equals(recordStatus)) {
            LocalDateTime feedbackDeadline = now.minusDays(INTERVIEW_FEEDBACK_TIMEOUT_DAYS);
            if (latestRecord.getInterviewTime() != null
                    && latestRecord.getInterviewTime().isBefore(feedbackDeadline)) {
                app.setRejectReason(RejectReason.COMPANY_FEEDBACK_TIMEOUT.name());
                applicationService.processTimeout(app, SYSTEM_OPERATOR);
                log.info("企业反馈超时: applicationId={}, round={}",
                        app.getId(), latestRecord.getRound());
            }
        }
    }

    private void processSingleTimeout(Application app, String desc) {
        log.debug("{}: applicationId={}", desc, app.getId());
        applicationService.processTimeout(app, SYSTEM_OPERATOR);
    }
}
