/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.entity.Application;
import com.employment.mapper.ApplicationMapper;
import com.employment.mapper.InterviewRecordMapper;
import com.employment.task.TimeoutScanTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlViewedTimeoutTest extends DatabaseServiceFixture {
    @Override boolean mysql() { return true; }

    @Test void firstViewDeterminesTimeoutAndMissingHistoryIsNotGuessed() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime deadline = now.minusDays(30);
        for (int id = 1; id <= 5; id++) {
            addApplication(id, "VIEWED", now.minusDays(40));
        }
        recordView(1, now.minusDays(17));
        recordView(2, now.minusDays(29));
        recordView(3, deadline);
        recordView(3, now.minusDays(2)); // 额外的历史查看记录不重置起算点。
        recordView(4, deadline.plusSeconds(60));
        var mapper = session.getMapper(ApplicationMapper.class);

        assertThat(mapper.selectViewedBefore(deadline)).extracting(Application::getId).containsExactly(3L);
        assertThat(mapper.selectViewedBefore(deadline.minusSeconds(1))).isEmpty();

        new TimeoutScanTask(mapper, mock(InterviewRecordMapper.class), applications).scanTimeoutApplications();
        assertThat(mapper.selectById(3L).getStatus()).isEqualTo("EXPIRED");
        assertThat(mapper.selectById(3L).getRejectReason()).isEqualTo("VIEWED_NO_INVITE_TIMEOUT");
        for (long id : new long[]{1, 2, 4, 5}) {
            assertThat(mapper.selectById(id).getStatus()).isEqualTo("VIEWED");
        }
    }

    @Test void repeatedCompanyViewDoesNotWriteAnotherFirstView() {
        addApplication(1, "SUBMITTED", LocalDateTime.now().minusDays(2));
        applications.view(3L, 1L);
        applications.view(3L, 1L);
        assertThat(count("SELECT COUNT(*) FROM application_status_log WHERE application_id=1 AND to_status='VIEWED'"))
                .isEqualTo(1);
    }

    private void addApplication(int id, String status, LocalDateTime submitted) {
        jdbc.update("""
                INSERT INTO application (id, job_id, student_id, resume_id, status, create_time)
                VALUES (?, ?, 1, 1, ?, ?)
                """, id, id, status, submitted);
    }

    private void recordView(int id, LocalDateTime time) {
        jdbc.update("""
                INSERT INTO application_status_log (application_id, from_status, to_status, operator_role, create_time)
                VALUES (?, 'SUBMITTED', 'VIEWED', 'COMPANY', ?)
                """, id, time);
    }
}
