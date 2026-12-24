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

/** 两种数据库运行同一组业务测试；MySQL 使用生产 schema.sql 和真实 Mapper。 */
abstract class DatabaseServiceFixture {
    JdbcTemplate jdbc;
    JdbcTemplate admin;
    String database;
    DataSourceTransactionManager tx;
    ResumeService resumes;
    ResumeMapper resumeMapper;
    ApplicationService applications;
    StudentMapper students;
    NotificationOutboxService outbox;
    ResumeHistoryService history;
    ApplicationSnapshotService snapshots;
    ResumeVersionMapper versions;
    ResumeAttachmentMapper attachments;
    FileService files;
    org.mybatis.spring.SqlSessionTemplate session;
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path uploadDir;
    abstract boolean mysql();

    @BeforeEach void setup() throws Exception {
        DriverManagerDataSource ds;
        database = "stage1_test_" + UUID.randomUUID().toString().replace("-", "");
        if (mysql()) {
            String server = System.getenv().getOrDefault("TEST_MYSQL_SERVER", "jdbc:mysql://127.0.0.1:3306/");
            if (!server.matches("jdbc:mysql://[a-zA-Z0-9.:-]+/"))
                throw new IllegalArgumentException("TEST_MYSQL_SERVER must be a server URL without a database or parameters");
            String password = Objects.requireNonNull(System.getenv("TEST_MYSQL_PASSWORD"), "TEST_MYSQL_PASSWORD is required");
            String username = System.getenv().getOrDefault("TEST_MYSQL_USER", "root");
            admin = new JdbcTemplate(new DriverManagerDataSource(server, username, password));
            admin.execute("CREATE DATABASE " + database + " CHARACTER SET utf8mb4");
            ds = new DriverManagerDataSource(server + database + "?serverTimezone=Asia/Shanghai", username, password);
        } else {
            ds = new DriverManagerDataSource("jdbc:h2:mem:" + database + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000", "sa", "");
        }
        jdbc = new JdbcTemplate(ds);
        tx = new DataSourceTransactionManager(ds);
        // MySQL 默认 RR。H2 使用默认隔离级别作为快速反馈，不能替代 MySQL 结果。
        String schema = new ClassPathResource("schema.sql").getContentAsString(StandardCharsets.UTF_8);
        if (!mysql()) schema = schema.replaceAll("(?m)^--.*$", "")
                .replaceAll("COMMENT\\s*=?\\s*'[^']*'", "")
                .replaceAll("ENGINE\\s*=\\s*InnoDB DEFAULT CHARSET\\s*=\\s*utf8mb4", "")
                .replace(" STORED", "");
        new ResourceDatabasePopulator(new ByteArrayResource(schema.getBytes(StandardCharsets.UTF_8))).execute(ds);
        var config = new MybatisConfiguration();
        for (Class<?> mapper : List.of(ResumeMapper.class, StudentMapper.class, ResumeAttachmentMapper.class,
                ApplicationMapper.class, JobMapper.class, CompanyMapper.class, ApplicationStatusLogMapper.class, ResumeVersionMapper.class, ApplicationSnapshotMapper.class, NotificationOutboxMapper.class, NotificationMapper.class,
                JwtRevocationMapper.class)) config.addMapper(mapper);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(ds);
        factory.setConfiguration(config);
        factory.setPlugins(new MybatisPlusConfig().mybatisPlusInterceptor());
        session = new SqlSessionTemplate(factory.getObject());
        outbox = proxy(new NotificationOutboxService(session.getMapper(NotificationOutboxMapper.class),
                session.getMapper(NotificationMapper.class)));
        students = session.getMapper(StudentMapper.class);
        resumeMapper = mock(ResumeMapper.class, delegatesTo(session.getMapper(ResumeMapper.class)));
        attachments = session.getMapper(ResumeAttachmentMapper.class);
        versions = mock(ResumeVersionMapper.class, delegatesTo(session.getMapper(ResumeVersionMapper.class)));
        history = proxy(new ResumeHistoryService(versions, resumeMapper, attachments, students, new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()));
        resumes = proxy(new ResumeService(resumeMapper, attachments, students, history));
        snapshots = proxy(new ApplicationSnapshotService(session.getMapper(ApplicationSnapshotMapper.class), versions,
                session.getMapper(ApplicationMapper.class), students, session.getMapper(CompanyMapper.class), session.getMapper(JobMapper.class), history));
        var fileTarget = new FileService(resumes, history, resumeMapper, attachments, students);
        org.springframework.test.util.ReflectionTestUtils.setField(fileTarget, "uploadDir", uploadDir.toString());
        files = proxy(fileTarget);
        applications = proxy(new ApplicationService(session.getMapper(ApplicationMapper.class), session.getMapper(JobMapper.class),
                students, resumes, session.getMapper(CompanyMapper.class),
                new ApplicationStatusLogService(session.getMapper(ApplicationStatusLogMapper.class)), outbox, snapshots));
        jdbc.update("INSERT INTO student (id, user_id) VALUES (1,1),(2,2)");
        jdbc.update("INSERT INTO company (id,user_id,company_name,audit_status) VALUES (1,3,'test','APPROVED')");
        for (int i=1; i<=20; i++) jdbc.update("INSERT INTO job (id,company_id,title,audit_status) VALUES (?,1,'test','APPROVED')", i);
    }

    @AfterEach void cleanup() {
        if (mysql() && admin != null && database.matches("stage1_test_[a-f0-9]{32}")) admin.execute("DROP DATABASE " + database);
        else if (jdbc != null && !mysql()) jdbc.execute("SHUTDOWN");
    }

    @SuppressWarnings("unchecked") <T> T proxy(T target) {
        var advice = new TransactionInterceptor();
        advice.setTransactionManager(tx);
        advice.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(advice);
        return (T) proxy.getProxy();
    }

    ResumeRequest request() {
        var request = new ResumeRequest(); request.setTitle("test"); request.setEducationJson("[]"); return request;
    }
    long create() { return resumes.create(1L, request()).getId(); }
    int count(String sql) { return jdbc.queryForObject(sql, Integer.class); }
    void oneDefault() { assertThat(count("SELECT COUNT(*) FROM resume WHERE student_id=1 AND is_default=1")).isEqualTo(1); }

    List<Throwable> race(int n, IntFunction<?> action) throws Exception {
        var ready = new CountDownLatch(n); var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Throwable>> futures = new ArrayList<>();
            for (int i=0;i<n;i++) { final int index=i; futures.add(pool.submit(() -> {
                ready.countDown();
                if (!start.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("start timeout");
                try { action.apply(index); return null; } catch (Throwable error) { return error; }
            })); }
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue(); start.countDown();
            List<Throwable> results = new ArrayList<>();
            for (var future : futures) results.add(future.get(20,TimeUnit.SECONDS));
            return results;
        } finally { start.countDown(); pool.shutdownNow(); assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue(); }
    }

}
