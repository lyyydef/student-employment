/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.CompanyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/company/talent")
@RequiredArgsConstructor
@PreAuthorize("hasRole('COMPANY')")
public class TalentController {
    private final JdbcTemplate db;
    private final CompanyService companies;
    public record Talent(long studentId, long applicationId, String name, String major, String jobTitle,
                         String tags, String note, LocalDateTime updatedAt) {}
    public record Notes(@Size(max=100) String tags, @Size(max=600) String note) {}

    @GetMapping
    public Result<PageResult<Talent>> list(@AuthenticationPrincipal LoginUser user, @Valid PageQuery query) {
        long companyId = companies.getByUserId(user.getUserId()).getId();
        String term = query.getKeyword() == null ? "" : query.getKeyword().strip();
        String from = """
                FROM company_talent t JOIN student s ON s.id=t.student_id
                JOIN application a ON a.id=t.application_id AND a.student_id=s.id
                JOIN job j ON j.id=a.job_id AND j.company_id=t.company_id
                WHERE t.company_id=? AND LOCATE(?,CONCAT_WS(' ',s.real_name,s.major,j.title,t.tags,t.note))>0
                """;
        long count = db.queryForObject("SELECT COUNT(*) " + from,Long.class,companyId,term);
        var rows = db.query("SELECT t.*,s.real_name,s.major,j.title " + from +
                " ORDER BY t.updated_at DESC,t.student_id DESC LIMIT ? OFFSET ?",
                (rs,i) -> new Talent(rs.getLong("student_id"), rs.getLong("application_id"),
                        rs.getString("real_name"),rs.getString("major"),rs.getString("title"),
                        rs.getString("tags"),rs.getString("note"),rs.getTimestamp("updated_at").toLocalDateTime()),
                companyId,term,query.getPageSize(),(query.getPageNum()-1)*query.getPageSize());
        return Result.ok(PageResult.of(rows,count,query.getPageNum(),query.getPageSize()));
    }

    @PostMapping("/applications/{id}")
    @Transactional
    public Result<Void> add(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        long companyId = companies.getByUserId(user.getUserId()).getId();
        var students = db.query("""
                SELECT a.student_id FROM application a JOIN job j ON j.id=a.job_id
                WHERE a.id=? AND j.company_id=? AND a.status<>'WITHDRAWN'
                """,(rs,i) -> rs.getLong(1),id,companyId);
        if (students.isEmpty()) throw new BusinessException(404,"没有可加入人才库的投递");
        db.update("""
                INSERT INTO company_talent(company_id,student_id,application_id,tags,note,updated_at)
                VALUES (?,?,?,'','',CURRENT_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE application_id=VALUES(application_id),updated_at=CURRENT_TIMESTAMP(6)
                """,companyId,students.getFirst(),id);
        return Result.ok();
    }

    @PutMapping("/{studentId}")
    public Result<Void> edit(@AuthenticationPrincipal LoginUser user,@PathVariable long studentId,
                             @Valid @RequestBody Notes notes) {
        long companyId = companies.getByUserId(user.getUserId()).getId();
        int count = db.update("""
                UPDATE company_talent SET tags=?,note=?,updated_at=CURRENT_TIMESTAMP(6)
                WHERE company_id=? AND student_id=?
                """,notes.tags()==null ? "" : notes.tags().strip(),notes.note()==null ? "" : notes.note().strip(),
                companyId,studentId);
        if (count == 0) throw new BusinessException(404,"人才记录不存在");
        return Result.ok();
    }

    @DeleteMapping("/{studentId}")
    public Result<Void> remove(@AuthenticationPrincipal LoginUser user,@PathVariable long studentId) {
        db.update("DELETE FROM company_talent WHERE company_id=? AND student_id=?",
                companies.getByUserId(user.getUserId()).getId(),studentId);
        return Result.ok();
    }
}
