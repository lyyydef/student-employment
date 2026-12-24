/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.task;

import com.employment.entity.Notification;
import com.employment.entity.NotificationOutbox.Status;
import com.employment.service.NotificationOutboxService;
import com.employment.service.NotificationOutboxService.DueEvent;
import com.employment.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationOutboxDispatcher {
    private final NotificationOutboxService outbox;
    private final NotificationService notifications;

    @Scheduled(fixedDelayString = "${employment.notification-outbox.poll-delay-ms:1000}",
            scheduler = "notificationOutboxScheduler")
    public void dispatch() {
        for (DueEvent candidate : outbox.dueEvents()) {
            Notification notification;
            try {
                notification = outbox.deliver(candidate);
            } catch (RuntimeException failure) {
                recordFailure(candidate, failure);
                continue;
            }
            if (notification != null) push(notification);
        }
    }

    private void recordFailure(DueEvent candidate, RuntimeException failure) {
        String code = failure instanceof DataAccessException ? "DB_WRITE_FAILED" : "DELIVERY_FAILED";
        try {
            Status status = outbox.recordFailure(candidate, code);
            if (status != null) {
                log.warn("通知落库失败: outboxId={}, status={}, cause={}",
                        candidate.id(), status, failure.getClass().getSimpleName());
            }
        } catch (RuntimeException retryError) {
            log.warn("暂时无法记录通知失败次数: outboxId={}, cause={}",
                    candidate.id(), retryError.getClass().getSimpleName());
        }
    }

    private void push(Notification notification) {
        try {
            // 调用 deliver 返回时事务已经提交。WebSocket 不参与投递状态判定。
            notifications.pushUnread(notification.getUserId(), notification.getContent());
        } catch (RuntimeException e) {
            log.debug("未提交通知的 WebSocket 推送任务: notificationId={}", notification.getId());
        }
    }
}
