/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.entity.*;
import com.employment.mapper.*;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** 使用真实 SQL、独立连接和事务代理验证并发，测试数据只存在于 H2 内存中。 */
class ApplicationConcurrencyTest {
    private ApplicationService service;
    private ApplicationStatusLogService logs;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        var dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE student (id BIGINT PRIMARY KEY, user_id BIGINT UNIQUE, real_name VARCHAR(50), "
                + "major VARCHAR(100), graduation_year INT, education VARCHAR(50))");
        jdbc.execute("CREATE TABLE application (id BIGINT AUTO_INCREMENT PRIMARY KEY, job_id BIGINT, "
                + "student_id BIGINT, resume_id BIGINT, status VARCHAR(30), reject_reason VARCHAR(100), "
                + "version INT DEFAULT 0, create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO student (id, user_id) VALUES (1, 1), (2, 2)");

        var config = new MybatisConfiguration();
        config.addMapper(StudentMapper.class);
        config.addMapper(ApplicationMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setConfiguration(config);
        SqlSessionFactory sessionFactory = factory.getObject();
        var session = new SqlSessionTemplate(sessionFactory);
        var jobs = mock(JobMapper.class);
        when(jobs.selectOne(any())).thenAnswer(invocation -> {
            Job job = new Job();
            job.setAuditStatus("APPROVED");
            job.setCompanyId(1L);
            return job;
        });
        var resumes = mock(ResumeService.class);
        when(resumes.getDefault(any())).thenAnswer(invocation -> {
            Resume resume = new Resume();
            resume.setId(1L);
            return resume;
        });
        logs = mock(ApplicationStatusLogService.class);
        var target = new ApplicationService(session.getMapper(ApplicationMapper.class), jobs,
                session.getMapper(StudentMapper.class), resumes, mock(CompanyMapper.class), logs,
                mock(NotificationOutboxService.class), mock(ApplicationSnapshotService.class));
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(dataSource),
                new AnnotationTransactionAttributeSource()));
        service = (ApplicationService) proxy.getProxy();
    }

    @Test
    void concurrentDifferentJobsCannotExceedDailyLimit() throws Exception {
        for (int i = 0; i < 9; i++) {
            jdbc.update("INSERT INTO application (student_id, job_id, status) VALUES (1, ?, 'SUBMITTED')", 100 + i);
        }
        runCompetingApplications(11L, 12L, ResultCode.DAILY_LIMIT_EXCEEDED, "每日投递限额已满（10 个）");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application WHERE student_id = 1", Integer.class))
                .isEqualTo(10);
    }

    @Test
    void concurrentSameJobCannotCreateDuplicateApplication() throws Exception {
        runCompetingApplications(11L, 11L, ResultCode.ILLEGAL_STATE, "该职位已有进行中或已录用的投递，不可重复投递");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application", Integer.class)).isEqualTo(1);
    }

    private void runCompetingApplications(Long firstJob, Long secondJob, int expectedCode, String expectedMessage) throws Exception {
        var inserted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(invocation -> {
            inserted.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("test synchronization timed out");
            return null;
        }).when(logs).log(anyLong(), any(), any(), any(), any(), any());

        try (var workers = Executors.newFixedThreadPool(2)) {
            try {
                Future<Application> first = workers.submit(() -> service.apply(1L, firstJob));
                assertThat(inserted.await(5, TimeUnit.SECONDS)).isTrue();
                var started = new CountDownLatch(1);
                Future<Application> second = workers.submit(() -> {
                    started.countDown();
                    return service.apply(1L, secondJob);
                });
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> second.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                release.countDown();
                assertThat(first.get(5, TimeUnit.SECONDS).getStatus()).isEqualTo("SUBMITTED");
                assertThatThrownBy(() -> second.get(5, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(BusinessException.class)
                        .hasRootCauseMessage(expectedMessage)
                        .satisfies(error -> assertThat(((BusinessException) error.getCause()).getCode()).isEqualTo(expectedCode));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void rolledBackApplicationDoesNotConsumeQuota() {
        doThrow(new IllegalStateException("log write failed"))
                .when(logs).log(anyLong(), any(), any(), any(), any(), any());
        assertThatThrownBy(() -> service.apply(1L, 11L)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application", Integer.class)).isZero();
        reset(logs);
        assertThat(service.apply(1L, 11L).getStatus()).isEqualTo("SUBMITTED");
    }
}
