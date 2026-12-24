/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.constant.TimeoutPolicy;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.NotificationOutboxService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/offers")
@PreAuthorize("hasAnyRole('COMPANY','STUDENT')")
@RequiredArgsConstructor
public class OfferLetterController {
    private final JdbcTemplate db;
    private final NotificationOutboxService notices;
    private static final int DAYS = TimeoutPolicy.OFFER_CONFIRM_TIMEOUT_DAYS;
    private static final String FROM = " " + """
             FROM application a JOIN student s ON a.student_id=s.id JOIN sys_user u ON s.user_id=u.id
             JOIN job j ON j.id=a.job_id JOIN company c ON c.id=j.company_id
             LEFT JOIN offer_letter o ON o.application_id=a.id
             """;

    public record Letter(long id, String status, String candidate, String company, String title, String pay,
                         String workplace, LocalDate startsOn, String probation, String instructions,
                         LocalDateTime issuedAt, LocalDateTime deadline, LocalDateTime joinedAt,
                         String extension, String reason, String proof, String review) {}

    @GetMapping
    public Result<List<Letter>> list(@AuthenticationPrincipal LoginUser user) {
        String projection = user.isStudent() ? "p.status,p.reason" : "NULL,NULL";
        return Result.ok(db.query("""
                SELECT a.id,a.status,COALESCE(o.candidate,NULLIF(s.real_name,''),u.username),
                       COALESCE(o.employer,c.company_name),COALESCE(o.position_name,j.title),
                       COALESCE(o.pay,j.salary),COALESCE(o.workplace,j.address,j.city),
                       o.starts_on,o.probation,o.instructions,o.issued_at,a.update_time,o.joined_at,
                       o.extension_status,o.extension_reason,
                """ + projection + FROM + """
                LEFT JOIN employment_proof p ON p.application_id=a.id AND CAST(p.submitted_major AS BINARY)=CAST(TRIM(s.major) AS BINARY)
                WHERE a.status IN ('OFFER_PENDING','HIRED') AND
                """ + (user.isStudent() ? "s.user_id=?" : "c.user_id=?") + " ORDER BY a.update_time DESC,a.id DESC",
                (rs,n) -> new Letter(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),
                        rs.getString(5),rs.getString(6),rs.getString(7),rs.getObject(8,LocalDate.class),
                        rs.getString(9),rs.getString(10),rs.getObject(11,LocalDateTime.class),
                        rs.getObject(12,LocalDateTime.class).plusDays(DAYS),rs.getObject(13,LocalDateTime.class),
                        rs.getString(14),rs.getString(15),rs.getString(16),rs.getString(17)),user.getUserId()));
    }

    private record Item(long student, long company, String title, LocalDateTime updated, LocalDate startsOn) {}
    private Item lock(LoginUser user,long id,String status) {
        return db.query("SELECT s.user_id,c.user_id,j.title,a.update_time,o.starts_on" + FROM +
                " WHERE a.id=? AND a.status=? AND " + (user.isStudent() ? "s.user_id" : "c.user_id") + "=? FOR UPDATE",
                (rs,n) -> new Item(rs.getLong(1),rs.getLong(2),rs.getString(3),
                        rs.getObject(4,LocalDateTime.class),rs.getObject(5,LocalDate.class)),id,status,user.getUserId())
                .stream().findFirst().orElseThrow(() -> new BusinessException(409,"录用记录不可用，请刷新"));
    }

    public record Request(@NotBlank @Size(max=200) String reason) {}

    @PostMapping("/{id}/extension")
    @PreAuthorize("hasRole('STUDENT')")
    @Transactional
    public Result<Void> request(@AuthenticationPrincipal LoginUser user,@PathVariable long id,@Valid @RequestBody Request input) {
        var row = lock(user,id,"OFFER_PENDING");
        if (!row.updated.plusDays(DAYS).isAfter(LocalDateTime.now()) ||
                db.update("UPDATE offer_letter SET extension_status='PENDING',extension_reason=? WHERE application_id=? AND extension_status IS NULL",
                        input.reason.strip(),id)!=1) throw new BusinessException(409,"该通知书已过期或已申请过延期");
        notices.enqueue(row.company,"《"+row.title+"》有新的 Offer 延期申请，请在录用与入职中处理");
        return Result.ok();
    }

    @PutMapping("/{id}/extension")
    @PreAuthorize("hasRole('COMPANY')")
    @Transactional
    public Result<Void> decide(@AuthenticationPrincipal LoginUser user,@PathVariable long id,@RequestParam boolean approve) {
        var row = lock(user,id,"OFFER_PENDING");
        var now = LocalDateTime.now();
        if (!row.updated.plusDays(DAYS).isAfter(now) ||
                db.update("UPDATE offer_letter SET extension_status=? WHERE application_id=? AND extension_status='PENDING'",
                        approve?"APPROVED":"DENIED",id)!=1) throw new BusinessException(409,"申请已失效或已处理");
        // The existing timeout scan, student confirmation and calendar all use this same clock.
        if (approve) db.update("UPDATE application SET update_time=?,version=version+1 WHERE id=?",now,id);
        notices.enqueue(row.student,"《"+row.title+"》延期申请"+(approve?"已通过，从现在起 "+DAYS+" 天内请确认 Offer":"未通过，原确认期限不变"));
        return Result.ok();
    }

    @PutMapping("/{id}/join")
    @PreAuthorize("hasRole('COMPANY')")
    @Transactional
    public Result<Void> join(@AuthenticationPrincipal LoginUser user,@PathVariable long id) {
        var row = lock(user,id,"HIRED");
        if (row.startsOn!=null && row.startsOn.isAfter(LocalDate.now())) throw new BusinessException(409,"尚未到入职日期");
        if (row.startsOn==null) {
            if (db.update("""
                    INSERT INTO offer_letter(application_id,candidate,employer,position_name,pay,workplace,probation,joined_at)
                    SELECT a.id,COALESCE(NULLIF(s.real_name,''),u.username),c.company_name,j.title,
                           COALESCE(j.salary,'待沟通'),COALESCE(j.address,j.city,'待沟通'),'待沟通',CURRENT_TIMESTAMP
                    """ + FROM + " WHERE a.id=? AND o.application_id IS NULL",id)!=1)
                throw new BusinessException(409,"该学生已确认入职");
        } else if (db.update("UPDATE offer_letter SET joined_at=CURRENT_TIMESTAMP WHERE application_id=? AND joined_at IS NULL",id)!=1)
            throw new BusinessException(409,"该学生已确认入职");
        notices.enqueue(row.student,"《"+row.title+"》已由企业确认入职，可在录用与入职中提交就业证明");
        return Result.ok();
    }
}
