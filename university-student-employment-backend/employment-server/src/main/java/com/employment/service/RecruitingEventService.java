/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageResult;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class RecruitingEventService {
    private static final ZoneId CAMPUS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int REMINDER_MINUTES = 30;
    private static final int CHECK_IN_HOURS_AFTER = 2;
    private static final String OPEN_JOB = """
            AND (j.deadline IS NULL OR j.deadline >= CURRENT_DATE)
            AND (j.headcount IS NULL OR j.headcount > (SELECT COUNT(*) FROM application a
                WHERE a.job_id=j.id AND a.status IN ('HIRED','OFFER_PENDING')))
            """;
    private static final String EVENT_SELECT = """
            SELECT e.id, e.title, e.event_type, e.starts_at, e.location, e.description,
                   e.audit_status, e.reject_reason, c.company_name, j.id AS job_id, j.title AS job_title
            FROM recruiting_event e JOIN company c ON c.id = e.company_id
            LEFT JOIN job j ON j.id = e.job_id AND j.company_id = e.company_id AND j.audit_status = 'APPROVED'
            """ + OPEN_JOB;
    private static final String PUBLIC_EVENT = "e.audit_status = 'APPROVED' AND c.audit_status = 'APPROVED'";
    private static final RowMapper<Event> EVENT_MAPPER = (row, index) -> new Event(
            row.getLong("id"), row.getString("title"), Kind.valueOf(row.getString("event_type")),
            row.getObject("starts_at", LocalDateTime.class), row.getString("location"),
            row.getString("description"), row.getString("company_name"), row.getObject("job_id", Long.class),
            row.getString("job_title"), row.getString("audit_status"), row.getString("reject_reason"));

    private final JdbcTemplate jdbc;
    private final NotificationOutboxService outbox;

    public List<CalendarEvent> calendarMonth(int year, int month) {
        if (year < 1000 || year > 9998 || month < 1 || month > 12) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请选择有效的年月");
        }
        YearMonth selected = YearMonth.of(year, month);
        return jdbc.query("""
                SELECT e.id, e.title, e.event_type, e.starts_at
                FROM recruiting_event e JOIN company c ON c.id = e.company_id
                WHERE e.starts_at >= ? AND e.starts_at < ? AND
                """ + PUBLIC_EVENT + " ORDER BY e.starts_at, e.id",
                (row, index) -> new CalendarEvent(row.getLong("id"), row.getString("title"),
                        Kind.valueOf(row.getString("event_type")), row.getObject("starts_at", LocalDateTime.class)),
                selected.atDay(1).atStartOfDay(), selected.plusMonths(1).atDay(1).atStartOfDay());
    }

    public PageResult<Event> upcoming(int page, int size) {
        LocalDateTime now = now();
        String filter = " WHERE " + PUBLIC_EVENT + " AND e.starts_at > ?";
        long total = jdbc.queryForObject("""
                SELECT COUNT(*) FROM recruiting_event e JOIN company c ON c.id = e.company_id
                """ + filter, Long.class, now);
        List<Event> events = jdbc.query(EVENT_SELECT + filter + " ORDER BY e.starts_at, e.id LIMIT ? OFFSET ?",
                EVENT_MAPPER, now, size, (long) (page - 1) * size);
        return PageResult.of(events, total, page, size);
    }

    public Event publicDetail(long id) {
        return jdbc.query(EVENT_SELECT + " WHERE " + PUBLIC_EVENT + " AND e.id = ?", EVENT_MAPPER, id)
                .stream().findFirst().orElseThrow(RecruitingEventService::missing);
    }

    public List<Event> companyEvents(long userId) {
        return jdbc.query(EVENT_SELECT + " WHERE c.user_id = ? ORDER BY e.id DESC", EVENT_MAPPER, userId);
    }

    public List<Event> reviewQueue() {
        return jdbc.query(EVENT_SELECT + " ORDER BY CASE WHEN e.audit_status = 'PENDING' THEN 0 ELSE 1 END, e.id DESC",
                EVENT_MAPPER);
    }

    @Transactional
    public void submit(long userId, Long id, Draft draft) {
        long companyId = findId("SELECT id FROM company WHERE user_id = ? AND audit_status = 'APPROVED'",
                userId, ResultCode.FORBIDDEN, "企业资质审核通过后才能提交活动");
        if (!draft.startsAt().isAfter(now())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "活动时间必须晚于当前时间");
        }
        if (draft.jobId() != null) {
            int matches = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM job j WHERE j.id = ? AND j.company_id = ? AND j.audit_status = 'APPROVED'
                    """ + OPEN_JOB, Integer.class, draft.jobId(), companyId);
            if (matches == 0) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "请选择本企业的在招职位");
            }
        }
        if (id == null) {
            jdbc.update("""
                    INSERT INTO recruiting_event (title, event_type, starts_at, location, description, job_id, company_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, draft.title().trim(), draft.kind().name(), draft.startsAt(), draft.location().trim(),
                    draft.description().trim(), draft.jobId(), companyId);
            return;
        }
        int changed = jdbc.update("""
                UPDATE recruiting_event SET title = ?, event_type = ?, starts_at = ?, location = ?, description = ?,
                       job_id = ?, audit_status = 'PENDING', reject_reason = NULL
                WHERE id = ? AND company_id = ? AND audit_status = 'REJECTED'
                """, draft.title().trim(), draft.kind().name(), draft.startsAt(), draft.location().trim(),
                draft.description().trim(), draft.jobId(), id, companyId);
        requireChange(changed, "仅可修改本企业已驳回的活动");
    }

    public void review(long id, Decision decision) {
        boolean approved = decision.approved();
        String reason = decision.reason() == null ? "" : decision.reason().trim();
        if (!approved && reason.isBlank()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请填写驳回原因");
        }
        String eligibility = approved
                ? " AND starts_at > ? AND company_id IN (SELECT id FROM company WHERE audit_status = 'APPROVED')"
                : "";
        Object[] arguments = approved
                ? new Object[]{"APPROVED", null, id, now()}
                : new Object[]{"REJECTED", reason, id};
        int changed = jdbc.update("""
                UPDATE recruiting_event SET audit_status = ?, reject_reason = ?
                WHERE id = ? AND audit_status = 'PENDING'
                """ + eligibility, arguments);
        requireChange(changed, "活动已处理、已开始，或企业资质未通过");
    }

    public List<Event> myEvents(long userId) {
        return jdbc.query(EVENT_SELECT + """
                 JOIN recruiting_event_registration r ON r.event_id = e.id
                 JOIN student s ON s.id = r.student_id
                 WHERE s.user_id = ? ORDER BY e.starts_at DESC, e.id DESC
                """, EVENT_MAPPER, userId);
    }

    public boolean isRegistered(long userId, long eventId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM recruiting_event_registration r
                JOIN student s ON s.id = r.student_id WHERE s.user_id = ? AND r.event_id = ?
                """, Integer.class, userId, eventId) > 0;
    }

    public Participation participation(long userId, long eventId) {
        return participationRows(studentId(userId), eventId, false).stream()
                .findFirst().map(row -> participation(row, now()))
                .orElse(new Participation(false, false, null, null, null));
    }

    @Transactional
    public Participation checkIn(long userId, long eventId) {
        long studentId = studentId(userId);
        var registered = participationRows(studentId, eventId, true).stream().findFirst()
                .orElseThrow(() -> new BusinessException(ResultCode.FORBIDDEN, "请先报名已公开的活动"));
        LocalDateTime current = now().truncatedTo(ChronoUnit.SECONDS);
        var status = participation(registered, current);
        if (status.checkedInAt() != null) return status;
        if (!status.canCheckIn()) {
            throw new BusinessException(ResultCode.CONFLICT, "签到时间为活动开始前 30 分钟至开始后 2 小时");
        }
        jdbc.update("""
                INSERT INTO recruiting_event_participation (event_id, student_id, checked_in_at)
                VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE checked_in_at = COALESCE(checked_in_at, ?)
                """, eventId, studentId, current, current);
        return new Participation(true, false, current, status.opensAt(), status.closesAt());
    }

    @Transactional
    public void enqueueReminders() {
        LocalDateTime current = now();
        var pending = jdbc.query("""
                SELECT e.id, e.title, r.student_id, s.user_id
                FROM recruiting_event e JOIN company c ON c.id = e.company_id
                JOIN recruiting_event_registration r ON r.event_id = e.id
                JOIN student s ON s.id = r.student_id
                LEFT JOIN recruiting_event_participation p ON p.event_id = e.id AND p.student_id = r.student_id
                WHERE e.starts_at > ? AND e.starts_at <= ? AND p.event_id IS NULL AND
                """ + PUBLIC_EVENT + " ORDER BY e.starts_at, e.id, r.student_id LIMIT 100 FOR UPDATE SKIP LOCKED",
                (row, index) -> new Reminder(row.getLong("id"), row.getLong("student_id"),
                        row.getLong("user_id"), row.getString("title")),
                current, current.plusMinutes(REMINDER_MINUTES));
        for (var reminder : pending) {
            jdbc.update("""
                    INSERT INTO recruiting_event_participation (event_id, student_id, reminded_at)
                    VALUES (?, ?, ?)
                    """, reminder.eventId(), reminder.studentId(), current.truncatedTo(ChronoUnit.SECONDS));
            outbox.enqueue(reminder.userId(), "你报名的校招活动《" + reminder.title()
                    + "》即将在 30 分钟内开始，请前往「我的活动」查看详情。");
        }
    }

    private List<Signup> participationRows(long studentId, long eventId, boolean lock) {
        return jdbc.query("""
                SELECT e.starts_at, p.checked_in_at
                FROM recruiting_event_registration r JOIN recruiting_event e ON e.id = r.event_id
                JOIN company c ON c.id = e.company_id
                LEFT JOIN recruiting_event_participation p ON p.event_id = r.event_id AND p.student_id = r.student_id
                WHERE r.student_id = ? AND r.event_id = ? AND
                """ + PUBLIC_EVENT + (lock ? " FOR UPDATE" : ""),
                (row, index) -> new Signup(row.getObject("starts_at", LocalDateTime.class),
                        row.getObject("checked_in_at", LocalDateTime.class)), studentId, eventId);
    }

    private static Participation participation(Signup signup, LocalDateTime current) {
        LocalDateTime open = signup.startsAt().minusMinutes(REMINDER_MINUTES);
        LocalDateTime close = signup.startsAt().plusHours(CHECK_IN_HOURS_AFTER);
        boolean canCheckIn = signup.checkedInAt() == null && !current.isBefore(open) && current.isBefore(close);
        return new Participation(true, canCheckIn, signup.checkedInAt(), open, close);
    }

    @Transactional
    public void register(long userId, long eventId) {
        long studentId = studentId(userId);
        LocalDateTime now = now();
        boolean open = !jdbc.query("""
                SELECT e.id FROM recruiting_event e JOIN company c ON c.id = e.company_id
                WHERE e.id = ? AND e.starts_at > ? AND
                """ + PUBLIC_EVENT + " FOR UPDATE", (row, index) -> row.getLong(1), eventId, now).isEmpty();
        if (!open) {
            throw new BusinessException(ResultCode.CONFLICT, "该活动当前不可报名");
        }
        jdbc.update("""
                INSERT INTO recruiting_event_registration (event_id, student_id, registered_at)
                VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE registered_at = registered_at
                """, eventId, studentId, now);
    }

    @Transactional
    public void cancel(long userId, long eventId) {
        long studentId = studentId(userId);
        var starts = jdbc.query("SELECT starts_at FROM recruiting_event WHERE id = ? FOR UPDATE",
                (row, index) -> row.getObject(1, LocalDateTime.class), eventId);
        if (starts.isEmpty()) return;
        Integer checkedIn = jdbc.queryForObject("""
                SELECT COUNT(*) FROM recruiting_event_participation
                WHERE event_id = ? AND student_id = ? AND checked_in_at IS NOT NULL
                """, Integer.class, eventId, studentId);
        if (checkedIn != null && checkedIn > 0) {
            throw new BusinessException(ResultCode.CONFLICT, "已签到，无法取消报名");
        }
        if (!starts.getFirst().isAfter(now()) && isRegistered(userId, eventId)) {
            throw new BusinessException(ResultCode.CONFLICT, "活动已开始，无法取消报名");
        }
        jdbc.update("DELETE FROM recruiting_event_registration WHERE event_id = ? AND student_id = ?", eventId, studentId);
    }

    public List<Attendee> roster(long userId, long eventId) {
        Integer owned = jdbc.queryForObject("""
                SELECT COUNT(*) FROM recruiting_event e JOIN company c ON c.id = e.company_id
                WHERE e.id = ? AND c.user_id = ?
                """, Integer.class, eventId, userId);
        if (owned == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "活动不存在或不属于本企业");
        }
        return jdbc.query("""
                SELECT s.id, s.real_name, s.major, r.registered_at, p.checked_in_at
                FROM recruiting_event_registration r JOIN student s ON s.id = r.student_id
                LEFT JOIN recruiting_event_participation p ON p.event_id = r.event_id AND p.student_id = r.student_id
                WHERE r.event_id = ? ORDER BY r.registered_at, s.id
                """, (row, index) -> new Attendee(row.getLong("id"), row.getString("real_name"),
                row.getString("major"), row.getObject("registered_at", LocalDateTime.class),
                row.getObject("checked_in_at", LocalDateTime.class)), eventId);
    }

    private long studentId(long userId) {
        return findId("SELECT id FROM student WHERE user_id = ?", userId, ResultCode.FORBIDDEN, "缺少学生资料");
    }

    private long findId(String sql, long userId, int code, String message) {
        return jdbc.query(sql, (row, index) -> row.getLong(1), userId).stream().findFirst()
                .orElseThrow(() -> new BusinessException(code, message));
    }

    private static BusinessException missing() {
        return new BusinessException(ResultCode.NOT_FOUND, "活动不存在或尚未公开");
    }

    private static void requireChange(int changed, String message) {
        if (changed == 0) {
            throw new BusinessException(ResultCode.CONFLICT, message);
        }
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(CAMPUS_ZONE);
    }

    public enum Kind { TALK, ONLINE, FAIR }

    public record Draft(@NotBlank @Size(max = 100) String title, @NotNull Kind kind,
                        @NotNull LocalDateTime startsAt, @NotBlank @Size(max = 160) String location,
                        @NotBlank @Size(max = 1500) String description, Long jobId) {}

    public record Decision(@NotNull Boolean approved, @Size(max = 255) String reason) {}

    public record Event(long id, String title, Kind kind, LocalDateTime startsAt, String location, String description,
                        String companyName, Long jobId, String jobTitle, String status, String rejectReason) {}

    public record CalendarEvent(long id, String title, Kind kind, LocalDateTime startsAt) {}

    public record Participation(boolean registered, boolean canCheckIn, LocalDateTime checkedInAt,
                                LocalDateTime opensAt, LocalDateTime closesAt) {}

    public record Attendee(long studentId, String name, String major, LocalDateTime registeredAt,
                           LocalDateTime checkedInAt) {}

    private record Signup(LocalDateTime startsAt, LocalDateTime checkedInAt) {}

    private record Reminder(long eventId, long studentId, long userId, String title) {}
}
