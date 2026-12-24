/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.config.StatisticsCacheEvictor;
import com.employment.entity.Company;
import com.employment.entity.Notification;
import com.employment.entity.NotificationOutbox;
import com.employment.entity.NotificationOutbox.Status;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.NotificationMapper;
import com.employment.mapper.NotificationOutboxMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.task.NotificationOutboxDispatcher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

abstract class NotificationOutboxSupport extends DatabaseServiceFixture {
    private final NotificationService push = mock(NotificationService.class);

    private long enqueue(String content) {
        return new TransactionTemplate(tx).execute(status -> outbox.enqueue(3L, content));
    }

    private NotificationOutbox event(long id) {
        return session.getMapper(NotificationOutboxMapper.class).selectById(id);
    }

    private void makeDue(long id) {
        jdbc.update("UPDATE notification_outbox SET next_attempt_at=? WHERE id=?",
                LocalDateTime.now(Clock.systemUTC()).minusSeconds(1), id);
    }

    private NotificationOutboxDispatcher dispatcher(NotificationOutboxService service) {
        return new NotificationOutboxDispatcher(service, push);
    }

    @Test void newlyEnqueuedEventIsDueAtTheSameInstant() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-29T00:00:00.123456789Z"), ZoneOffset.UTC);
        var worker = proxy(new NotificationOutboxService(session.getMapper(NotificationOutboxMapper.class),
                session.getMapper(NotificationMapper.class), clock));
        long id = new TransactionTemplate(tx).execute(status -> worker.enqueue(3L, "same instant"));
        var due = worker.dueEvents();
        assertThat(due).as("stored deadline %s; application clock %s",
                        event(id).getNextAttemptAt(), LocalDateTime.now(clock))
                .extracting(NotificationOutboxService.DueEvent::id).containsExactly(id);
        assertThat(worker.deliver(due.getFirst())).isNotNull();
    }

    @Test void applicationCommitPersistsPendingEventThatAnotherWorkerCanRecover() {
        var application = applications.apply(1L, 1L, create());
        assertThat(application.getId()).isNotNull();
        assertThat(count("SELECT COUNT(*) FROM application_status_log")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM notification")).isZero();
        var pending = outbox.dueEvents().getFirst();
        assertThat(event(pending.id()).getStatus()).isEqualTo(Status.PENDING);

        var restartedWorker = proxy(new NotificationOutboxService(session.getMapper(NotificationOutboxMapper.class),
                session.getMapper(NotificationMapper.class)));
        doAnswer(invocation -> {
            assertThat(event(pending.id()).getStatus()).isEqualTo(Status.DELIVERED);
            assertThat(count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
            return null;
        }).when(push).pushUnread(eq(3L), anyString());
        dispatcher(restartedWorker).dispatch();

        assertThat(event(pending.id()).getStatus()).isEqualTo(Status.DELIVERED);
        assertThat(event(pending.id()).getNotificationId()).isNotNull();
        verify(push).pushUnread(eq(3L), contains("投递"));
    }

    @Test void applicationRollbackDiscardsOutboxAlongsideStateAndAudit() {
        long resume = create();
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            applications.apply(1L, 1L, resume);
            assertThat(count("SELECT COUNT(*) FROM notification_outbox")).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(count("SELECT COUNT(*) FROM application")).isZero();
        assertThat(count("SELECT COUNT(*) FROM application_status_log")).isZero();
        assertThat(outbox.dueEvents()).isEmpty();
        verifyNoInteractions(push);
    }

    @Test void enqueueRequiresTransaction() {
        assertThatThrownBy(() -> outbox.enqueue(3L, "no transaction"))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(outbox.dueEvents()).isEmpty();
    }

    @Test void auditEnqueuesInSameTransactionAndRollsBackIfOutboxWriteFails() {
        jdbc.update("UPDATE company SET audit_status='PENDING' WHERE id=1");
        var fail = mock(NotificationOutboxService.class);
        when(fail.enqueue(eq(3L), anyString())).thenThrow(new IllegalStateException("outbox unavailable"));
        var mapper = session.getMapper(CompanyMapper.class);
        var cache = mock(StatisticsCacheEvictor.class);
        var brokenAdmin = proxy(new AdminService(mapper, mock(SysUserMapper.class), mock(JobService.class),
                mock(CompanyService.class), fail, cache));

        assertThatThrownBy(() -> brokenAdmin.auditCompany(1L, true, null, 99L))
                .isInstanceOf(IllegalStateException.class);
        assertThat(mapper.selectById(1L).getAuditStatus()).isEqualTo("PENDING");
        verifyNoInteractions(cache);

        var adminService = proxy(new AdminService(mapper, mock(SysUserMapper.class), mock(JobService.class),
                mock(CompanyService.class), outbox, cache));
        adminService.auditCompany(1L, true, null, 99L);
        Company approved = mapper.selectById(1L);
        assertThat(approved.getAuditStatus()).isEqualTo("APPROVED");
        assertThat(outbox.dueEvents()).hasSize(1);
        assertThat(event(outbox.dueEvents().getFirst().id()).getContent()).contains("通过审核");
    }

    @Test void concurrentWorkersAndRepeatedDeliveryCreateOneInboxRow() throws Exception {
        long id = enqueue("concurrent");
        var due = outbox.dueEvents().getFirst();
        assertThat(race(8, ignored -> outbox.deliver(due))).containsOnlyNulls();

        assertThat(count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
        assertThat(event(id).getStatus()).isEqualTo(Status.DELIVERED);
        assertThat(outbox.deliver(due)).isNull();
        assertThat(outbox.recordFailure(due, "STALE")).isNull();
        assertThat(outbox.dueEvents()).isEmpty();
    }

    @Test void interruptedDeliveryCanBeRetriedWithoutLeavingPartialInboxRow() {
        long id = enqueue("recover");
        var due = outbox.dueEvents().getFirst();
        new TransactionTemplate(tx).executeWithoutResult(status -> {
            assertThat(outbox.deliver(due)).isNotNull();
            assertThat(count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(count("SELECT COUNT(*) FROM notification")).isZero();
        assertThat(event(id).getStatus()).isEqualTo(Status.PENDING);
        dispatcher(outbox).dispatch();
        assertThat(count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
        assertThat(event(id).getStatus()).isEqualTo(Status.DELIVERED);
    }

    @Test void exceptionAfterInboxInsertRollsBackBeforeRecordingFailure() {
        long id = enqueue("atomic delivery");
        var mapper = mock(NotificationOutboxMapper.class, delegatesTo(session.getMapper(NotificationOutboxMapper.class)));
        doThrow(new IllegalStateException("commit marker unavailable"))
                .doAnswer(invocation -> session.getMapper(NotificationOutboxMapper.class)
                        .update(invocation.getArgument(0), invocation.getArgument(1)))
                .when(mapper).update(isNull(), ArgumentMatchers.<Wrapper<NotificationOutbox>>any());
        var brokenWorker = proxy(new NotificationOutboxService(mapper, session.getMapper(NotificationMapper.class)));
        dispatcher(brokenWorker).dispatch();
        assertThat(count("SELECT COUNT(*) FROM notification")).isZero();
        assertThat(event(id).getFailedAttempts()).isEqualTo(1);
        assertThat(event(id).getStatus()).isEqualTo(Status.PENDING);
        verifyNoInteractions(push);
    }

    @Test void concurrentFailureReportsOnlyConsumeOneAttemptPerRevision() throws Exception {
        long id = enqueue("failure");
        // 明确并发用例的起始状态，避免用入队与首次读之间的实际时钟间隔安排测试。
        makeDue(id);
        var due = outbox.dueEvents().getFirst();
        assertThat(race(8, ignored -> outbox.recordFailure(due, "DB_WRITE_FAILED"))).containsOnlyNulls();
        assertThat(event(id).getFailedAttempts()).isEqualTo(1);
        assertThat(outbox.dueEvents()).isEmpty();
    }

    @Test void retriesBackOffThenStopAndAdministratorCanRecover() {
        long id = enqueue("retry");
        var brokenMapper = mock(NotificationMapper.class);
        when(brokenMapper.insert(any(Notification.class))).thenThrow(new IllegalStateException("insert failure"));
        var brokenWorker = proxy(new NotificationOutboxService(session.getMapper(NotificationOutboxMapper.class), brokenMapper));
        var worker = dispatcher(brokenWorker);
        for (int attempt = 1; attempt <= 5; attempt++) {
            makeDue(id);
            LocalDateTime before = LocalDateTime.now(Clock.systemUTC());
            worker.dispatch();
            var failed = event(id);
            assertThat(failed.getFailedAttempts()).isEqualTo(attempt);
            assertThat(failed.getLastError()).isEqualTo("DELIVERY_FAILED");
            if (attempt < 5) {
                long seconds = 5L << (attempt - 1);
                assertThat(failed.getNextAttemptAt()).isAfterOrEqualTo(before.plusSeconds(seconds).minusNanos(1000));
            }
            assertThat(outbox.dueEvents()).isEmpty();
        }
        assertThat(event(id).getStatus()).isEqualTo(Status.DEAD_LETTER);
        assertThat(event(id).getNextAttemptAt()).isNull();
        assertThat(outbox.page(new PageQuery(), Status.DEAD_LETTER).getList()).hasSize(1);
        assertThat(outbox.page(new PageQuery(), Status.DELIVERED).getTotal()).isZero();
        assertThat(count("SELECT COUNT(*) FROM notification")).isZero();

        var retried = outbox.retry(id, 99L);
        assertThat(retried.status()).isEqualTo(Status.PENDING);
        assertThat(retried.failedAttempts()).isZero();
        assertThat(retried.manualRetries()).isEqualTo(1);
        assertThat(retried.lastRetriedBy()).isEqualTo(99L);
        assertThat(retried.lastRetriedAt()).isNotNull();
        assertThatThrownBy(() -> outbox.retry(id, 99L)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(409));
        dispatcher(outbox).dispatch();
        assertThat(event(id).getStatus()).isEqualTo(Status.DELIVERED);
        assertThat(count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
        assertThatThrownBy(() -> outbox.retry(id, 99L)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(409));
        assertThatThrownBy(() -> outbox.retry(id + 1000L, 99L)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(404));
    }

    @Test void webSocketFailureDoesNotRetryOrLoseInboxNotification() {
        long id = enqueue("offline clients");
        doThrow(new IllegalStateException("offline")).when(push).pushUnread(anyLong(), anyString());
        dispatcher(outbox).dispatch();
        assertThat(event(id).getStatus()).isEqualTo(Status.DELIVERED);
        assertThat(event(id).getFailedAttempts()).isZero();
        assertThat(count("SELECT COUNT(*) FROM notification WHERE is_read=0")).isEqualTo(1);
        dispatcher(outbox).dispatch();
        verify(push, times(1)).pushUnread(eq(3L), eq("offline clients"));
    }
}
