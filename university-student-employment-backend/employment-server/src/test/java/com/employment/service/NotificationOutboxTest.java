/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.employment.config.AsyncConfig;
import com.employment.entity.NotificationOutbox;
import com.employment.mapper.NotificationMapper;
import com.employment.mapper.NotificationOutboxMapper;
import com.employment.task.NotificationOutboxDispatcher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class NotificationOutboxTest extends NotificationOutboxSupport {
    @Override boolean mysql() { return false; }

    @Configuration
    @EnableScheduling
    static class Scheduling {
    }

    @Test void scheduledWorkerDeliversPendingEventWithoutManualInvocation() throws Exception {
        applications.apply(1L, 1L, create());
        NotificationService notifications = mock(NotificationService.class);
        CountDownLatch pushed = new CountDownLatch(1);
        AtomicReference<String> dispatchThread = new AtomicReference<>();
        NotificationOutboxMapper mapper = session.getMapper(NotificationOutboxMapper.class);
        var probedMapper = mock(NotificationOutboxMapper.class, delegatesTo(mapper));
        doAnswer(invocation -> {
            dispatchThread.set(Thread.currentThread().getName());
            return mapper.selectList(invocation.getArgument(0));
        }).when(probedMapper).selectList(ArgumentMatchers.<Wrapper<NotificationOutbox>>any());
        var worker = proxy(new NotificationOutboxService(probedMapper, session.getMapper(NotificationMapper.class)));
        doAnswer(invocation -> {
            pushed.countDown();
            return null;
        }).when(notifications).pushUnread(eq(3L), anyString());

        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(NotificationOutboxService.class, () -> worker);
            context.registerBean(NotificationService.class, () -> notifications);
            context.register(Scheduling.class, AsyncConfig.class, NotificationOutboxDispatcher.class);
            context.refresh();

            assertThat(pushed.await(8, TimeUnit.SECONDS)).isTrue();
            assertThat(dispatchThread.get()).startsWith("notification-outbox-");
            assertThat(count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
        }
    }
}
