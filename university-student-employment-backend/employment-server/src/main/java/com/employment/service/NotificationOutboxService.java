/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.entity.Notification;
import com.employment.entity.NotificationOutbox;
import com.employment.entity.NotificationOutbox.Status;
import com.employment.mapper.NotificationMapper;
import com.employment.mapper.NotificationOutboxMapper;
import com.employment.vo.NotificationDeliveryVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class NotificationOutboxService {
    private static final int BATCH_SIZE = 50;
    private static final int MAX_FAILED_ATTEMPTS = 5;

    private final NotificationOutboxMapper outbox;
    private final NotificationMapper notifications;
    private final Clock clock;

    @Autowired
    public NotificationOutboxService(NotificationOutboxMapper outbox, NotificationMapper notifications) {
        this(outbox, notifications, Clock.systemUTC());
    }

    NotificationOutboxService(NotificationOutboxMapper outbox, NotificationMapper notifications, Clock clock) {
        this.outbox = outbox;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Long enqueue(Long userId, String content) {
        return enqueue(userId, content, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Long enqueue(Long userId, String content, Notification.Kind kind) {
        LocalDateTime now = now();
        var event = new NotificationOutbox();
        event.setUserId(userId);
        event.setContent(content);
        event.setKind(kind);
        event.setStatus(Status.PENDING);
        event.setNextAttemptAt(now);
        event.setCreatedAt(now);
        outbox.insert(event);
        return event.getId();
    }

    public record DueEvent(Long id, Long revision) {}

    public List<DueEvent> dueEvents() {
        return outbox.selectList(new LambdaQueryWrapper<NotificationOutbox>()
                .select(NotificationOutbox::getId, NotificationOutbox::getRevision)
                .eq(NotificationOutbox::getStatus, Status.PENDING)
                .le(NotificationOutbox::getNextAttemptAt, now())
                .orderByAsc(NotificationOutbox::getNextAttemptAt, NotificationOutbox::getId)
                .last("LIMIT " + BATCH_SIZE))
                .stream().map(event -> new DueEvent(event.getId(), event.getRevision())).toList();
    }

    /** 一个短事务完成领取、落库和标记。进程中断时数据库释放锁并回滚。 */
    @Transactional
    public Notification deliver(DueEvent candidate) {
        NotificationOutbox event = lock(candidate.id());
        if (!isDue(event, candidate, now())) return null;

        var notification = new Notification();
        notification.setUserId(event.getUserId());
        notification.setContent(event.getContent());
        notification.setKind(event.getKind());
        notification.setIsRead(0);
        notifications.insert(notification);

        outbox.update(null, transition(event)
                .set(NotificationOutbox::getStatus, Status.DELIVERED)
                .set(NotificationOutbox::getNotificationId, notification.getId())
                .set(NotificationOutbox::getDeliveredAt, now())
                .set(NotificationOutbox::getNextAttemptAt, null)
                .set(NotificationOutbox::getLastError, null));
        return notification;
    }

    /** 失败的落库事务结束后再计数。revision 排除其他实例已处理的旧候选。 */
    @Transactional
    public Status recordFailure(DueEvent candidate, String errorCode) {
        NotificationOutbox event = lock(candidate.id());
        LocalDateTime now = now();
        if (!isDue(event, candidate, now)) return null;

        int failures = event.getFailedAttempts() + 1;
        boolean exhausted = failures >= MAX_FAILED_ATTEMPTS;
        Status status = exhausted ? Status.DEAD_LETTER : Status.PENDING;
        outbox.update(null, transition(event)
                .set(NotificationOutbox::getStatus, status)
                .set(NotificationOutbox::getFailedAttempts, failures)
                .set(NotificationOutbox::getNextAttemptAt, exhausted ? null : now.plusSeconds(5L << (failures - 1)))
                .set(NotificationOutbox::getLastError, errorCode));
        return status;
    }

    public PageResult<NotificationDeliveryVO> page(PageQuery query, Status status) {
        Page<NotificationOutbox> page = outbox.selectPage(new Page<>(query.getPageNum(), query.getPageSize()),
                new LambdaQueryWrapper<NotificationOutbox>()
                        .select(NotificationOutbox.class, field -> !"content".equals(field.getProperty()))
                        .eq(status != null, NotificationOutbox::getStatus, status)
                        .orderByDesc(NotificationOutbox::getId));
        return PageResult.of(page.getRecords().stream().map(NotificationOutboxService::toVO).toList(),
                page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Transactional
    public NotificationDeliveryVO retry(Long id, Long operatorId) {
        NotificationOutbox event = lock(id);
        if (event == null) throw new BusinessException(ResultCode.NOT_FOUND, "通知事件不存在");
        if (event.getStatus() != Status.DEAD_LETTER) {
            throw new BusinessException(ResultCode.CONFLICT, "只有已停止重试的通知可以重新排队");
        }
        LocalDateTime now = now();
        outbox.update(null, transition(event)
                .set(NotificationOutbox::getStatus, Status.PENDING)
                .set(NotificationOutbox::getFailedAttempts, 0)
                .set(NotificationOutbox::getNextAttemptAt, now)
                .set(NotificationOutbox::getManualRetries, event.getManualRetries() + 1)
                .set(NotificationOutbox::getLastRetriedBy, operatorId)
                .set(NotificationOutbox::getLastRetriedAt, now));
        return toVO(outbox.selectById(id));
    }

    private NotificationOutbox lock(Long id) {
        return outbox.selectOne(new LambdaQueryWrapper<NotificationOutbox>()
                .eq(NotificationOutbox::getId, id).last("FOR UPDATE"));
    }

    private boolean isDue(NotificationOutbox event, DueEvent candidate, LocalDateTime now) {
        return event != null && event.getStatus() == Status.PENDING
                && event.getRevision().equals(candidate.revision())
                && !event.getNextAttemptAt().isAfter(now);
    }

    private LambdaUpdateWrapper<NotificationOutbox> transition(NotificationOutbox event) {
        return new LambdaUpdateWrapper<NotificationOutbox>()
                .eq(NotificationOutbox::getId, event.getId())
                .set(NotificationOutbox::getRevision, event.getRevision() + 1);
    }

    private LocalDateTime now() {
        // DATETIME(6) 只保留微秒，写入和到期判断使用同一精度。
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static NotificationDeliveryVO toVO(NotificationOutbox event) {
        return new NotificationDeliveryVO(event.getId(), event.getUserId(), event.getStatus(),
                event.getFailedAttempts(), event.getManualRetries(), event.getCreatedAt(), event.getNextAttemptAt(),
                event.getDeliveredAt(), event.getNotificationId(), event.getLastError(),
                event.getLastRetriedBy(), event.getLastRetriedAt());
    }
}
