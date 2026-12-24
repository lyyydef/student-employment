/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.config.StatisticsCacheEvictor;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.JobMapper;
import com.employment.service.match.MajorMatchStrategy;
import com.employment.service.match.MatchService;
import com.employment.service.match.SkillMatchStrategy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlMatchQueryTest extends DatabaseServiceFixture {
    @Override boolean mysql() { return true; }

    @Test void matchingOneHundredJobsUsesTheSameFourQueriesWithOrWithoutAResume() {
        for (int id = 21; id <= 100; id++) {
            jdbc.update("INSERT INTO job(id,company_id,title,audit_status) VALUES (?,1,'match','APPROVED')", id);
        }
        var jobService = new JobService(session.getMapper(JobMapper.class), session.getMapper(CompanyMapper.class),
                outbox, mock(StatisticsCacheEvictor.class));
        var matcher = proxy(new MatchService(List.of(new MajorMatchStrategy(), new SkillMatchStrategy()),
                resumes, jobService, new ObjectMapper()));
        var counts = new SelectCounter();
        session.getSqlSessionFactory().getConfiguration().addInterceptor(counts);

        assertThat(matcher.matchApproved(1L)).hasSize(100);
        assertThat(counts.selects).isEqualTo(4);

        jdbc.update("""
                INSERT INTO resume (id,student_id,title,is_default,education_json,project_json,skill_json)
                VALUES (1,1,'测试简历',1,'[]','[]','["Java"]')
                """);
        jdbc.update("UPDATE job SET requirement='Java' WHERE id=2");
        counts.selects = 0;
        assertThat(matcher.matchApproved(1L)).hasSize(100)
                .first().extracting(MatchService.JobMatch::skillDetail).isEqualTo("15/60");
        assertThat(counts.selects).isEqualTo(4);
    }

    @Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
    static final class SelectCounter implements Interceptor {
        int selects;

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            var statement = (StatementHandler) invocation.getTarget();
            String sql = statement.getBoundSql().getSql().stripLeading();
            if (sql.regionMatches(true, 0, "SELECT", 0, "SELECT".length())) selects++;
            return invocation.proceed();
        }
    }
}
