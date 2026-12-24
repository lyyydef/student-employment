/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.employment.config.MybatisPlusConfig;
import com.employment.dto.ResumeRequest;
import com.employment.entity.*;
import com.employment.mapper.*;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataIntegrityViolationException;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;

/** 两种数据库复用同一组并发规则测试。 */
abstract class StageOneConcurrencySupport extends DatabaseServiceFixture {
    @Test void concurrentFirstCreatesHaveExactlyOneDefault() throws Exception {
        assertThat(race(8, i -> resumes.create(1L, request()))).containsOnlyNulls();
        assertThat(count("SELECT COUNT(*) FROM resume")).isEqualTo(8); oneDefault();
    }
    @Test void legacyEnsureCreatesOnlyOneResume() throws Exception {
        assertThat(race(8, i -> resumes.getMyResume(1L))).containsOnlyNulls();
        assertThat(count("SELECT COUNT(*) FROM resume")).isEqualTo(1); oneDefault();
    }
    @Test void concurrentDefaultSwitchesKeepExactlyOneDefault() throws Exception {
        long a=create(), b=create();
        assertThat(race(8, i -> resumes.setDefault(1L, i%2==0?a:b))).containsOnlyNulls(); oneDefault();
    }
    @Test void deleteDefaultAndSwitchToRemainingResumeAreAtomic() throws Exception {
        long a=create(), b=create();
        assertThat(race(2, i -> { if(i==0) resumes.delete(1L,a); else resumes.setDefault(1L,b); return null; })).containsOnlyNulls();
        oneDefault(); assertThat(resumes.getMyResume(1L).getId()).isEqualTo(b);
    }
    @Test void failedDefaultSwitchRestoresOriginalDefault() {
        long a=create(), b=create();
        doThrow(new IllegalStateException("injected write failure")).when(resumeMapper).updateById(any(Resume.class));
        assertThatThrownBy(() -> resumes.setDefault(1L,b)).isInstanceOf(IllegalStateException.class);
        oneDefault(); assertThat(jdbc.queryForObject("SELECT id FROM resume WHERE is_default=1",Long.class)).isEqualTo(a);
    }
    @Test void failedDeleteRestoresDeletedAttachmentsAndResume() {
        long a=create();
        jdbc.update("INSERT INTO resume_attachment (resume_id,file_name,file_path) VALUES (?,'test.pdf','test.pdf')",a);
        doThrow(new IllegalStateException("injected delete failure")).when(resumeMapper).deleteById(a);
        assertThatThrownBy(() -> resumes.delete(1L,a)).isInstanceOf(IllegalStateException.class);
        oneDefault(); assertThat(count("SELECT COUNT(*) FROM resume_attachment")).isEqualTo(1);
    }
    @Test void anotherStudentsWritesDoNotWaitForThisStudent() throws Exception {
        var held=new CountDownLatch(1); var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            try {
                var first=pool.submit(() -> new TransactionTemplate(tx).executeWithoutResult(status -> {
                    jdbc.queryForList("SELECT id FROM student WHERE id=1 FOR UPDATE"); held.countDown();
                    try { if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("release timeout"); }
                    catch(InterruptedException ex) { Thread.currentThread().interrupt(); throw new RuntimeException(ex); }
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                assertThat(pool.submit(() -> resumes.create(2L,request())).get(3,TimeUnit.SECONDS)).isNotNull();
                release.countDown(); first.get(5,TimeUnit.SECONDS);
            } finally { release.countDown(); }
        }
    }
    @Test void concurrentDifferentJobsRespectDailyQuota() throws Exception {
        create(); for(long job=1;job<=9;job++) applications.apply(1L,job);
        var results=race(8,i -> applications.apply(1L,10L+i));
        assertThat(results.stream().filter(Objects::isNull).count()).isEqualTo(1);
        assertThat(results.stream().filter(Objects::nonNull)).allSatisfy(e -> assertThat(e).isInstanceOf(com.employment.common.exception.BusinessException.class));
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(10);
        assertThat(count("SELECT COUNT(*) FROM application_status_log")).isEqualTo(10);
    }
    @Test void repeatedApplicationHasOneRowAndOneAuditEntry() throws Exception {
        create(); var results=race(8,i -> applications.apply(1L,1L));
        assertThat(results.stream().filter(Objects::isNull).count()).isEqualTo(1);
        assertThat(results.stream().filter(Objects::nonNull)).allSatisfy(e -> assertThat(e).isInstanceOf(com.employment.common.exception.BusinessException.class));
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_status_log")).isEqualTo(1);
    }
    @Test void databaseRejectsTwoDefaultsEvenWithoutServiceLocks() {
        create(); assertThatThrownBy(() -> jdbc.update("INSERT INTO resume (student_id,is_default) VALUES (1,1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test void databaseRejectsDuplicateActiveApplicationsButAllowsHistory() {
        long id=create(); applications.apply(1L,1L);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO application (student_id,job_id,resume_id,status) VALUES (1,1,?,'VIEWED')",id))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO application (student_id,job_id,resume_id,status) VALUES (1,1,?,'REJECTED'),(1,1,?,'WITHDRAWN')",id,id);
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(3);
    }
    @Test void databaseRejectsDuplicateInterviewRound() {
        jdbc.update("INSERT INTO interview_record (application_id,round) VALUES (1,1)");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO interview_record (application_id,round) VALUES (1,1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
