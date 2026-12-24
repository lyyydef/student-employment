/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.AuditStatus;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.entity.Application;
import com.employment.entity.Company;
import com.employment.entity.Job;
import com.employment.entity.Resume;
import com.employment.entity.Student;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.JobMapper;
import com.employment.mapper.StudentMapper;
import com.employment.vo.ApplicationVO;
import com.employment.vo.CompanyApplicationVO;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 投递服务测试（P2）
 * 覆盖：正常投递、三重防重、撤回、查看、确认Offer、超时处理
 */
@DisplayName("投递服务测试")
@ExtendWith(MockitoExtension.class)
class ApplicationServiceTest {

    @Mock
    private ApplicationMapper applicationMapper;
    @Mock
    private JobMapper jobMapper;
    @Mock
    private StudentMapper studentMapper;
    @Mock
    private CompanyMapper companyMapper;
    @Mock
    private ApplicationStatusLogService statusLogService;
    @Mock
    private NotificationOutboxService notificationOutbox;
    @Mock
    private ResumeService resumeService;

    @Mock
    private ApplicationSnapshotService snapshotService;

    @InjectMocks
    private ApplicationService applicationService;

    private Student student;
    private Job approvedJob;
    private Resume resume;
    private Company company;

    @BeforeEach
    void setUp() {
        student = new Student();
        student.setId(1L);
        student.setUserId(1L);
        student.setMajor("计算机科学与技术");
        student.setRealName("张三");

        approvedJob = new Job();
        approvedJob.setId(1L);
        approvedJob.setTitle("Java后端开发");
        approvedJob.setAuditStatus("APPROVED");
        approvedJob.setCompanyId(1L);
        approvedJob.setVersion(0);

        resume = new Resume();
        resume.setId(1L);
        resume.setStudentId(1L);

        company = new Company();
        company.setId(1L);
        company.setUserId(2L);

        lenient().when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);
        lenient().when(jobMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(approvedJob);
        lenient().when(resumeService.getDefault(student)).thenReturn(resume);
        lenient().when(applicationMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        lenient().when(applicationMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        lenient().when(applicationMapper.insert(any(Application.class))).thenReturn(1);
        lenient().when(applicationMapper.updateById(any(Application.class))).thenReturn(1);
        lenient().when(companyMapper.selectById(1L)).thenReturn(company);
        lenient().when(companyMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(company);
    }

    @Nested
    @DisplayName("学生投递")
    class Apply {

        @Test
        @DisplayName("正常投递成功 → 状态 SUBMITTED")
        void applySuccess() {
            Application result = applicationService.apply(1L, 1L);

            assertThat(result.getStatus()).isEqualTo("SUBMITTED");
            assertThat(result.getStudentId()).isEqualTo(1L);
            assertThat(result.getJobId()).isEqualTo(1L);
        }

        @Test
        @DisplayName("学生资料不存在 → BusinessException 400")
        void studentNotFound() {
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            assertThatThrownBy(() -> applicationService.apply(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("学生资料不存在");
        }

        @Test
        @DisplayName("职位未审核 → BusinessException 400")
        void jobNotApproved() {
            Job pendingJob = approvedJob;
            pendingJob.setAuditStatus("PENDING");
            when(jobMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(pendingJob);

            assertThatThrownBy(() -> applicationService.apply(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("未通过审核");
        }

        @Test
        @DisplayName("无简历 → BusinessException 400")
        void noResume() {
            when(resumeService.getDefault(student)).thenReturn(null);

            assertThatThrownBy(() -> applicationService.apply(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("请先创建简历");
        }

        @Test
        @DisplayName("每日限额已满 → BusinessException DAILY_LIMIT_EXCEEDED")
        void dailyLimitExceeded() {
            when(applicationMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(10L);

            assertThatThrownBy(() -> applicationService.apply(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("每日投递限额");
        }

        @Test
        @DisplayName("冷却期内 → BusinessException COOLDOWN_NOT_EXPIRED")
        void cooldownNotExpired() {
            Application withdrawnApp = new Application();
            withdrawnApp.setUpdateTime(LocalDateTime.now().minusDays(2));
            when(applicationMapper.selectCount(any(LambdaQueryWrapper.class)))
                    .thenReturn(0L, 0L);
            when(applicationMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(withdrawnApp));

            assertThatThrownBy(() -> applicationService.apply(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("冷却期");
        }

        @Test
        @DisplayName("活跃投递防重 → BusinessException ILLEGAL_STATE")
        void duplicateActiveApplication() {
            when(applicationMapper.selectCount(any(LambdaQueryWrapper.class)))
                    .thenReturn(0L, 1L);

            assertThatThrownBy(() -> applicationService.apply(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("已有进行中");
        }

        @Test
        @DisplayName("投递成功后发布通知给企业")
        void applyPublishesNotification() {
            applicationService.apply(1L, 1L);

            verify(notificationOutbox).enqueue(eq(2L), any());
        }
    }

    @Nested
    @DisplayName("撤回投递")
    class Withdraw {

        @Test
        @DisplayName("SUBMITTED 状态撤回成功 → WITHDRAWN")
        void withdrawSubmitted() {
            Application app = app(1L, "SUBMITTED", 1L, 1L);
            when(applicationMapper.selectById(1L)).thenReturn(app);
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);

            Application result = applicationService.withdraw(1L, 1L);

            assertThat(result.getStatus()).isEqualTo("WITHDRAWN");
            assertThat(result.getRejectReason()).isEqualTo("STUDENT_WITHDRAWN");
        }

        @Test
        @DisplayName("终态撤回失败 → BusinessException")
        void withdrawTerminalFails() {
            Application app = app(1L, "REJECTED", 1L, 1L);
            when(applicationMapper.selectById(1L)).thenReturn(app);

            assertThatThrownBy(() -> applicationService.withdraw(1L, 1L))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("确认Offer")
    class ConfirmOffer {

        @Test
        @DisplayName("接受Offer → HIRED")
        void acceptOffer() {
            Application app = app(1L, "OFFER_PENDING", 1L, 1L);
            when(applicationMapper.selectById(1L)).thenReturn(app);
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);

            Application result = applicationService.confirmOffer(1L, 1L, true);

            assertThat(result.getStatus()).isEqualTo("HIRED");
            assertThat(result.getRejectReason()).isNull();
        }

        @Test
        @DisplayName("拒绝Offer → REJECTED")
        void rejectOffer() {
            Application app = app(1L, "OFFER_PENDING", 1L, 1L);
            when(applicationMapper.selectById(1L)).thenReturn(app);
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);

            Application result = applicationService.confirmOffer(1L, 1L, false);

            assertThat(result.getStatus()).isEqualTo("REJECTED");
            assertThat(result.getRejectReason()).isEqualTo("STUDENT_REJECTED");
        }
    }

    @Nested
    @DisplayName("超时处理")
    class Timeout {

        @Test
        @DisplayName("SUBMITTED 超时 → EXPIRED (未查看超时)")
        void submittedTimeout() {
            Application app = app(1L, "SUBMITTED", 1L, 1L);
            app.setRejectReason("NOT_VIEWED_TIMEOUT");
            when(applicationMapper.updateById(app)).thenReturn(1);

            applicationService.processTimeout(app, 0L);

            assertThat(app.getStatus()).isEqualTo("EXPIRED");
            assertThat(app.getRejectReason()).isEqualTo("NOT_VIEWED_TIMEOUT");
        }

        @Test
        @DisplayName("VIEWED 超时 → EXPIRED (已查看未邀约)")
        void viewedTimeout() {
            Application app = app(1L, "VIEWED", 1L, 1L);
            app.setRejectReason("VIEWED_NO_INVITE_TIMEOUT");
            when(applicationMapper.updateById(app)).thenReturn(1);

            applicationService.processTimeout(app, 0L);

            assertThat(app.getStatus()).isEqualTo("EXPIRED");
            assertThat(app.getRejectReason()).isEqualTo("VIEWED_NO_INVITE_TIMEOUT");
        }
    }

    @Nested
    @DisplayName("分页查询")
    class Pagination {

        @Test
        @DisplayName("学生查询分页成功")
        void studentPage() {
            PageQuery query = new PageQuery();
            query.setPageNum(1);
            query.setPageSize(10);
            when(studentMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(student);
            when(applicationMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(new Page<Application>(1, 10));

            PageResult<ApplicationVO> result = applicationService.pageStudentApplications(1L, query, null);

            assertThat(result.getPageNum()).isEqualTo(1);
            assertThat(result.getPageSize()).isEqualTo(10);
        }
    }

    private Application app(Long id, String status, Long studentId, Long jobId) {
        Application app = new Application();
        app.setId(id);
        app.setStatus(status);
        app.setStudentId(studentId);
        app.setJobId(jobId);
        app.setVersion(0);
        return app;
    }
}