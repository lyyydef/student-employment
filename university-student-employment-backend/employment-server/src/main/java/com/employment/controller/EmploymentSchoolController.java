/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.exception.BusinessException;
import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.NotificationOutboxService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class EmploymentSchoolController {
    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    private final NotificationOutboxService notices;

    public record NewTeacher(@NotBlank @Pattern(regexp="[a-zA-Z_][a-zA-Z0-9_]{2,19}") String username,
                             @NotBlank @Size(min=6,max=32) String password,
                             @NotBlank @Size(max=50) String name, @NotBlank @Size(max=50) String major) {}

    @GetMapping("/admin/teachers/majors")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<List<String>> majors() {
        return Result.ok(db.queryForList("SELECT DISTINCT TRIM(major) FROM student WHERE TRIM(major)<>'' ORDER BY 1",String.class));
    }

    @PostMapping("/admin/teachers")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public Result<Void> create(@Valid @RequestBody NewTeacher form) {
        try {
            db.update("INSERT INTO sys_user(username,password,role_key) VALUES(?,?,'TEACHER')",
                    form.username,encoder.encode(form.password));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409,"用户名已存在");
        }
        db.update("INSERT INTO teacher_scope(user_id,major,display_name) SELECT id,?,? FROM sys_user WHERE username=?",
                form.major.strip(),form.name.strip(),form.username);
        return Result.ok();
    }

    public record StudentRow(long studentId,String name,Integer year,Long id,String company,String title,
                             LocalDateTime joinedAt,String proof,LocalDateTime submittedAt,String reason,Integer revision) {}
    public record Roster(String teacher,String major,List<StudentRow> rows) {}

    @GetMapping("/teacher/roster")
    @PreAuthorize("hasRole('TEACHER')")
    public Result<Roster> roster(@AuthenticationPrincipal LoginUser user) {
        var scope = db.queryForMap("SELECT display_name,major FROM teacher_scope WHERE user_id=?",user.getUserId());
        var rows = db.query("""
                SELECT s.id,COALESCE(NULLIF(s.real_name,''),u.username),s.graduation_year,a.id,
                       COALESCE(o.employer,c.company_name),COALESCE(o.position_name,j.title),o.joined_at,
                       p.status,p.submitted_at,p.reason,p.revision
                FROM teacher_scope t JOIN student s ON CAST(TRIM(s.major) AS BINARY)=CAST(t.major AS BINARY) JOIN sys_user u ON u.id=s.user_id
                LEFT JOIN application a ON a.student_id=s.id AND a.status='HIRED'
                LEFT JOIN job j ON j.id=a.job_id LEFT JOIN company c ON c.id=j.company_id
                LEFT JOIN offer_letter o ON o.application_id=a.id LEFT JOIN employment_proof p ON p.application_id=a.id AND CAST(p.submitted_major AS BINARY)=CAST(t.major AS BINARY)
                WHERE t.user_id=? ORDER BY p.submitted_at DESC,s.id,a.id
                """,(rs,i) -> new StudentRow(rs.getLong(1),rs.getString(2),rs.getObject(3,Integer.class),
                rs.getObject(4,Long.class),rs.getString(5),rs.getString(6),rs.getObject(7,LocalDateTime.class),
                rs.getString(8),rs.getObject(9,LocalDateTime.class),rs.getString(10),rs.getObject(11,Integer.class)),user.getUserId());
        return Result.ok(new Roster((String)scope.get("display_name"),(String)scope.get("major"),rows));
    }

    @PostMapping("/students/me/proofs/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    @Transactional(rollbackFor=Exception.class)
    public Result<Void> submit(@AuthenticationPrincipal LoginUser user,@PathVariable long id,
                               @RequestParam MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize()>5242880) throw new BusinessException(400,"请选择不超过 5 MB 的 PDF");
        byte[] bytes=file.getBytes();
        if (bytes.length<5 || !new String(bytes,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"))
            throw new BusinessException(400,"请上传 PDF 文件");
        try (var pdf=PDDocument.load(bytes)) {
            if (pdf.isEncrypted() || pdf.getNumberOfPages()<1) throw new BusinessException(400,"请上传未加密的有效 PDF");
        } catch (IOException e) {
            throw new BusinessException(400,"无法读取 PDF，请检查文件是否损坏或加密");
        }
        var major=db.query("""
                SELECT TRIM(s.major) FROM application a JOIN student s ON s.id=a.student_id
                WHERE a.id=? AND a.status='HIRED' AND s.user_id=? AND TRIM(s.major)<>'' FOR UPDATE
                """,(rs,i)->rs.getString(1),id,user.getUserId()).stream().findFirst()
                .orElseThrow(()->new BusinessException(409,"请确认已接受录用并填写专业"));
        var teachers=db.queryForList("""
                SELECT t.user_id FROM teacher_scope t JOIN sys_user u ON u.id=t.user_id
                WHERE CAST(t.major AS BINARY)=CAST(? AS BINARY) AND u.status=1
                """,Long.class,major);
        if (teachers.isEmpty()) throw new BusinessException(409,"当前专业尚未分配指导老师，请联系管理员");
        var existing=db.queryForList("SELECT CASE WHEN CAST(submitted_major AS BINARY)=CAST(? AS BINARY) THEN status ELSE 'RETURNED' END FROM employment_proof WHERE application_id=? FOR UPDATE",String.class,major,id);
        if (existing.isEmpty()) {
            db.update("INSERT INTO employment_proof(application_id,submitted_major,document,status) VALUES(?,?,?,'PENDING')",id,major,bytes);
        } else if ("RETURNED".equals(existing.get(0))) {
            db.update("""
                    UPDATE employment_proof SET submitted_major=?,document=?,status='PENDING',revision=revision+1,
                    submitted_at=CURRENT_TIMESTAMP,reviewed_at=NULL,reviewer_id=NULL,reason=NULL WHERE application_id=?
                    """,major,bytes,id);
        } else throw new BusinessException(409,"证明已提交，退回后才能重新提交");
        teachers.forEach(t -> notices.enqueue(t,"收到新的就业证明，请前往就业工作台审核"));
        return Result.ok();
    }

    private static final String ACCESS = """
            FROM employment_proof p JOIN application a ON p.application_id=a.id
            JOIN student s ON s.id=a.student_id
            WHERE a.id=? AND a.status='HIRED' AND
            """;
    private static final String SCOPE = """
            EXISTS (SELECT 1 FROM teacher_scope t WHERE t.user_id=?
               AND CAST(t.major AS BINARY)=CAST(TRIM(s.major) AS BINARY)
               AND CAST(t.major AS BINARY)=CAST(p.submitted_major AS BINARY))
            """;

    @GetMapping("/proofs/{id}/download")
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public ResponseEntity<byte[]> file(@AuthenticationPrincipal LoginUser user,@PathVariable long id) {
        var bytes=db.query("SELECT p.document "+ACCESS+(user.isStudent()?"s.user_id=?":SCOPE),
                (rs,i)->rs.getBytes(1),id,user.getUserId()).stream().findFirst()
                .orElseThrow(()->new BusinessException(404,"证明不存在或无权查看"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=proof-"+id+".pdf").body(bytes);
    }

    public record Review(@NotNull Boolean approve,@Size(max=200) String reason,@NotNull @Positive Integer revision) {}

    @PutMapping("/teacher/proofs/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    @Transactional
    public Result<Void> review(@AuthenticationPrincipal LoginUser user,@PathVariable long id,@Valid @RequestBody Review input) {
        String reason=input.approve?null:input.reason;
        if (!input.approve && (reason==null || reason.isBlank())) throw new BusinessException(400,"请填写退回原因");
        var student=db.query("SELECT s.user_id "+ACCESS+SCOPE+" AND p.status='PENDING' AND p.revision=? FOR UPDATE",
                (rs,i)->rs.getLong(1),id,user.getUserId(),input.revision).stream().findFirst()
                .orElseThrow(()->new BusinessException(409,"无权审核或证明已更新，请刷新"));
        db.update("""
                UPDATE employment_proof SET status=?,reviewer_id=?,reviewed_at=CURRENT_TIMESTAMP,reason=?
                WHERE application_id=?
                """,input.approve?"APPROVED":"RETURNED",user.getUserId(),reason,id);
        notices.enqueue(student,input.approve?"就业证明审核通过":"就业证明已退回，请修改后重新提交。"+reason);
        return Result.ok();
    }
}
