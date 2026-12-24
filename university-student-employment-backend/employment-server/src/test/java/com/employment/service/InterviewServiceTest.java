/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.AuditStatus;
import com.employment.common.enums.InterviewStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 面试服务测试（P2）
 * 覆盖：邀约、确认、反馈PASS/FAIL、多轮自动推进、终面通过发Offer
 */
@DisplayName("面试服务测试")
@ExtendWith(MockitoExtension.class)
class InterviewServiceTest {

    @Mock
    private InterviewRecordMapper interviewRecordMapper;
    @Mock
    private ApplicationMapper applicationMapper;
    @Mock
    private JobMapper jobMapper;
    @Mock
    private CompanyMapper companyMapper;
    @Mock
    private StudentMapper studentMapper;
    @Mock
    private NotificationOutboxService notificationOutbox;
    @Mock
    private ApplicationStatusLogService statusLogService;

    @InjectMocks
    private InterviewService interviewService;

    private Company company;
    private Student student;
    private Job job;
    private Application application;
    private InterviewRecord record;

    @BeforeEach
    void setUp() {
        company = new Company();
        company.setId(1L);
        company.setUserId(1L);

        student = new Student();
        student.setId(1L);
        student.setUserId(2L);

        job = new Job();
        job.setId(1L);
        job.setTitle("Java后端开发");
        job.setCompanyId(1L);
        job.setAuditStatus(AuditStatus.APPROVED.name());

        application = new Application();
        application.setId(1L);
        application.setStudentId(1L);
        application.setJobId(1L);
        application.setStatus(ApplicationStatus.VIEWED.name());
        application.setVersion(0);

        record = new InterviewRecord();
        record.setId(1L);
        record.setApplicationId(1L);
        record.setRound(1);
        record.setStatus(InterviewStatus.PENDING_CONFIRM.name());
        record.setVersion(0);

        lenient().when(companyMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(company);
        lenient().when(applicationMapper.selectById(1L)).thenReturn(application);
        lenient().when(jobMapper.selectById(1L)).thenReturn(job);
        lenient().when(jobMapper.lockHeadcount(1L)).thenReturn(null);
        lenient().when(studentMapper.selectById(1L)).thenReturn(student);
        lenient().when(interviewRecordMapper.selectById(1L)).thenReturn(record);
        lenient().when(interviewRecordMapper.insert(any(InterviewRecord.class))).thenReturn(1);
        lenient().when(interviewRecordMapper.updateById(any(InterviewRecord.class))).thenReturn(1);
        lenient().when(applicationMapper.updateById(any(Application.class))).thenReturn(1);
        lenient().when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);
    }

    @Nested
    @DisplayName("发起面试邀约")
    class Invite {

        @Test
        @DisplayName("VIEWED 状态发起初试邀约 → PENDING_CONFIRM")
        void inviteFirstRound() {
            when(interviewRecordMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);
            when(companyMapper.selectAuditStatusForUpdate(1L)).thenReturn(AuditStatus.APPROVED.name());

            InterviewInviteRequest req = new InterviewInviteRequest();
            req.setInterviewTime(LocalDateTime.now().plusDays(3));
            req.setLocation("会议室A");

            InterviewRecord result = interviewService.invite(1L, 1L, req);

            assertThat(result.getRound()).isEqualTo(1);
            assertThat(result.getStatus()).isEqualTo("PENDING_CONFIRM");
            assertThat(result.getLocation()).isEqualTo("会议室A");
            assertThat(application.getStatus()).isEqualTo("INTERVIEWING");
        }

        @Test
        @DisplayName("企业资料不存在 → BusinessException")
        void companyNotFound() {
            when(companyMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            assertThatThrownBy(() -> interviewService.invite(1L, 1L, new InterviewInviteRequest()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("企业资料不存在");
        }

        @Test
        @DisplayName("超过3轮 → BusinessException")
        void exceedMaxRound() {
            InterviewRecord last = new InterviewRecord();
            last.setRound(3);
            last.setStatus("PASSED");
            when(interviewRecordMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(last);

            assertThatThrownBy(() -> interviewService.invite(1L, 1L, new InterviewInviteRequest()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("最多三轮");
        }

        @Test
        @DisplayName("当前轮次未结束 → BusinessException")
        void currentRoundNotFinished() {
            InterviewRecord last = new InterviewRecord();
            last.setRound(1);
            last.setStatus("PENDING_CONFIRM");
            when(interviewRecordMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(last);

            assertThatThrownBy(() -> interviewService.invite(1L, 1L, new InterviewInviteRequest()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("尚未结束");
        }
    }

    @Nested
    @DisplayName("确认面试")
    class Confirm {
        @BeforeEach void interviewing() {
            application.setStatus(ApplicationStatus.INTERVIEWING.name());
        }

        @Test
        @DisplayName("PENDING_CONFIRM → CONFIRMED")
        void confirmSuccess() {
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);

            InterviewRecord result = interviewService.confirm(2L, 1L);

            assertThat(result.getStatus()).isEqualTo("CONFIRMED");
            assertThat(result.getConfirmTime()).isNotNull();
        }

        @Test
        @DisplayName("重复确认 → 幂等返回")
        void confirmIdempotent() {
            record.setStatus("CONFIRMED");
            when(interviewRecordMapper.selectById(1L)).thenReturn(record);
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);

            InterviewRecord result = interviewService.confirm(2L, 1L);

            assertThat(result.getStatus()).isEqualTo("CONFIRMED");
        }

        @Test
        @DisplayName("非PENDING_CONFIRM状态确认 → BusinessException")
        void confirmWrongStatus() {
            record.setStatus("PASSED");
            when(interviewRecordMapper.selectById(1L)).thenReturn(record);
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);

            assertThatThrownBy(() -> interviewService.confirm(2L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("不能确认");
        }
    }

    @Nested
    @DisplayName("面试反馈")
    class Feedback {
        @BeforeEach void interviewing() {
            application.setStatus(ApplicationStatus.INTERVIEWING.name());
        }

        @Test
        @DisplayName("FAIL → 投递状态 REJECTED（企业淘汰）")
        void feedbackFail() {
            record.setStatus("CONFIRMED");
            when(interviewRecordMapper.selectById(1L)).thenReturn(record);

            InterviewFeedbackRequest req = new InterviewFeedbackRequest();
            req.setResult("FAIL");
            req.setRejectionNote("项目经历暂未达到岗位要求");

            InterviewRecord result = interviewService.feedback(1L, 1L, req);

            assertThat(result.getStatus()).isEqualTo("FAILED");
            assertThat(application.getStatus()).isEqualTo("REJECTED");
            assertThat(application.getRejectReason()).isEqualTo("COMPANY_ELIMINATED");
            assertThat(result.getRejectionNote()).isEqualTo(req.getRejectionNote());
        }

        @Test
        @DisplayName("初试 PASS → 自动创建复试邀约")
        void firstRoundPassCreatesSecondRound() {
            record.setStatus("CONFIRMED");
            when(interviewRecordMapper.selectById(1L)).thenReturn(record);
            when(companyMapper.selectAuditStatusForUpdate(1L)).thenReturn(AuditStatus.APPROVED.name());

            InterviewFeedbackRequest req = new InterviewFeedbackRequest();
            req.setResult("PASS");
            req.setNextInterviewTime(LocalDateTime.now().plusDays(5));
            req.setNextLocation("会议室B");

            InterviewRecord result = interviewService.feedback(1L, 1L, req);

            assertThat(result.getStatus()).isEqualTo("PASSED");

            ArgumentCaptor<InterviewRecord> captor = ArgumentCaptor.forClass(InterviewRecord.class);
            verify(interviewRecordMapper).insert(captor.capture());
            InterviewRecord next = captor.getValue();
            assertThat(next.getRound()).isEqualTo(2);
            assertThat(next.getStatus()).isEqualTo("PENDING_CONFIRM");
        }

        @Test
        void finalOfferRequiresAnUnreservedPlace() {
            record.setRound(3);
            record.setStatus("CONFIRMED");
            when(interviewRecordMapper.selectById(1L)).thenReturn(record);
            when(jobMapper.lockHeadcount(job.getId())).thenReturn(1);
            when(jobMapper.lockedReservations(job.getId())).thenReturn(java.util.List.of(9L));
            InterviewFeedbackRequest request = new InterviewFeedbackRequest();
            request.setResult("PASS");
            assertThatThrownBy(() -> interviewService.feedback(1L, 1L, request))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("名额已满");
            assertThat(record.getStatus()).isEqualTo("CONFIRMED");
            assertThat(application.getStatus()).isEqualTo("INTERVIEWING");
        }

        @Test
        @DisplayName("终面 PASS → 投递 OFFER_PENDING")
        void finalRoundPass() {
            record.setRound(3);
            record.setStatus("CONFIRMED");
            when(interviewRecordMapper.selectById(1L)).thenReturn(record);

            InterviewFeedbackRequest req = new InterviewFeedbackRequest();
            req.setResult("PASS");

            InterviewRecord result = interviewService.feedback(1L, 1L, req);

            assertThat(result.getStatus()).isEqualTo("PASSED");
            assertThat(application.getStatus()).isEqualTo("OFFER_PENDING");
        }

        @Test
        @DisplayName("学生未确认 → BusinessException")
        void feedbackBeforeConfirm() {
            record.setStatus("PENDING_CONFIRM");
            when(interviewRecordMapper.selectById(1L)).thenReturn(record);

            assertThatThrownBy(() -> interviewService.feedback(1L, 1L, new InterviewFeedbackRequest()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("尚未确认");
        }
    }
}
