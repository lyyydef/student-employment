/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.constant.TimeoutPolicy;
import com.employment.common.enums.InterviewStatus;
import com.employment.entity.InterviewRecord;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CareerScheduleService {
    private final JdbcTemplate db;

    public record Item(String kind, long targetId, String title, LocalDateTime time, String location,
                       boolean pending, Long interviewId) {}

    @Transactional(readOnly = true)
    public List<Item> month(long userId, YearMonth month) {
        LocalDateTime start = month.atDay(1).atStartOfDay();
        LocalDateTime end = start.plusMonths(1);
        List<Item> items = new ArrayList<>(db.query("""
                SELECT e.id,e.title,e.starts_at,e.location FROM recruiting_event_registration r
                JOIN student s ON s.id=r.student_id JOIN recruiting_event e ON e.id=r.event_id
                JOIN company c ON c.id=e.company_id
                WHERE s.user_id=? AND e.audit_status='APPROVED' AND c.audit_status='APPROVED'
                  AND e.starts_at>=? AND e.starts_at<?
                """,(rs,i) -> new Item("EVENT",rs.getLong("id"),rs.getString("title"),
                rs.getTimestamp("starts_at").toLocalDateTime(),rs.getString("location"),false,null), userId,start,end));

        int days = TimeoutPolicy.OFFER_CONFIRM_TIMEOUT_DAYS;
        items.addAll(db.query("""
                SELECT a.id,j.title,c.company_name,a.update_time FROM application a
                JOIN student s ON s.id=a.student_id JOIN job j ON j.id=a.job_id JOIN company c ON c.id=j.company_id
                WHERE s.user_id=? AND a.status='OFFER_PENDING' AND a.update_time>=? AND a.update_time<?
                """,(rs,i) -> new Item("OFFER",rs.getLong("id"),rs.getString("company_name")+" · "+rs.getString("title"),
                rs.getTimestamp("update_time").toLocalDateTime().plusDays(days),null,true,null),
                userId,start.minusDays(days),end.minusDays(days)));

        db.query("""
                SELECT i.*,j.title,c.company_name FROM interview_record i
                JOIN application a ON a.id=i.application_id JOIN student s ON s.id=a.student_id
                JOIN job j ON j.id=a.job_id JOIN company c ON c.id=j.company_id
                WHERE s.user_id=? AND a.status='INTERVIEWING' AND i.status IN ('PENDING_CONFIRM','CONFIRMED')
                  AND i.interview_time IS NOT NULL
                """,rs -> {
            InterviewRecord record = new InterviewRecord();
            record.setStatus(rs.getString("status"));
            record.setInterviewTime(rs.getTimestamp("interview_time").toLocalDateTime());
            record.setAlternativeTimes(rs.getString("alternative_times"));
            var options = InterviewSlots.choices(record);
            var times = options.isEmpty() ? List.of(record.getInterviewTime()) : options;
            String title = rs.getString("company_name") + " · " + rs.getString("title") + " · "
                    + InterviewStatus.roundName(rs.getInt("round"));
            for (var time : times) {
                if (!time.isBefore(start) && time.isBefore(end)) {
                    items.add(new Item("INTERVIEW",rs.getLong("application_id"),title,time,rs.getString("location"),
                            "PENDING_CONFIRM".equals(record.getStatus()),rs.getLong("id")));
                }
            }
        },userId);
        items.sort(Comparator.comparing(Item::time));
        return items;
    }
}
