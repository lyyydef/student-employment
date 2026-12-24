/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.mapper.JobMapper;
import com.employment.vo.JobVO;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StudentCareerService {
    private final JdbcTemplate db;
    private final JobMapper jobMapper;
    private final JobService jobs;

    public record Preference(@Size(max = 60) String positionName, @Size(max = 40) String city,
                             @Size(max = 50) String industry, @Pattern(regexp = "实习|全职|兼职|") String jobType,
                             @Min(0) @Max(1000000) Integer minSalary, LocalDate availableFrom) { }

    public Preference preference(long userId) {
        return db.query("SELECT * FROM student_job_preference WHERE user_id=?",
                (rs, index) -> new Preference(rs.getString("position_name"), rs.getString("city"),
                        rs.getString("industry"), rs.getString("job_type"), rs.getObject("min_salary", Integer.class),
                        rs.getObject("available_from", LocalDate.class)), userId).stream().findFirst()
                .orElse(new Preference("", "", "", "", null, null));
    }

    public void save(long userId, Preference preference) {
        db.update("""
                INSERT INTO student_job_preference(user_id,position_name,city,industry,job_type,min_salary,available_from)
                VALUES (?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE position_name=VALUES(position_name),
                city=VALUES(city), industry=VALUES(industry), job_type=VALUES(job_type),
                min_salary=VALUES(min_salary), available_from=VALUES(available_from)
                """, userId, preference.positionName(), preference.city(), preference.industry(),
                preference.jobType(), preference.minSalary(), preference.availableFrom());
    }

    public enum CollectionType { FAVORITES, HISTORY }
    private record Mark(long jobId, String title, String companyName, LocalDateTime markedAt, boolean saved) { }
    public record Entry(long jobId, String title, String companyName, LocalDateTime markedAt, boolean saved,
                        JobVO job) { }

    @Transactional(readOnly = true)
    public PageResult<Entry> list(long userId, CollectionType type, PageQuery page) {
        String column = type == CollectionType.FAVORITES ? "saved_at" : "viewed_at";
        String where = " FROM student_job_mark WHERE user_id=? AND " + column + " IS NOT NULL";
        Long total = db.queryForObject("SELECT COUNT(*)" + where, Long.class, userId);
        var marks = db.query("SELECT *" + where + " ORDER BY " + column + " DESC, job_id DESC LIMIT ? OFFSET ?",
                (rs, index) -> new Mark(rs.getLong("job_id"), rs.getString("title"),
                        rs.getString("company_name"), rs.getTimestamp(column).toLocalDateTime(),
                        rs.getTimestamp("saved_at") != null),
                userId, page.getPageSize(), (page.getPageNum() - 1) * page.getPageSize());
        if (marks.isEmpty()) return PageResult.of(List.of(), total, page.getPageNum(), page.getPageSize());

        // Only the title and company saved at the time of the visit survive withdrawal from public view.
        var available = jobs.toVOList(jobMapper.selectList(JobService.openJobs()
                .in(com.employment.entity.Job::getId, marks.stream().map(Mark::jobId).toList())))
                .stream().collect(Collectors.toMap(JobVO::getId, Function.identity()));
        var entries = marks.stream().map(mark -> new Entry(mark.jobId(), mark.title(), mark.companyName(),
                mark.markedAt(), mark.saved(), available.get(mark.jobId()))).toList();
        return PageResult.of(entries, total, page.getPageNum(), page.getPageSize());
    }

    @Transactional
    public boolean visit(long userId, long jobId) {
        JobVO job = jobs.detail(jobId, userId, "STUDENT", null);
        db.update("""
                INSERT INTO student_job_mark(user_id,job_id,title,company_name,viewed_at)
                VALUES(?,?,?,?,CURRENT_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE
                viewed_at=CURRENT_TIMESTAMP(6),title=VALUES(title),company_name=VALUES(company_name)
                """, userId, jobId, job.getTitle(), companyName(job));
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT saved_at IS NOT NULL FROM student_job_mark WHERE user_id=? AND job_id=?",
                Boolean.class, userId, jobId));
    }

    private static String companyName(JobVO job) {
        return job.getCompanyName() == null ? "未知企业" : job.getCompanyName();
    }

    public void favorite(long userId, long jobId) {
        JobVO job = jobs.detail(jobId, userId, "STUDENT", null);
        db.update("""
                INSERT INTO student_job_mark(user_id,job_id,title,company_name,saved_at)
                VALUES(?,?,?,?,CURRENT_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE
                saved_at=COALESCE(saved_at,CURRENT_TIMESTAMP(6)),title=VALUES(title),company_name=VALUES(company_name)
                """, userId, jobId, job.getTitle(), companyName(job));
    }

    @Transactional
    public void remove(long userId, long jobId, CollectionType type) {
        String column = type == CollectionType.FAVORITES ? "saved_at" : "viewed_at";
        db.update("UPDATE student_job_mark SET " + column + "=NULL WHERE user_id=? AND job_id=?", userId, jobId);
        db.update("DELETE FROM student_job_mark WHERE user_id=? AND job_id=? AND saved_at IS NULL AND viewed_at IS NULL",
                userId, jobId);
    }

    @Transactional
    public void clearHistory(long userId) {
        db.update("UPDATE student_job_mark SET viewed_at=NULL WHERE user_id=? AND viewed_at IS NOT NULL", userId);
        db.update("DELETE FROM student_job_mark WHERE user_id=? AND saved_at IS NULL AND viewed_at IS NULL", userId);
    }
}
