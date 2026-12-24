/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.exception.BusinessException;
import com.employment.entity.ResumeVersion;
import com.employment.security.LoginUser;
import com.employment.vo.ResumeVersionVO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HiringChatService {
    private final JdbcTemplate db;
    private final JobService jobs;
    private final CompanyService companies;
    private final ResumeService resumes;
    private final ResumeHistoryService history;
    private final NotificationService notifications;
    private final ApplicationEventPublisher events;

    public record Conversation(long id, long jobId, String title, String contact, String lastMessage,
                               LocalDateTime updatedAt, long unread) {}
    public record Message(long id, boolean mine, String content, Long sharedJobId, boolean resume,
                          LocalDateTime sentAt, boolean read) {}
    public record Draft(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{12,64}") String clientId,
                        @Size(max = 1500) String content, Long resumeId, Long sharedJobId) {}
    private record Members(long student, long company) {
        long peer(long user) { return user == student ? company : student; }
    }
    private record Changed(long recipient) {}

    @TransactionalEventListener
    public void afterCommit(Changed event) {
        notifications.pushUnread(event.recipient(), "招聘沟通已更新");
    }

    @Transactional
    public long start(LoginUser user, Long jobId, Long applicationId) {
        long student;
        long company;
        if (applicationId != null) {
            var pair = db.query("""
                    SELECT a.job_id, s.user_id, c.user_id FROM application a
                    JOIN student s ON s.id=a.student_id JOIN job j ON j.id=a.job_id
                    JOIN company c ON c.id=j.company_id WHERE a.id=?
                    """, (rs, i) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3)}, applicationId)
                    .stream().findFirst().orElseThrow(() -> new BusinessException(404, "投递不存在"));
            jobId = pair[0];
            student = pair[1];
            company = pair[2];
            if ((user.isStudent() ? student : company) != user.getUserId()) {
                throw new BusinessException(403, "无权联系该投递的参与者");
            }
        } else {
            if (!user.isStudent() || jobId == null) throw new BusinessException(400, "请选择职位或投递记录");
            var job = jobs.detail(jobId, user.getUserId(), "STUDENT", null);
            if (!job.isCompanyPublished()) throw new BusinessException(400, "企业主页暂未开放");
            student = user.getUserId();
            company = companies.requireById(job.getCompanyId()).getUserId();
        }
        db.update("""
                INSERT INTO hiring_thread(job_id,student_user_id,company_user_id,updated_at)
                VALUES(?,?,?,CURRENT_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=id
                """,jobId,student,company);
        return db.queryForObject("""
                SELECT id FROM hiring_thread WHERE job_id=? AND student_user_id=? AND company_user_id=?
                """, Long.class, jobId, student, company);
    }

    public List<Conversation> conversations(long userId, Long selected) {
        return db.query("""
                SELECT t.id,t.job_id,j.title,IF(t.student_user_id=?,c.company_name,COALESCE(s.real_name,u.username)) AS contact,
                       m.content,t.updated_at,
                       (SELECT COUNT(*) FROM hiring_message n WHERE n.thread_id=t.id AND n.sender_id<>? AND n.read_at IS NULL) AS unread
                FROM hiring_thread t JOIN job j ON j.id=t.job_id
                JOIN company c ON c.user_id=t.company_user_id AND j.company_id=c.id
                JOIN sys_user u ON u.id=t.student_user_id LEFT JOIN student s ON s.user_id=u.id
                LEFT JOIN hiring_message m ON m.id=(SELECT MAX(id) FROM hiring_message WHERE thread_id=t.id)
                WHERE (t.student_user_id=? OR t.company_user_id=?) AND (m.id IS NOT NULL OR t.id=?)
                ORDER BY t.updated_at DESC,t.id DESC
                """,(rs,i) -> new Conversation(rs.getLong("id"),rs.getLong("job_id"),rs.getString("title"),
                rs.getString("contact"),rs.getString("content"),rs.getTimestamp("updated_at").toLocalDateTime(),
                rs.getLong("unread")), userId,userId,userId,userId,selected);
    }

    public long unread(long userId) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM hiring_message m JOIN hiring_thread t ON t.id=m.thread_id
                WHERE (t.student_user_id=? OR t.company_user_id=?) AND m.sender_id<>? AND m.read_at IS NULL
                """,Long.class,userId,userId,userId);
    }

    private Members members(long userId, long thread, boolean lock) {
        return db.query("""
                SELECT student_user_id,company_user_id FROM hiring_thread
                WHERE id=? AND (student_user_id=? OR company_user_id=?)
                """ + (lock ? " FOR UPDATE" : ""), (rs,i) -> new Members(rs.getLong(1),rs.getLong(2)),
                thread,userId,userId).stream().findFirst()
                .orElseThrow(() -> new BusinessException(404,"会话不存在"));
    }

    public List<Message> messages(long userId, long thread, Long before) {
        members(userId,thread,false);
        return db.query("""
                SELECT id,sender_id,content,shared_job_id,resume_version_id,sent_at,read_at
                FROM hiring_message WHERE thread_id=? AND id<? ORDER BY id DESC LIMIT 50
                """,(rs,i) -> new Message(rs.getLong("id"),rs.getLong("sender_id")==userId,
                rs.getString("content"),rs.getObject("shared_job_id",Long.class),
                rs.getObject("resume_version_id")!=null,rs.getTimestamp("sent_at").toLocalDateTime(),
                rs.getTimestamp("read_at")!=null),thread,before == null ? Long.MAX_VALUE : before);
    }

    @Transactional
    public void read(long userId, long thread, long through) {
        var participants = members(userId,thread,false);
        int count = db.update("""
                UPDATE hiring_message SET read_at=CURRENT_TIMESTAMP(6)
                WHERE thread_id=? AND id<=? AND sender_id<>? AND read_at IS NULL
                """,thread,through,userId);
        if (count > 0) {
            events.publishEvent(new Changed(participants.peer(userId)));
            events.publishEvent(new Changed(userId));
        }
    }

    @Transactional
    public void send(LoginUser user, long thread, Draft draft) {
        long sender = user.getUserId();
        var participants = members(sender,thread,true);
        if (db.queryForObject("SELECT COUNT(*) FROM hiring_message WHERE thread_id=? AND sender_id=? AND client_id=?",
                Long.class,thread,sender,draft.clientId()) > 0) return;
        if (draft.resumeId()!=null && draft.sharedJobId()!=null) throw new BusinessException(400,"一次只能发送一张卡片");
        String text = draft.content()==null ? "" : draft.content().strip();
        Long version = null;
        if (draft.resumeId()!=null) {
            if (participants.student()!=sender) throw new BusinessException(403,"仅学生可分享简历");
            var student = resumes.lockStudent(sender);
            var resume = resumes.requireOwned(student.getId(),draft.resumeId());
            version = history.append(resume.getId(),"CHAT_SHARE").getId();
            text = "简历 · " + resume.getTitle();
        } else if (draft.sharedJobId()!=null) {
            if (participants.company()!=sender) throw new BusinessException(403,"仅企业可发送职位邀请");
            var job = jobs.detail(draft.sharedJobId(),sender,"STUDENT",null);
            if (!job.isCompanyPublished() || !companies.getByUserId(sender).getId().equals(job.getCompanyId())) {
                throw new BusinessException(403,"只能邀请投递本企业在招职位");
            }
            text = "邀请你投递 · " + job.getTitle();
        }
        if (text.isBlank()) throw new BusinessException(400,"请输入消息内容");
        db.update("""
                INSERT INTO hiring_message(thread_id,sender_id,client_id,content,resume_version_id,shared_job_id,sent_at)
                VALUES(?,?,?,?,?,?,CURRENT_TIMESTAMP(6))
                """,thread,sender,draft.clientId(),text,version,draft.sharedJobId());
        db.update("UPDATE hiring_thread SET updated_at=CURRENT_TIMESTAMP(6) WHERE id=?",thread);
        events.publishEvent(new Changed(participants.peer(sender)));
    }

    public ResumeVersion sharedVersion(long userId, long messageId) {
        return db.query("""
                SELECT m.resume_version_id FROM hiring_message m JOIN hiring_thread t ON t.id=m.thread_id
                WHERE m.id=? AND m.resume_version_id IS NOT NULL AND (t.student_user_id=? OR t.company_user_id=?)
                """,(rs,i) -> rs.getLong(1),messageId,userId,userId).stream().findFirst()
                .map(history::requireById).orElseThrow(() -> new BusinessException(404,"该简历消息不可用"));
    }

    public ResumeVersionVO sharedResume(long userId,long messageId) {
        return history.toVO(sharedVersion(userId,messageId),"/api/v1/chat/messages/" + messageId + "/attachments/");
    }
}
