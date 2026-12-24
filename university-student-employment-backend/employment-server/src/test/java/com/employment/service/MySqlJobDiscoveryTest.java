/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.result.PageQuery;
import com.employment.dto.JobFilters;
import com.employment.common.exception.BusinessException;
import com.employment.config.StatisticsCacheEvictor;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.JobMapper;
import com.employment.vo.JobSuggestionVO;
import com.employment.vo.JobTagVO;
import com.employment.vo.JobVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlJobDiscoveryTest extends DatabaseServiceFixture {
    private JobService jobs;

    @Override boolean mysql() { return true; }

    @BeforeEach
    void catalogue() {
        jobs = new JobService(session.getMapper(JobMapper.class), session.getMapper(CompanyMapper.class),
                outbox, mock(StatisticsCacheEvictor.class));
        insert(101, "Java 后端工程师", "熟悉 SpringBoot、Java 和 MySQL", "计算机科学", "APPROVED");
        insert(102, "前端开发工程师", "熟悉 Vue3、JavaScript", "软件工程", "APPROVED");
        insert(103, "C++ 嵌入式开发", "懂 C++，如有 Git 经验更好", "计算机科学", "APPROVED");
        insert(104, "Java 保密职位", "Java", "计算机科学", "PENDING");
        insert(105, "Java 停止招聘", "Java", "计算机科学", "CLOSED");
        insert(106, "数据分析师", "处理参与比例 20% 和 A_B 编号", "不限", "APPROVED");
    }

    @Test
    void narrowsAcrossFieldsAndKeepsProgrammingLanguageBoundaries() {
        assertThat(search("Java", null, null)).containsExactly(101L);
        assertThat(search("JS 前端", null, null)).containsExactly(102L);
        assertThat(search("Spring Boot", null, null)).containsExactly(101L);
        assertThat(search("C++", null, "计算机科学")).containsExactly(103L);
        assertThat(search(null, "frontend", "软件工程")).containsExactly(102L);
        assertThat(search(null, "java", "软件工程")).isEmpty();
        assertThat(search("20%", null, null)).containsExactly(106L);
        assertThat(search("A_B", null, null)).containsExactly(106L);
        assertThat(search("%", null, null)).containsExactly(106L);
    }

    @Test
    void offersOnlyPublicResultsAndTagsThatReallyFilterThem() {
        var suggestions = jobs.suggestions("java");
        assertThat(suggestions).extracting(JobSuggestionVO::jobId).contains(101L).doesNotContain(102L, 104L, 105L);
        assertThat(suggestions).anyMatch(option -> "SKILL".equals(option.type()) && "java".equals(option.value()));
        assertThat(jobs.suggestions("计算机")).anyMatch(option -> "MAJOR".equals(option.type())
                && "计算机科学".equals(option.value()));
        assertThat(jobs.suggestions("  ")).isEmpty();

        PageQuery page = new PageQuery();
        JobVO result = jobs.pageApproved(page, "frontend", null).getList().getFirst();
        assertThat(result.getTags()).extracting(JobTagVO::value).contains("frontend", "vue", "javascript")
                .doesNotContain("java");
        assertThat(search(null, "vue", null)).containsExactly(102L);
    }

    @Test
    void filtersByPreferenceAndExcludesExpiredAndReservedPositions() {
        jdbc.update("UPDATE company SET industry='互联网' WHERE id=1");
        jdbc.update("UPDATE job SET city='上海市',job_type='实习',salary='8k-12k',headcount=1,deadline=CURRENT_DATE WHERE id=101");
        JobFilters filters = new JobFilters();
        filters.setMinSalary(8000);
        filters.setCity("上海");
        filters.setIndustry("互联网");
        filters.setJobType("实习");
        filters.setCompanyId(1L);
        PageQuery query = new PageQuery();
        assertThat(jobs.pageApproved(query, filters).getList()).singleElement()
                .extracting(JobVO::getRemainingSlots).isEqualTo(1);
        filters.setMinSalary(8001);
        assertThat(jobs.pageApproved(query, filters).getList()).isEmpty();
        jdbc.update("INSERT INTO application(job_id,student_id,resume_id,status) VALUES(101,1,1,'OFFER_PENDING')");
        assertThat(search("Java", null, null)).isEmpty();
        assertThatThrownBy(() -> applications.apply(1L, 101L)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("名额已满");
        jdbc.update("UPDATE application SET status='REJECTED' WHERE job_id=101");
        assertThat(search("Java", null, null)).containsExactly(101L);
        jdbc.update("UPDATE job SET deadline=DATE_SUB(CURRENT_DATE, INTERVAL 1 DAY) WHERE id=101");
        assertThat(search("Java", null, null)).isEmpty();
        assertThatThrownBy(() -> applications.apply(1L, 101L)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("截止日期");
    }

    private void insert(long id, String title, String requirement, String major, String state) {
        jdbc.update("INSERT INTO job (id,company_id,title,requirement,major,audit_status) VALUES (?,1,?,?,?,?)",
                id, title, requirement, major, state);
    }

    @Test
    void salarySortOrdersAllResultsBeforePaginationAndMovesUnknownAmountsLast() {
        addSalary(201, "9.5k-18k", "APPROVED");
        addSalary(202, "1.1万-1.8万/月", "APPROVED");
        addSalary(203, "9,500—10,800元/月", "APPROVED");
        addSalary(204, "13-18K", "APPROVED");
        addSalary(205, "150元/天", "APPROVED");
        addSalary(206, "面议", "APPROVED");
        addSalary(207, null, "APPROVED");
        addSalary(208, "88k-100k", "PENDING");

        var page = new PageQuery();
        page.setKeyword("薪资排序样例");
        page.setPageSize(3);
        page.setSortField("salary");
        page.setSortOrder("desc");
        var first = jobs.pageApproved(page);
        assertThat(first.getTotal()).isEqualTo(7);
        assertThat(first.getList()).extracting(JobVO::getId).containsExactly(204L, 202L, 201L);
        page.setPageNum(2);
        assertThat(jobs.pageApproved(page).getList()).extracting(JobVO::getId).containsExactly(203L, 205L, 206L);
        page.setPageNum(3);
        assertThat(jobs.pageApproved(page).getList()).extracting(JobVO::getId).containsExactly(207L);

        page.setPageNum(1);
        page.setSortOrder("asc");
        assertThat(jobs.pageApproved(page).getList()).extracting(JobVO::getId).containsExactly(201L, 203L, 202L);
        page.setPageNum(2);
        assertThat(jobs.pageApproved(page).getList()).extracting(JobVO::getId).containsExactly(204L, 205L, 206L);
    }

    private void addSalary(long id, String salary, String status) {
        jdbc.update("INSERT INTO job (id,company_id,title,salary,audit_status) VALUES (?,1,'薪资排序样例',?,?)",
                id, salary, status);
    }

    private java.util.List<Long> search(String keyword, String tag, String major) {
        PageQuery page = new PageQuery();
        page.setKeyword(keyword);
        return jobs.pageApproved(page, tag, major).getList().stream().map(JobVO::getId).toList();
    }
}
