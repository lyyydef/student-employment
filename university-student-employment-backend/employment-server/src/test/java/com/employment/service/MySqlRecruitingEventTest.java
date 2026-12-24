/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.exception.BusinessException;
import com.employment.service.RecruitingEventService.Decision;
import com.employment.service.RecruitingEventService.Draft;
import com.employment.service.RecruitingEventService.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlRecruitingEventTest extends DatabaseServiceFixture {
    @Override boolean mysql() { return true; }

    @Test void reviewControlsVisibilityAndCompanyCanResubmitOnlyItsRejectedEvent() {
        var migration = new ResourceDatabasePopulator(new FileSystemResource("scripts/recruiting-events.sql"));
        migration.execute(jdbc.getDataSource());
        migration.execute(jdbc.getDataSource());
        var service = proxy(new RecruitingEventService(jdbc, outbox));
        jdbc.update("INSERT INTO company (id,user_id,company_name,audit_status) VALUES (2,4,'other','APPROVED')");
        service.submit(3L, null, draft("开放日"));
        long id = service.companyEvents(3L).getFirst().id();
        assertThat(service.upcoming(1, 3).getList()).isEmpty();
        assertThatThrownBy(() -> service.publicDetail(id)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.register(1L, id)).isInstanceOf(BusinessException.class);

        service.review(id, new Decision(false, "请补充议程"));
        assertThat(service.companyEvents(3L).getFirst().rejectReason()).isEqualTo("请补充议程");
        assertThatThrownBy(() -> service.submit(4L, id, draft("越权编辑"))).isInstanceOf(BusinessException.class);
        service.submit(3L, id, draft("研发开放日"));
        service.review(id, new Decision(true, null));
        assertThat(service.upcoming(1, 3).getList()).extracting(RecruitingEventService.Event::id).containsExactly(id);
        assertThat(service.publicDetail(id).jobId()).isEqualTo(1L);
        assertThatThrownBy(() -> service.review(id, new Decision(true, null))).isInstanceOf(BusinessException.class);
    }

    @Test void parallelRegistrationCreatesOneRowAndOnlyTheOrganizerCanReadIt() throws Exception {
        var service = proxy(new RecruitingEventService(jdbc, outbox));
        service.submit(3L, null, draft("企业宣讲"));
        long id = service.companyEvents(3L).getFirst().id();
        service.review(id, new Decision(true, null));
        assertThat(race(6, ignored -> {
            service.register(1L, id);
            return null;
        })).containsOnlyNulls();
        assertThat(count("SELECT COUNT(*) FROM recruiting_event_registration")).isEqualTo(1);
        assertThat(service.myEvents(1L)).hasSize(1);
        assertThat(service.roster(3L, id)).hasSize(1);
        assertThatThrownBy(() -> service.roster(4L, id)).isInstanceOf(BusinessException.class);

        service.cancel(1L, id);
        service.cancel(1L, id);
        assertThat(service.roster(3L, id)).isEmpty();
        assertThat(service.myEvents(1L)).isEmpty();
        jdbc.update("UPDATE recruiting_event SET starts_at = ? WHERE id = ?",
                LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusDays(1), id);
        assertThat(service.upcoming(1, 3).getList()).isEmpty();
        assertThatThrownBy(() -> service.register(1L, id)).isInstanceOf(BusinessException.class);
    }

    private Draft draft(String title) {
        return new Draft(title, Kind.TALK, LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(3),
                "图书馆报告厅", "工程师分享并回答学生问题", 1L);
    }

    @Test void calendarRemindersAndCheckInRespectEligibilityAndStayIdempotent() throws Exception {
        var service = proxy(new RecruitingEventService(jdbc, outbox));
        var calendar = draft("校招技术交流");
        service.submit(3L, null, calendar);
        service.submit(3L, null, draft("待审核活动"));
        long id = service.companyEvents(3L).stream().filter(event -> event.title().equals(calendar.title()))
                .findFirst().orElseThrow().id();
        service.review(id, new Decision(true, null));
        assertThat(service.calendarMonth(calendar.startsAt().getYear(), calendar.startsAt().getMonthValue()))
                .extracting(RecruitingEventService.CalendarEvent::id).containsExactly(id);
        service.register(1L, id);
        assertThatThrownBy(() -> service.checkIn(1L, id)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.checkIn(2L, id)).isInstanceOf(BusinessException.class);

        jdbc.update("UPDATE recruiting_event SET starts_at = ? WHERE id = ?",
                LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusMinutes(20), id);
        assertThat(race(2, ignored -> {
            service.enqueueReminders();
            return null;
        })).containsOnlyNulls();
        assertThat(count("SELECT COUNT(*) FROM notification_outbox")).isEqualTo(1);
        service.cancel(1L, id);
        service.register(1L, id);
        service.enqueueReminders();
        assertThat(count("SELECT COUNT(*) FROM notification_outbox")).isEqualTo(1);

        assertThat(service.participation(1L, id).canCheckIn()).isTrue();
        var first = service.checkIn(1L, id);
        assertThat(first.checkedInAt()).isNotNull();
        assertThat(service.checkIn(1L, id)).isEqualTo(first);
        assertThat(service.roster(3L, id).getFirst().checkedInAt()).isEqualTo(first.checkedInAt());
        assertThatThrownBy(() -> service.cancel(1L, id)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.roster(4L, id)).isInstanceOf(BusinessException.class);
    }
}
